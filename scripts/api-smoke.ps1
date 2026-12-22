# SlotSure API smoke test (requires the backend running on http://localhost:8080)
$base = "http://localhost:8080"

function Call-Api {
    param([string]$Method, [string]$Path, [object]$Body, [string]$Token)
    $headers = @{}
    if ($Token) { $headers["Authorization"] = "Bearer $Token" }
    $json = $null
    if ($null -ne $Body) { $json = $Body | ConvertTo-Json -Depth 6 -Compress }
    try {
        $r = Invoke-WebRequest -Uri "$base$Path" -Method $Method -Headers $headers `
            -ContentType "application/json" -Body $json -UseBasicParsing -TimeoutSec 15
        return @{ Status = [int]$r.StatusCode; Body = $r.Content }
    } catch {
        $resp = $_.Exception.Response
        if ($null -eq $resp) { throw }
        $reader = New-Object System.IO.StreamReader($resp.GetResponseStream())
        return @{ Status = [int]$resp.StatusCode; Body = $reader.ReadToEnd() }
    }
}

function Assert-Status {
    param([string]$Name, $Result, [int]$Expected)
    if ($Result.Status -ne $Expected) {
        throw "FAIL $Name : expected $Expected, got $Result.Status :: $($Result.Body)"
    }
    Write-Host "PASS $Name ($($Result.Status))"
}

# Wait for the app to be ready
for ($i = 0; $i -lt 30; $i++) {
    try {
        $null = Invoke-WebRequest -Uri "$base/health" -UseBasicParsing -TimeoutSec 2
        break
    } catch { Start-Sleep -Seconds 1 }
}

$uname = "carol" + (Get-Random -Minimum 1000 -Maximum 9999)

Assert-Status "health" (Call-Api GET "/health") 200
$signup = Call-Api POST "/api/auth/signup" @{ username = $uname; password = "carol123" }
Assert-Status "signup creates USER" $signup 201
if ($signup.Body -notmatch '"role":"USER"') { throw "FAIL signup role is not USER" }

Assert-Status "duplicate signup -> 409" (Call-Api POST "/api/auth/signup" @{ username = $uname; password = "carol123" }) 409
Assert-Status "invalid signup -> 400" (Call-Api POST "/api/auth/signup" @{ username = "x"; password = "123" }) 400
Assert-Status "wrong password -> 401" (Call-Api POST "/api/auth/login" @{ username = $uname; password = "wrongpass" }) 401

$adminToken = (Call-Api POST "/api/auth/login" @{ username = "admin"; password = "admin123" }).Body | ConvertFrom-Json | Select-Object -ExpandProperty token
$carolToken = (Call-Api POST "/api/auth/login" @{ username = $uname; password = "carol123" }).Body | ConvertFrom-Json | Select-Object -ExpandProperty token
$bobToken   = (Call-Api POST "/api/auth/login" @{ username = "bob"; password = "bob123" }).Body | ConvertFrom-Json | Select-Object -ExpandProperty token

Assert-Status "unauthenticated GET /api/slots -> 401" (Call-Api GET "/api/slots") 401
Assert-Status "USER cannot create slot -> 403" (Call-Api POST "/api/admin/slots" @{ name="x"; startTime=(Get-Date).AddHours(3).ToUniversalTime().ToString("o"); endTime=(Get-Date).AddHours(4).ToUniversalTime().ToString("o") } $carolToken) 403

$start = (Get-Date).AddHours(2).ToUniversalTime().ToString("o")
$end   = (Get-Date).AddHours(3).ToUniversalTime().ToString("o")
Assert-Status "invalid time range -> 400" (Call-Api POST "/api/admin/slots" @{ name="Bad"; startTime=$end; endTime=$start } $adminToken) 400

$created = Call-Api POST "/api/admin/slots" @{ name="Smoke test slot"; description="Automated test"; startTime=$start; endTime=$end } $adminToken
Assert-Status "admin creates slot -> 201" $created 201
$slotId = ($created.Body | ConvertFrom-Json).id

Assert-Status "list slots -> 200" (Call-Api GET "/api/slots" $null $carolToken) 200
Assert-Status "get slot -> 200" (Call-Api GET "/api/slots/$slotId" $null $carolToken) 200

$booking = Call-Api POST "/api/slots/$slotId/book" $null $carolToken
Assert-Status "carol books slot -> 201" $booking 201
$bookingId = ($booking.Body | ConvertFrom-Json).id

Assert-Status "bob double-booking -> 409" (Call-Api POST "/api/slots/$slotId/book" $null $bobToken) 409
Assert-Status "admin double-booking -> 409" (Call-Api POST "/api/slots/$slotId/book" $null $adminToken) 409
Assert-Status "carol sees her booking" (Call-Api GET "/api/bookings/me" $null $carolToken) 200
Assert-Status "bob cannot cancel carol's booking -> 403" (Call-Api DELETE "/api/bookings/$bookingId" $null $bobToken) 403
Assert-Status "carol cancels her booking -> 204" (Call-Api DELETE "/api/bookings/$bookingId" $null $carolToken) 204
Assert-Status "bob can book after cancellation -> 201" (Call-Api POST "/api/slots/$slotId/book" $null $bobToken) 201

Assert-Status "admin closes slot -> 200" (Call-Api PATCH "/api/admin/slots/$slotId" @{ status="CLOSED" } $adminToken) 200
Assert-Status "booking closed slot -> 409" (Call-Api POST "/api/slots/$slotId/book" $null $carolToken) 409
Assert-Status "admin deletes slot -> 204" (Call-Api DELETE "/api/admin/slots/$slotId" $null $adminToken) 204
Assert-Status "deleted slot -> 404" (Call-Api GET "/api/slots/$slotId" $null $carolToken) 404

Write-Host "ALL API SMOKE TESTS PASSED" -ForegroundColor Green
