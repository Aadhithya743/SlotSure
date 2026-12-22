# SlotSure — Concurrent Slot Booking System

A production-style slot booking API and React UI built to demonstrate **race-condition-free booking**, Spring Security + JWT, clean error handling, automated integration/concurrency tests, Docker/Redis, and an AWS deployment path.

## Tech stack

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3.5, Spring Web, Spring Data JPA, Hibernate 6 |
| Security | Spring Security 6, JWT (`jjwt` 0.12.6), BCrypt |
| Database | PostgreSQL 16 (prod) / H2 in-memory (local dev, no Docker needed) |
| Cache / rate limit | Redis 7 (`INCR` + `EXPIRE` fixed window) |
| Frontend | React 18, Vite 5, Nginx |
| Infra | Docker Compose, AWS ECS Fargate / RDS / ElastiCache / ECR / SSM |
| Tests | JUnit 5, Spring Boot Test (`TestRestTemplate`), AssertJ, standalone Java load test |

## Features

- Signup / login with `USER` and `ADMIN` roles; public signup can only create `USER` accounts, admin is seeded.
- Admin creates, patches (name / times / status), and deletes slots.
- Users browse slots, book a slot, view "My bookings", and cancel their own booking (cancelling deletes the booking row, reopening the slot).
- **No double booking, even under simultaneous requests** (see below).
- Consistent JSON errors for `400 / 401 / 403 / 404 / 409 / 429 / 500`.
- Input validation with Bean Validation (`@Valid`).
- Redis-backed per-user booking rate limit in the `prod` profile.
- React UI for login/signup, slots, my bookings, and an admin panel.

## Architecture

```
React (Vite / Nginx)  --HTTP-->  Spring Boot API  --JPA-->  PostgreSQL
                                       |
                                       +---------->  Redis (rate limit)
```

Package layout (`backend/src/main/java/com/slotsure`):

```
config/       SecurityConfig, JwtService, JwtAuthenticationFilter,
              CustomUserDetailsService, DataSeeder, RedisRateLimiter
controller/   AuthController, AdminSlotController, SlotController, BookingController
service/      AuthService, SlotService, BookingService, RedisRateLimiter
repository/   UserRepository, SlotRepository, BookingRepository
model/        User, Role, Slot, SlotStatus, Booking
dto/          Request/response records + ApiError
exception/    GlobalExceptionHandler + custom exceptions
```

### How double booking is prevented (the key design)

Two layers of defense:

1. **Pessimistic write lock on the slot row** — `SlotRepository.findByIdForUpdate` uses `LOCK_MODE.PESSIMISTIC_WRITE` inside `@Transactional` in `BookingService.book()`. Concurrent requests targeting the same slot are serialized at the database row level.
2. **Database UNIQUE constraint** — `bookings.slot_id` has `UNIQUE (uk_bookings_slot_id)`. Even if the lock were bypassed (another service writing directly to the DB), the database rejects a second INSERT. `DataIntegrityViolationException` is translated to HTTP `409 Conflict`.

Cancellation deletes the booking row, which releases the unique key and makes the slot bookable again. Deleting a slot cascades to its bookings via `ON DELETE CASCADE`.

## Database schema

| Table | Columns |
|---|---|
| `users` | `id` PK, `username` UNIQUE, `password` (BCrypt), `role` (`USER`/`ADMIN`), `created_at` |
| `slots` | `id` PK, `name`, `description`, `start_time`, `end_time`, `status` (`OPEN`/`CLOSED`), `created_at` |
| `bookings` | `id` PK, `slot_id` UNIQUE FK → `slots(id)` ON DELETE CASCADE, `user_id` FK → `users(id)`, `created_at` |

## API reference

All protected endpoints require `Authorization: Bearer <jwt>`.

| Method | Path | Access | Description |
|---|---|---|---|
| GET | `/health` | public | Returns `SlotSure is up` |
| POST | `/api/auth/signup` | public | Create `USER` account, returns JWT (`201`) |
| POST | `/api/auth/login` | public | Login, returns JWT (`200`) |
| POST | `/api/admin/slots` | ADMIN | Create slot (`201`) |
| GET | `/api/admin/slots` | ADMIN | List all slots |
| PATCH | `/api/admin/slots/{id}` | ADMIN | Update name/description/times/status |
| DELETE | `/api/admin/slots/{id}` | ADMIN | Delete slot (`204`) |
| GET | `/api/slots` | authenticated | List slots ordered by start time, with `booked` / `bookedBy` |
| GET | `/api/slots/{id}` | authenticated | Slot detail |
| POST | `/api/slots/{id}/book` | authenticated | Book slot (`201`, or `409` if taken/closed) |
| GET | `/api/bookings/me` | authenticated | Current user's bookings |
| DELETE | `/api/bookings/{id}` | owner / ADMIN | Cancel booking (`204`) |

Example error body:

```json
{
  "timestamp": "2026-12-23T10:15:30.123Z",
  "status": 409,
  "error": "Conflict",
  "message": "Slot is already booked",
  "path": "/api/slots/1/book"
}
```

## Local development (no Docker required)

Requirements: **Java 21+** and **Maven 3.9+**.

```powershell
# 1. Start the backend (in-memory H2)
cd backend
mvn spring-boot:run

# 2. In another terminal, start the frontend
cd frontend
npm install
npm run dev
```

Open **http://localhost:5173** (API is on http://localhost:8080; H2 console at http://localhost:8080/h2-console with JDBC URL `jdbc:h2:mem:slotsure`, user `sa`, blank password).

Seeded demo accounts (admin is seeded, never created via public signup):

| Username | Password | Role |
|---|---|---|
| `admin` | `admin123` | ADMIN |
| `alice` | `alice123` | USER |
| `bob` | `bob123` | USER |

Quick curl-free PowerShell test of the full API flow:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/api-smoke.ps1
```

## Tests & load test

```powershell
# Unit/integration + concurrency tests (6 tests, 5 rounds x 20 simultaneous bookings)
cd backend
mvn test

# Standalone load test against a running backend (50 simultaneous users x 5 rounds = 250 attempts)
java load-test/LoadTest.java http://localhost:8080 50 5
```

Expected load-test result:

```
Round 1: 201=1, 409=49, other=0 | ...
...
PASS: 250 simultaneous booking attempts across 5 slots -> exactly 5 bookings created.
```

`ConcurrentBookingTest` uses a `CountDownLatch` gate to release 20 threads at the exact same instant and asserts **exactly one `201`** and **`USERS - 1` `409`s** on every round.

## Docker Compose (PostgreSQL + Redis + backend + frontend)

```powershell
docker compose up --build
```

- Frontend: http://localhost:3000
- Backend: http://localhost:8080
- PostgreSQL: `localhost:5432`, Redis: `localhost:6379`

The `prod` Spring profile activates PostgreSQL, Redis rate limiting (`30 booking attempts/minute/user` by default), and uses env vars `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `JWT_SECRET`.

## AWS deployment outline

1. **ECR** — push `backend` and `frontend` images built from their Dockerfiles.
2. **RDS for PostgreSQL** — managed database (Multi-AZ for production), store credentials in **SSM Parameter Store / Secrets Manager**.
3. **ElastiCache for Redis** — managed Redis for the rate limiter.
4. **ECS Fargate + ALB** — run the task definition in [`aws/task-definition.json`](aws/task-definition.json); the frontend container forwards `/api` to `127.0.0.1:8080` inside the awsvpc task, ALB terminates TLS and routes port 80/443 to the frontend target group.
5. **CloudWatch** — container logs via `awslogs`, health checks on `GET /health`.

Set a strong `JWT_SECRET` (at least 32 bytes) via SSM; never commit secrets.

## Resume talking points

- Built a concurrent slot-booking platform in Java 21 / Spring Boot 3.5 with JWT + BCrypt role-based security, JPA, PostgreSQL, Redis, React, and Docker Compose / AWS ECS deployment config.
- Eliminated double booking under concurrent traffic using a `PESSIMISTIC_WRITE` row lock plus a `UNIQUE(slot_id)` database constraint, returning `409 Conflict` on contention; verified with 250 simultaneous booking attempts across 5 slots (exactly 5 successful bookings, 0 duplicates).
- Implemented global exception handling with structured JSON errors (`400/401/403/404/409/429/500`), Bean Validation, and 6 JUnit/Spring Boot integration tests including a `CountDownLatch` concurrency test.
- Added a Redis fixed-window rate limiter (active in the `prod` profile) to protect booking endpoints from bursts.
