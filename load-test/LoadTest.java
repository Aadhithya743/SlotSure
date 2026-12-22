/**
 * Standalone concurrency / load test for SlotSure (Java 21+, no external libraries).
 *
 * Run against a running backend:
 *   java load-test/LoadTest.java http://localhost:8080 50 5
 *
 * Arguments: <baseUrl> <concurrentUsers> <rounds>
 * For every round it fires <concurrentUsers> simultaneous booking requests for ONE slot
 * from different users. Exactly 1 response must be 201 and all others must be 409.
 */
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LoadTest {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Pattern TOKEN = Pattern.compile("\"token\":\"([^\"]+)\"");
    private static final Pattern ID = Pattern.compile("\"id\":(\\d+)");

    private static String base;

    public static void main(String[] args) throws Exception {
        base = args.length > 0 ? args[0] : "http://localhost:8080";
        int users = args.length > 1 ? Integer.parseInt(args[1]) : 50;
        int rounds = args.length > 2 ? Integer.parseInt(args[2]) : 5;

        System.out.printf("SlotSure load test -> %s | users=%d | rounds=%d%n", base, users, rounds);

        String adminToken = login("admin", "admin123");
        List<String> userTokens = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            String username = "loaduser" + i;
            userTokens.add(signupOrLogin(username, "loadpass123"));
        }
        System.out.println("Prepared admin + " + users + " users.");

        ExecutorService pool = Executors.newFixedThreadPool(users);
        int totalRequests = 0;
        long totalElapsedMs = 0;
        try {
            for (int round = 1; round <= rounds; round++) {
                Instant start = Instant.now().plus(2 + round, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
                String body = """
                        {"name":"Load test slot %d","description":"Concurrency check",
                         "startTime":"%s","endTime":"%s"}
                        """.formatted(round, start, start.plus(30, ChronoUnit.MINUTES));
                Result slotResult = call("POST", "/api/admin/slots", body, adminToken);
                if (slotResult.status() != 201) {
                    throw new IllegalStateException("Could not create slot: " + slotResult);
                }
                long slotId = extractLong(slotResult.body());

                CountDownLatch ready = new CountDownLatch(users);
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Result>> futures = new ArrayList<>();
                for (String token : userTokens) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return call("POST", "/api/slots/" + slotId + "/book", null, token);
                    }));
                }
                ready.await(15, TimeUnit.SECONDS);
                long t0 = System.nanoTime();
                go.countDown();

                int created = 0, conflicts = 0, other = 0;
                for (Future<Result> f : futures) {
                    Result r = f.get(60, TimeUnit.SECONDS);
                    if (r.status() == 201) created++;
                    else if (r.status() == 409) conflicts++;
                    else {
                        other++;
                        System.out.println("  Unexpected response: " + r.status() + " " + r.body());
                    }
                }
                long elapsedMs = (System.nanoTime() - t0) / 1_000_000;
                totalRequests += users;
                totalElapsedMs += elapsedMs;

                System.out.printf("Round %d: 201=%d, 409=%d, other=%d | %d ms | %.0f req/s%n",
                        round, created, conflicts, other, elapsedMs,
                        users / Math.max(elapsedMs / 1000.0, 0.001));
                if (created != 1 || conflicts != users - 1 || other != 0) {
                    throw new AssertionError("DOUBLE BOOKING OR UNEXPECTED ERROR in round " + round);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.printf("PASS: %d simultaneous booking attempts across %d slots -> exactly %d bookings created.%n",
                totalRequests, rounds, rounds);
        System.out.printf("Average throughput: %.0f requests/sec%n",
                totalRequests / Math.max(totalElapsedMs / 1000.0, 0.001));
    }

    private static String signupOrLogin(String username, String password) {
        String json = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        Result signup = call("POST", "/api/auth/signup", json, null);
        Result auth = signup.status() == 201 ? signup : call("POST", "/api/auth/login", json, null);
        if (auth.status() != 200 && auth.status() != 201) {
            throw new IllegalStateException("Auth failed for " + username + ": " + auth);
        }
        return extract(auth.body(), TOKEN);
    }

    private static String login(String username, String password) {
        String json = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        Result auth = call("POST", "/api/auth/login", json, null);
        if (auth.status() != 200) {
            throw new IllegalStateException("Admin login failed: " + auth);
        }
        return extract(auth.body(), TOKEN);
    }

    private static Result call(String method, String path, String body, String token) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("Accept", "application/json");
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            if (body != null) {
                builder.header("Content-Type", "application/json");
            }
            HttpRequest request = builder.method(method,
                    body == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            return new Result(response.statusCode(), response.body());
        } catch (Exception ex) {
            return new Result(0, ex.toString());
        }
    }

    private static String extract(String json, Pattern pattern) {
        Matcher m = pattern.matcher(json);
        if (!m.find()) throw new IllegalStateException("Cannot parse response: " + json);
        return m.group(1);
    }

    private static long extractLong(String json) {
        return Long.parseLong(extract(json, ID));
    }

    private record Result(int status, String body) {
    }
}
