<div align="center">

# Cinema Booking API

English | [Tiếng Việt](README.vi.md)

[![Tech stack](https://skillicons.dev/icons?i=java,spring,hibernate,postgres,redis,nginx,maven,docker,githubactions)](#tech-stack)

[![CI](https://github.com/14m6d4/se-phase-01/actions/workflows/ci.yml/badge.svg)](https://github.com/14m6d4/se-phase-01/actions/workflows/ci.yml)
[![OpenAPI 3.1](https://img.shields.io/badge/OpenAPI-3.1-6BA539?logo=openapiinitiative&logoColor=white)](docs/openapi.json)
[![Docker image on GHCR](https://img.shields.io/badge/image-ghcr.io-2496ED?logo=docker&logoColor=white)](https://github.com/14m6d4/se-phase-01/pkgs/container/se-phase-01)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
![Java 21](https://img.shields.io/badge/Java-21-007396?logo=openjdk&logoColor=white)
![Spring Boot 4.1](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![Spring Security 7.1](https://img.shields.io/badge/Spring%20Security-7.1-6DB33F?logo=springsecurity&logoColor=white)
![Hibernate 7.4](https://img.shields.io/badge/Hibernate-7.4-59666C?logo=hibernate&logoColor=white)
![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql&logoColor=white)
![Redis 7](https://img.shields.io/badge/Redis-7-DC382D?logo=redis&logoColor=white)
![Nginx 1.27](https://img.shields.io/badge/Nginx-1.27-009639?logo=nginx&logoColor=white)
![Flyway 12](https://img.shields.io/badge/Flyway-12-CC0200?logo=flyway&logoColor=white)
![JUnit 6](https://img.shields.io/badge/JUnit-6-25A162?logo=junit5&logoColor=white)
![Testcontainers 2](https://img.shields.io/badge/Testcontainers-2-291A3F)
![k6](https://img.shields.io/badge/k6-load%20test-7D64FF?logo=k6&logoColor=white)

A REST backend for a cinema chain. Admins run the catalogue of cinemas, auditoriums, movies, showtimes and admin accounts; customers verify their email, hold seats and pay for them. Developed for the Software Architecture course at VNU University of Engineering and Technology (UET).

</div>

## Table of contents

- [Features](#features)
- [Domain model](#domain-model)
- [Booking lifecycle](#booking-lifecycle)
- [Architecture](#architecture)
- [Assignment requirements](#assignment-requirements)
- [Tech stack](#tech-stack)
- [Getting started](#getting-started)
- [API overview](#api-overview)
- [Testing](#testing)
- [Performance](#performance)
- [CI/CD](#cicd)
- [Known issues](#known-issues)
- [How these issues are addressed](#how-these-issues-are-addressed)
- [Documentation](#documentation)
- [License](#license)

## Features

**Catalogue & admin management (Admin)**
- Cinemas and auditoriums. An auditorium's seat layout is generated from its size (up to 26 rows), and each row is Standard, VIP or Couple. Layouts are cached per auditorium with Caffeine (`auditoriumById`).
- Movies and showtimes. `GET /api/movies` supports pagination (`page`, `size` + pagination headers). A showtime ends after the movie's length plus 15 minutes of cleaning, and two showtimes in the same auditorium can't overlap.
- Showtime cancellation with a reason (equipment failure, power outage, emergency, other). One transaction refunds the paid bookings and releases the unpaid ones.
- Multi-admin management (`GET/POST /api/admins`, enable/disable), runtime password rotation (`PUT /api/me/password`) without restarting the service, and an administrative audit log (`GET /api/audit-logs`).

**Booking (Customer)**
- Self-registration, email verification before booking (`POST /api/me/verification`, `POST /api/auth/verify-email`), JWT login, and token-revoking logout (`POST /api/auth/logout` backed by a Redis blacklist).
- Showtimes filtered by date, cinema and movie, and a live seat map with availability and prices.
- 1 to 8 seats per booking, held for 10 minutes, with seat-hoarding protection (at most 3 hold attempts per customer within 15 minutes).
- Payment through a `PaymentGateway` adapter (`SandboxPaymentGateway`) supporting declined cards (`402`) and idempotent retries via `Idempotency-Key`, recorded in `payment_transaction`.
- Concurrent seat contention protected by distributed Redis seat locks (`RedisSeatLockManager`) backed by a PostgreSQL unique constraint so a seat can never be sold twice.

**Platform**
- OpenAPI 3.1 documentation with Swagger UI.
- Every error in [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) Problem Details format.
- Distributed per-IP API rate limiting backed by Redis and Lua scripts (`429` with `Retry-After`).
- Versioned schema migrations with Flyway (`V1`–`V12`).
- Health and metrics endpoints through Spring Boot Actuator.
- Multi-instance Docker Compose deployment (`app` + `app-2` behind Nginx, with PostgreSQL and Redis) and Docker image published to GitHub Container Registry.

## Domain model

```mermaid
erDiagram
    CINEMA ||--o{ AUDITORIUM : has
    AUDITORIUM ||--|{ SEAT : "laid out as"
    AUDITORIUM ||--o{ SHOWTIME : hosts
    MOVIE ||--o{ SHOWTIME : "screened as"
    ACCOUNT ||--o{ BOOKING : places
    ACCOUNT ||--o{ HOLD_ATTEMPT : "rate-limited by"
    ACCOUNT ||--o{ AUDIT_LOG : "acts in"
    SHOWTIME ||--o{ BOOKING : "booked for"
    SHOWTIME ||--o{ HOLD_ATTEMPT : "attempted on"
    BOOKING ||--|{ BOOKED_SEAT : "holds 1 to 8"
    BOOKING ||--o{ PAYMENT_TRANSACTION : "charged via"
    SEAT ||--o{ BOOKED_SEAT : "taken by"

    ACCOUNT {
        string email
        string role
        boolean enabled
        boolean email_verified
    }
    SEAT {
        string row_letter
        int seat_number
        string type
    }
    SHOWTIME {
        timestamptz starts_at
        timestamptz ends_at
        bigint base_price
        string status
    }
    BOOKING {
        string status
        timestamptz expires_at
    }
    BOOKED_SEAT {
        bigint price
    }
    PAYMENT_TRANSACTION {
        string kind
        string idempotency_key
        bigint amount
        string status
        string gateway_ref
    }
    AUDIT_LOG {
        string action
        string target_type
        timestamptz occurred_at
    }
```

The database enforces four key integrity rules on its own:

- `booked_seat` has `UNIQUE(showtime_id, seat_id)`, so a seat is booked at most once per showtime.
- A partial unique index allows one `PENDING` booking per customer.
- An exclusion constraint rejects overlapping showtimes in the same auditorium, ignoring cancelled ones.
- `payment_transaction` has `UNIQUE(kind, idempotency_key)` to guarantee idempotent payment charge/refund records.

[`GLOSSARY.md`](GLOSSARY.md) defines each domain term (Hold, Pending, Refunded and the rest).

## Booking lifecycle

```mermaid
stateDiagram-v2
    [*] --> Pending: POST /bookings (verified email, seats held 10 min)
    Pending --> Confirmed: payment succeeds within hold
    Pending --> Pending: payment declined (402, hold stays live)
    Pending --> Expired: hold lapses
    Pending --> [*]: customer abandons (DELETE) or admin cancels the showtime
    Expired --> [*]: deleted when its seats are booked or its customer books again
    Confirmed --> Refunded: admin cancels the showtime
```

Each booked seat keeps the price it had when the booking was made, so later price changes don't affect it:

| Seat type | Price |
|---|---|
| Standard | base price |
| VIP | base price + 20,000 VND |
| Couple | 2 × base price + 10,000 VND |

A customer must verify their email before booking, can attempt at most 3 holds per 15 minutes, and can have only one live pending booking at a time. A showtime can't be booked once it has started. Payment accepts an optional `Idempotency-Key` header and `paymentMethodToken` (`tok_decline` / `fail` returns `402` without dropping the hold), and paying a confirmed booking again returns it unchanged. The [booking walkthrough](docs/booking-walkthrough.md) runs the lifecycle on a live service.

## Architecture

The service runs as two stateless replicas (`app`, `app-2`) behind an **Nginx** load balancer, sharing **PostgreSQL** for durable state and **Redis** for distributed coordination (JWT blacklist, API rate limits, seat locks), with **Caffeine** caching immutable auditorium layouts in memory. Inside each replica, the code follows a strict layered architecture under `vn.edu.uet.cinema`.

```mermaid
flowchart LR
    client([HTTP client]) --> nginx["<b>Nginx</b><br/>load balancer (:8088)"]
    nginx --> app1
    nginx --> app2["<b>app-2</b><br/>Cinema replica"]
    subgraph app1 ["<b>app</b> (Cinema service)"]
        api["<b>api</b><br/>controllers, DTOs,<br/>rate-limit filter, error mapping"]
        business["<b>business</b><br/>domain models, services,<br/>port interfaces (JDK only)"]
        persistence["<b>persistence</b><br/>JPA, Redis, Caffeine,<br/>payment gateway adapters"]
        config["<b>config</b><br/>security, wiring, cache,<br/>lock & revocation wrappers"]
        api --> business
        persistence -- implements --> business
        config -.-> api & business & persistence
    end
    persistence --> db[(PostgreSQL)]
    persistence --> redis[(Redis)]
    app2 --> db
    app2 --> redis
```

| Layer | Responsibility | Allowed dependencies |
|---|---|---|
| `api` | Maps HTTP to use cases, rate-limits requests, validates input, renders errors | `business`, Spring Web |
| `business` | Domain rules, use cases, repository and gateway interfaces | JDK only |
| `persistence` | Implements business ports using JPA, Redis, Caffeine and payment gateway adapters | `business`, JPA, Redis, Caffeine |
| `config` | Security rules, bean wiring, caching, OpenAPI, cross-cutting wrappers (`BeanPostProcessor`) | everything |

Design decisions:

- The business layer imports no Spring, JPA, Redis or web code. It owns the repository/port interfaces and the persistence layer implements them, so business rules can be read and unit tested on their own ([ADR 0001](docs/adr/0001-framework-free-business-layer.md)).
- `ArchitectureTest` (ArchUnit) fails the build when a layer imports a package it is not allowed to.
- Spring Security's filter chain validates the JWT (including Redis blacklist revocation checks via `TokenRevocationConfig`) before any controller runs. Every access rule is in `config/SecurityConfig.java`, and controllers have no auth code.
- Seat contention combines a distributed Redis lock (`RedisSeatLockManager` wrapped around `BookingService` in `SeatContentionConfig`, acquiring `SET NX PX` keys sorted by `seatId` and releasing via Lua script, with local `ReentrantLock` fallback if Redis is down) with the PostgreSQL `UNIQUE(showtime_id, seat_id)` constraint as the final source of truth ([ADR 0004](docs/adr/0004-seat-contention-via-unique-constraint-and-lazy-holds.md)).

When two Customers race for the same Seat, the distributed Redis lock rejects the contention immediately, and the database unique index still guarantees safety on any fallback/race:

```mermaid
sequenceDiagram
    actor A as Customer A
    actor B as Customer B
    participant S as Cinema service (app / app-2)
    participant R as Redis
    participant DB as PostgreSQL
    A->>S: POST /bookings (Seat A2)
    B->>S: POST /bookings (Seat A2)
    S->>R: tx A: SET NX PX lock:seat:{showtime}:A2
    S->>R: tx B: SET NX PX lock:seat:{showtime}:A2
    R-->>S: tx A acquired lock
    R-->>S: tx B lock already held
    S-->>B: 409 Problem Details, seatIds: [A2]
    S->>DB: tx A: Showtime FOR SHARE, delete lapsed Holds, insert Booking + booked_seat(A2)
    DB-->>S: tx A commits (UNIQUE(showtime_id, seat_id) enforced)
    S->>R: tx A: Lua unlock lock:seat:{showtime}:A2
    S-->>A: 201 Pending, Hold for 10 min
    Note over S,DB: If Redis is unavailable, falls back to local locks<br/>and PostgreSQL UNIQUE(showtime_id, seat_id) settles any race
```

## Assignment requirements

| Requirement | Where it is met |
|---|---|
| REST + JSON with POST, GET and DELETE | [API overview](#api-overview) |
| OpenAPI / Swagger specification | springdoc, Swagger UI at `/swagger-ui.html`, baseline export in [`docs/openapi.json`](docs/openapi.json) |
| Layered architecture, business layer free of web and DB imports | `api` → `business` ← `persistence`, enforced by an ArchUnit test ([ADR 0001](docs/adr/0001-framework-free-business-layer.md)) |
| Repository / data access layer with an ORM | Spring Data JPA (Hibernate) adapters implementing business-layer repository interfaces |
| Login, at least one authenticated GET and POST | JWT login; `GET /api/bookings`, `POST /api/bookings` and more |
| Authentication through framework middleware | Spring Security filter chain, access rules declared once in `SecurityConfig` |
| Docker | Multi-stage [`Dockerfile`](Dockerfile), [`docker-compose.yml`](docker-compose.yml), image published to GHCR |
| Load test on a Kaggle CPU notebook | [`loadtest/`](loadtest/README.md) with k6 ([ADR 0003](docs/adr/0003-load-test-on-kaggle-without-docker.md)), results in [`docs/loadtest-baseline.md`](docs/loadtest-baseline.md) |

## Tech stack

| Area | Technology |
|---|---|
| Language & runtime | Java 21 |
| Framework | Spring Boot 4.1 (Web MVC, Validation, Cache, Actuator) |
| Security | Spring Security 7, OAuth2 Resource Server (HS256 JWT + Redis revocation blacklist), BCrypt |
| Persistence | Spring Data JPA / Hibernate 7, PostgreSQL 17, Flyway (`V1`–`V12`) |
| Caching & distributed state | Caffeine (in-memory seat layout cache), Redis 7 / Spring Data Redis (rate limit, token blacklist, seat locks) |
| Load balancing | Nginx 1.27 (round-robin across `app` and `app-2`) |
| API documentation | springdoc-openapi, Swagger UI |
| Testing | JUnit 6, Testcontainers (PostgreSQL & Redis), ArchUnit |
| Build & delivery | Maven Wrapper, Docker, GitHub Actions, GHCR |
| Load testing | k6 |

## Getting started

You need Docker with Docker Compose.

```bash
git clone https://github.com/14m6d4/se-phase-01.git
cd se-phase-01
cp .env.example .env          # set your own secrets in .env
docker compose up --build
```

The service is ready when both app replicas log `Started CinemaApplication`.

| URL | Purpose |
|---|---|
| http://localhost:8088/swagger-ui.html | Interactive API docs (via Nginx load balancer) |
| http://localhost:8088/v3/api-docs | Live OpenAPI specification (JSON; `/v3/api-docs.yaml` for YAML) |
| http://localhost:8088/actuator/health | Health check |

Docker Compose runs **5 containers** (`nginx`, `app`, `app-2`, `db`, `redis`), all bound to `127.0.0.1` only:
- `nginx` → `127.0.0.1:8088` (main entry point balancing traffic across `app` and `app-2`)
- `app` → `127.0.0.1:8081` (direct access to replica 1 if needed)
- `db` (PostgreSQL 17) → `127.0.0.1:5433`
- `redis` (Redis 7) → `127.0.0.1:6379`

The initial Admin account is bootstrapped from `ADMIN_EMAIL` and `ADMIN_PASSWORD` when no active admin exists (and can rotate its password at runtime via `PUT /api/me/password`). Compose refuses to start if a required variable is missing.

The [development guide](docs/development.md) covers running without Compose, every environment variable, a `curl` login example and the project layout.

## API overview

Base path: `/api`. Swagger UI (`/swagger-ui.html`) and `/v3/api-docs` serve the live request and response schemas (note: [`docs/openapi.json`](docs/openapi.json) currently holds the Phase 1 snapshot).

| Resource | Endpoint | Access |
|---|---|---|
| **Auth** | `POST /auth/register` | Public |
| | `POST /auth/login` | Public |
| | `POST /auth/verify-email` | Public |
| | `POST /auth/logout` | Authenticated |
| | `GET /me`, `PUT /me/password`, `POST /me/verification` | Authenticated |
| **Admins** | `GET /admins`, `POST /admins` | Admin |
| | `POST /admins/{id}/enable`, `POST /admins/{id}/disable` | Admin |
| | `GET /audit-logs?limit=` | Admin |
| **Cinemas** | `GET /cinemas`, `GET /cinemas/{id}` | Public |
| | `POST /cinemas`, `PUT /cinemas/{id}`, `DELETE /cinemas/{id}` | Admin |
| **Auditoriums** | `GET /cinemas/{id}/auditoriums`, `GET /auditoriums/{id}` | Public |
| | `POST /cinemas/{id}/auditoriums`, `DELETE /auditoriums/{id}` | Admin |
| **Movies** | `GET /movies?page=&size=`, `GET /movies/{id}` | Public |
| | `POST /movies`, `PUT /movies/{id}`, `DELETE /movies/{id}` | Admin |
| **Showtimes** | `GET /showtimes?date=&cinemaId=&movieId=` | Public |
| | `GET /showtimes/{id}`, `GET /showtimes/{id}/seats` | Public |
| | `POST /showtimes`, `DELETE /showtimes/{id}` | Admin |
| | `POST /showtimes/{id}/cancellation` | Admin |
| **Bookings** | `GET /bookings`, `GET /bookings/{id}` | Customer |
| | `POST /bookings`, `DELETE /bookings/{id}` | Customer |
| | `POST /bookings/{id}/payment` *(optional `Idempotency-Key` header & `paymentMethodToken`)* | Customer |

Notes on key endpoints:
- `GET /api/movies?page=0&size=20` (max `size=100`) returns pagination metadata in response headers: `X-Total-Count`, `X-Total-Pages`, `X-Page`, `X-Page-Size`.
- `POST /api/auth/logout` revokes the current JWT in Redis until its expiration (hidden from Swagger UI via `@Hidden`).

A login returns a bearer token valid for one hour; send it as `Authorization: Bearer <token>`. Every error is `application/problem+json`:

| Status | Meaning |
|---|---|
| `400` | Invalid request body or parameters |
| `401` | Missing, invalid, expired or revoked token; invalid credentials |
| `402` | Payment declined by the payment gateway (hold remains `Pending`) |
| `403` | Authenticated but lacking the required role |
| `404` | Resource not found (including another customer's booking) |
| `409` | Business rule violation, e.g. seat already taken, email unverified, overlapping showtime, hold expired |
| `429` | API rate limit exceeded (`Retry-After` header) or seat-hold rate limit exceeded |
| `503` | Rate-limiting Redis backend unavailable |

Money is an integer amount in VND. Timestamps are ISO-8601 with an offset. The service runs on `Asia/Ho_Chi_Minh`, and `?date=` covers that calendar day in Vietnam time.

## Testing

```bash
./mvnw verify
```

Docker must be running, because the integration tests start real PostgreSQL and Redis containers through Testcontainers. The suite has four kinds of test:

- Unit tests for the business layer, which need no Spring context.
- Integration tests for controllers, repositories, caching, token revocation, rate limiting and seat contention against PostgreSQL and Redis.
- Architecture tests (ArchUnit) for the layer rules.
- Contract tests checking that the generated OpenAPI specification lists every operation, error response and security requirement.

## Performance

### Phase 1 Kaggle baseline

The Phase 1 capacity baseline uses [k6](https://k6.io/) v2.3.0 on two independent public Kaggle CPU notebooks (single service instance + PostgreSQL). The service, PostgreSQL and k6 share each notebook, with k6 pinned to one CPU and the service plus PostgreSQL on CPUs 1-3. [`docs/loadtest-baseline.md`](docs/loadtest-baseline.md) records the source snapshot, stepped results, telemetry and comparison. Rates are in it/s, completed workflows per second; browse and book make two HTTP requests per workflow.

![Capacity baseline summary](docs/loadtest/summary.png)

| Scenario | Highest held, it/s (Run 1 / Run 2) | Gave out first |
|---|---:|---|
| account | 1,200 / 1,200 | Application request queue (Tomcat threads, Hikari pending) |
| browse | 400 / 400 | Inconclusive: k6 at 92-93% of its one core |
| book | 50 / none | Not identified; high iowait is the first lead |
| contention | 200 / 400 | PostgreSQL and app contention on the seat-status query |
| race | 200 / 300 | PostgreSQL and app contention on the seat-status query |

These are the highest configured steps that held under the baseline rules. They are not a measure of the service's maximum capacity. All 21 contention and race steps passed SQL verification: no Seat was booked twice, and the `201` and `409` counts add up. Under contention, the query that reads a Showtime's taken Seats (`booking` joined with `booked_seat`) used 51-149 s of database time per step, which makes it the first target for phase 2.

### Local Phase 2 multi-instance run

Measured on the current `main` branch (`nginx` + 2 replicas `app`/`app-2` + PostgreSQL 17 + Redis 7 in Docker Desktop on a local Windows host: Intel Core i7-1255U, 16 GB RAM, k6 v2.3.0, 20 s steps, `RATE_LIMIT_ENABLED=false` so localhost isn't throttled by the 60 req/min IP limit, and seeded accounts updated to `email_verified = true`). The same ADR 0007 pass/break rules apply (`p95 <= 200 ms`, unexpected failure rate `<= 1%`, checks `>= 99%`, `0` dropped iterations, achieved rate `>= 95%` of target).

| Scenario | Highest held (it/s) | Latency at highest held (p50 / p95 / p99) | Observation at next step |
|---|---:|---|---|
| account | 800 | 6.0 / 35.2 / 96.2 ms | At 1,200 it/s: p95 stayed 42.8 ms (1,197.1 it/s achieved) but dropped 49 iterations; saturated at 1,600 it/s (p95 564.5 ms) |
| browse | 400 *(800 req/s)* | 8.8 / 38.9 / 101.0 ms | Caffeine layout cache kept p95 at 38.9 ms at 400 it/s; saturated around 404–492 it/s on the 600–800 it/s steps |
| contention | 400 | 5.5 / 32.7 / 176.1 ms | SQL check passed (`0` duplicate seats). At 800 it/s: p95 stayed 34.2 ms (786.2 it/s, 0 dropped), failing only on 1.15% Docker Desktop port-forwarder connection refusals on `127.0.0.1:8088` |
| book | N/A *(blocked at 50)* | — | Hit HTTP `429` (`Too many seat hold attempts`): Phase 2 seat-hoarding protection limits each customer to 3 holds / 15 min, while the Phase 1 `book.js` script reuses the same VUs/customers repeatedly |
| race | N/A *(blocked at 50)* | — | Same as `book`: repeated wins by the same VU/customer trigger HTTP `429` from `HoldRateLimiter` |

Because this run shares a local Windows Docker Desktop host (including its loopback port forwarder), absolute caps are not directly comparable to the Kaggle Linux baseline; however, `contention` latency dropped sharply (p95 `32.7–34.2 ms` up to 800 it/s) thanks to Redis seat locking and two app replicas, and `browse` sustained 400 it/s (`800 req/s`) at `38.9 ms` p95 with Caffeine caching. Also note that `loadtest/seed.sql` and `book.js`/`race.js` were authored for Phase 1 and need updating to support `V11` (`email_verified = true` and larger distinct-customer rotation for `HoldRateLimiter`).

Additional Phase 2 targeted benchmark reports are recorded in [`docs/seat-layout-cache-report.md`](docs/seat-layout-cache-report.md), [`docs/movie-pagination-report-en.md`](docs/movie-pagination-report-en.md) and [`docs/rate-limiting-report-en.md`](docs/rate-limiting-report-en.md). [`loadtest/`](loadtest/README.md) has the scenarios, seed data and reproduction steps.

## CI/CD

GitHub Actions ([`ci.yml`](.github/workflows/ci.yml)) runs on pull requests and on pushes to `main`. A change that touches only `docs/`, Markdown files or `LICENSE` skips it.

1. The `verify` job runs the load-test helper checks and `./mvnw verify`.
2. On a push to `main`, the `image` job builds the Docker image and pushes it to `ghcr.io/14m6d4/se-phase-01`, tagged `latest` and with the commit SHA.

## Known issues

Phase 1 deliberately stopped short of these 10 issues; Phase 2 addresses them incrementally and verifies impact with tests and benchmarks.

| Issue | Severity | Impact | Phase 2 direction | Current status |
|---|---|---|---|---|
| Seat hoarding | High | Many free accounts can together keep a Showtime's Seats held without paying | Rate-limit holds, verify email before booking | Addressed |
| Simulated payment | High | No gateway: payments can't fail and refunds move no money | Integrate a payment gateway; make charges and refunds idempotent | Partially addressed |
| Tokens can't be revoked | High | A leaked token works for its full hour; no logout | Short-lived access tokens plus revocable refresh tokens | Addressed (via blacklist) |
| No rate limiting | High | Login can be brute-forced and endpoints flooded | Per-IP and per-account limits | Partially addressed |
| One Admin | Medium | The Admin comes from env vars; no audit; rotating the password needs a restart | Admin management and an audit log | Addressed |
| Seat contention settled by the database alone | Medium | Under contention the service holds 200-400 it/s, and most database time goes to reading which Seats are taken | Cheaper seat-status reads, then compare pessimistic locking, optimistic locking and a booking queue ([ADR 0004](docs/adr/0004-seat-contention-via-unique-constraint-and-lazy-holds.md)) | Partially addressed |
| Seat layouts re-read every request | Medium | The most expensive browse query, though a layout never changes | Cache layouts per Auditorium | Addressed |
| Single instance | Medium | No failover or horizontal scaling; CI publishes an image but nothing deploys it | Several instances behind a load balancer | Addressed (Docker Compose) |
| Thin observability | Low | Health and metrics only | Tracing, structured logs, alerts | Open |
| No pagination | Low | `GET /movies`, `/cinemas` and `/bookings` return every row | `page` and `size` parameters | Partially addressed (1/3) |

## How these issues are addressed

Below is how each addressed or partially addressed issue is implemented on `main` (and what remains open):

1. **Seat hoarding — Addressed**
   - **Solution**: Added email verification fields (`email_verified`, `verification_token`, `verification_expires_at`) and a `hold_attempt` table (`V11__email_verification_and_hold_rate_limit.sql`). Customers must verify their email via `POST /api/me/verification` + `POST /api/auth/verify-email` before `BookingService.book(...)` allows a hold (`409` if unverified). `JpaHoldRateLimiter` tracks attempts per customer and rejects more than **3 holds within 15 minutes** (`429 Too Many Requests`).

2. **One Admin — Addressed**
   - **Solution**: Added `enabled` on `account` and an `audit_log` table (`V10__admin_management_and_audit.sql`). Existing admins can create, list, enable and disable other admins (`GET/POST /api/admins`, `POST /api/admins/{id}/enable|disable`, preventing self-disable or disabling the last active admin), any authenticated user can rotate their password without restarting (`PUT /api/me/password`), and `AuditService` records administrative actions queryable via `GET /api/audit-logs?limit=`.

3. **Seat layouts re-read every request — Addressed**
   - **Solution**: Configured Caffeine cache `auditoriumById` (max 500 entries, 10-minute write TTL, wrapped in `TransactionAwareCacheManagerProxy`) in `CacheConfig.java` and annotated `JpaAuditoriumRepository.findById` / `save` / `deleteById` with `@Cacheable` / `@CacheEvict`. Verified in [`docs/seat-layout-cache-report.md`](docs/seat-layout-cache-report.md).
   - **Trade-off**: Cache is per-instance in memory; evictions on one replica do not actively invalidate the other replica until TTL expiry (low risk since auditorium layouts are immutable once created).

4. **Single instance — Addressed (local Docker Compose / load-test)**
   - **Solution**: Updated `docker-compose.yml` to run two stateless application replicas (`app`, `app-2`) behind an **Nginx 1.27** round-robin load balancer (`nginx/nginx.conf`, exposed on `127.0.0.1:8088`), sharing PostgreSQL and Redis.
   - **Remaining**: Automated CD deployment to a remote production cluster is not set up yet.

5. **Simulated payment — Partially addressed**
   - **Solution**: Introduced `PaymentGateway`, `PaymentProcessor`, `PaymentTransaction` and table `payment_transaction` (`V12__payment_transactions_and_idempotency.sql` with `UNIQUE(kind, idempotency_key)`). `POST /api/bookings/{id}/payment` accepts an `Idempotency-Key` header and `paymentMethodToken`; `SandboxPaymentGateway` deterministically declines `tok_decline`/`fail` with `402 Payment Required` while keeping the hold live.
   - **Remaining**: Still uses an in-process `SandboxPaymentGateway` rather than an external payment provider, and `PaymentProcessor.refund(...)` is implemented in the business layer but not yet wired into the showtime cancellation flow (`JpaShowtimeRepository.cancel` still updates booking status via SQL only).

6. **Tokens can't be revoked — Addressed (via Redis blacklist)**
   - **Solution**: Added `POST /api/auth/logout` (`TokenRevocationController`), `UniqueJtiJwtEncoder` and `RevocableJwtDecoder` (`TokenRevocationConfig`), and `RedisTokenBlacklist` storing SHA-256 hashes of revoked tokens in Redis with TTL matching the token's remaining lifetime (with in-memory fallback if Redis is unreachable).
   - **Difference from Phase 2 direction**: Keeps 1-hour access tokens + server-side Redis revocation blacklist rather than introducing short-lived access tokens + refresh tokens.

7. **No rate limiting — Partially addressed**
   - **Solution**: Added `ApiRateLimitFilter` + `RedisRateLimitStore` using an atomic Redis Lua script (`INCR` + `EXPIRE`) across `/api/**`, returning `429` with `Retry-After` (and `503` if Redis is unavailable), plus `ClientIpResolver` trusting forwarded headers only from configured proxy IPs (`nginx`). Verified in [`docs/rate-limiting-report-en.md`](docs/rate-limiting-report-en.md).
   - **Remaining**: General API rate limiting is per-IP only (enabled in Docker Compose, default `false` in `application.yml`). Per-account limiting exists for seat holds (`HoldRateLimiter`) but not yet across other endpoints such as login.

8. **Seat contention settled by the database alone — Partially addressed**
   - **Solution**: Added `RedisSeatLockManager` wrapped around `BookingService.book(...)` via `SeatContentionConfig` (`BeanPostProcessor`). Locks are acquired in ascending `seatId` order (`SET NX PX`, 10s TTL) to avoid deadlocks, released atomically via Lua script, and fall back to local `ReentrantLock` if Redis is unavailable; PostgreSQL `UNIQUE(showtime_id, seat_id)` remains the final guard.
   - **Remaining**: The read-heavy seat-occupancy query (`BookingEntityRepository.findOccupiedSeats`) identified in the Phase 1 baseline has not yet been optimized or cached.

9. **No pagination — Partially addressed (1/3 endpoints)**
   - **Solution**: Added `page` (0-based) and `size` (1–100, default 20) pagination to `GET /api/movies` with metadata headers (`X-Total-Count`, `X-Total-Pages`, `X-Page`, `X-Page-Size`). Verified in [`docs/movie-pagination-report-en.md`](docs/movie-pagination-report-en.md).
   - **Remaining**: `GET /api/cinemas` and `GET /api/bookings` still return unpaginated lists.

10. **Thin observability — Open**
    - Still exposes Actuator `health` and `metrics` only on `main`; structured logs, distributed tracing and alerts remain to be merged/integrated.

## Documentation

| Document | What it covers |
|---|---|
| [`GLOSSARY.md`](GLOSSARY.md) | Domain terms: Cinema, Showtime, Booking, Hold, Refunded and the rest |
| [`docs/openapi.json`](docs/openapi.json) | Phase 1 OpenAPI 3.1 snapshot (use `/v3/api-docs` on a running instance for the latest schema) |
| [`docs/booking-walkthrough.md`](docs/booking-walkthrough.md) | Step-by-step booking demo in Swagger UI or with `curl` |
| [`docs/development.md`](docs/development.md) | Running without Compose, configuration, project layout |
| [`docs/adr/`](docs/adr/) | Architecture decisions and why they were made |
| [`docs/loadtest-baseline.md`](docs/loadtest-baseline.md) | Accepted Kaggle load-test results |
| [`docs/seat-layout-cache-report.md`](docs/seat-layout-cache-report.md) | Caffeine seat-layout cache benchmark and evidence |
| [`docs/movie-pagination-report-en.md`](docs/movie-pagination-report-en.md) | Movie pagination benchmark report (Vietnamese: [`docs/movie-pagination-report.md`](docs/movie-pagination-report.md)) |
| [`docs/rate-limiting-report-en.md`](docs/rate-limiting-report-en.md) | Redis distributed API rate-limiting report (Vietnamese: [`docs/rate-limiting-report.md`](docs/rate-limiting-report.md)) |
| [`loadtest/README.md`](loadtest/README.md) | Load-test scenarios, seed data, and how to run them locally or on Kaggle |

## License

Released under the [MIT License](LICENSE).
