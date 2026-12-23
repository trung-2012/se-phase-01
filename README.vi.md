<div align="center">

# Cinema Booking API

[English](README.md) | Tiếng Việt

[![Tech stack](https://skillicons.dev/icons?i=java,spring,hibernate,postgres,redis,nginx,maven,docker,githubactions)](#công-nghệ)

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

Backend REST cho một chuỗi rạp chiếu phim. Admin quản lý danh mục rạp, phòng chiếu, phim, suất chiếu và tài khoản quản trị; khách hàng xác minh email, giữ ghế rồi thanh toán. Đồ án học phần Kiến trúc phần mềm tại Trường Đại học Công nghệ, ĐHQGHN (UET).

</div>

## Mục lục

- [Tính năng](#tính-năng)
- [Mô hình miền](#mô-hình-miền)
- [Vòng đời đơn đặt vé](#vòng-đời-đơn-đặt-vé)
- [Kiến trúc](#kiến-trúc)
- [Yêu cầu của bài tập](#yêu-cầu-của-bài-tập)
- [Công nghệ](#công-nghệ)
- [Bắt đầu](#bắt-đầu)
- [Tổng quan API](#tổng-quan-api)
- [Kiểm thử](#kiểm-thử)
- [Hiệu năng](#hiệu-năng)
- [CI/CD](#cicd)
- [Vấn đề đã biết](#vấn-đề-đã-biết)
- [Cách giải quyết các vấn đề đã biết](#cách-giải-quyết-các-vấn-đề-đã-biết)
- [Tài liệu](#tài-liệu)
- [Giấy phép](#giấy-phép)

## Tính năng

**Quản lý danh mục & tài khoản quản trị (Admin)**
- Rạp và phòng chiếu. Sơ đồ ghế của phòng chiếu được sinh ra từ kích thước phòng (tối đa 26 hàng), mỗi hàng là Standard, VIP hoặc Couple. Sơ đồ ghế được cache theo từng phòng chiếu bằng Caffeine (`auditoriumById`).
- Phim và suất chiếu. `GET /api/movies` hỗ trợ phân trang (`page`, `size` kèm pagination headers). Một suất chiếu kết thúc sau thời lượng phim cộng 15 phút dọn phòng, và hai suất chiếu trong cùng một phòng không được chồng giờ.
- Hủy suất chiếu kèm lý do (hỏng thiết bị, mất điện, sự cố khẩn cấp, lý do khác). Một transaction hoàn tiền cho các đơn đã thanh toán và trả ghế của các đơn chưa thanh toán.
- Quản lý nhiều tài khoản Admin (`GET/POST /api/admins`, bật/tắt Admin), đổi mật khẩu không cần khởi động lại (`PUT /api/me/password`), và ghi nhận nhật ký quản trị (`GET /api/audit-logs`).

**Đặt vé (Khách hàng)**
- Tự đăng ký tài khoản, xác minh email trước khi đặt vé (`POST /api/me/verification`, `POST /api/auth/verify-email`), đăng nhập bằng JWT và đăng xuất thu hồi token (`POST /api/auth/logout` lưu blacklist trên Redis).
- Lọc suất chiếu theo ngày, rạp và phim; sơ đồ ghế hiển thị tình trạng và giá theo thời gian thực.
- Mỗi đơn đặt vé có từ 1 đến 8 ghế, được giữ trong 10 phút; chống ôm ghế bằng giới hạn tối đa 3 lượt giữ ghế trong 15 phút cho mỗi khách hàng.
- Thanh toán qua adapter `PaymentGateway` (`SandboxPaymentGateway`) hỗ trợ giả lập từ chối thẻ (`402`) và retry idempotent qua header `Idempotency-Key`, lưu giao dịch trong `payment_transaction`.
- Tranh chấp ghế đồng thời được bảo vệ bởi distributed Redis lock (`RedisSeatLockManager`) kết hợp unique constraint trong PostgreSQL để đảm bảo một ghế không bao giờ bị bán hai lần.

**Nền tảng**
- Tài liệu OpenAPI 3.1 kèm Swagger UI.
- Mọi lỗi đều trả về theo định dạng Problem Details của [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457).
- Rate limiting phân tán theo IP trên Redis với Lua script (`429` kèm `Retry-After`).
- Migration schema có đánh phiên bản bằng Flyway (`V1`–`V12`).
- Endpoint health và metrics qua Spring Boot Actuator.
- Triển khai nhiều instance với Docker Compose (`app` + `app-2` sau Nginx, cùng PostgreSQL và Redis) và publish Docker image lên GitHub Container Registry.

## Mô hình miền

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

Bốn quy tắc toàn vẹn chính do chính database kiểm tra:

- `booked_seat` có `UNIQUE(showtime_id, seat_id)`, nên trong một suất chiếu mỗi ghế chỉ được đặt tối đa một lần.
- Một partial unique index chỉ cho phép mỗi khách hàng có một đơn `PENDING`.
- Một exclusion constraint chặn các suất chiếu chồng giờ trong cùng một phòng chiếu, không tính các suất đã bị hủy.
- `payment_transaction` có `UNIQUE(kind, idempotency_key)` để đảm bảo tính idempotent cho các giao dịch thu tiền / hoàn tiền.

[`GLOSSARY.vi.md`](GLOSSARY.vi.md) định nghĩa từng thuật ngữ (Hold, Pending, Refunded và các thuật ngữ khác).

## Vòng đời đơn đặt vé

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

Mỗi ghế đã đặt giữ nguyên giá tại thời điểm đặt, nên việc đổi giá về sau không ảnh hưởng tới nó:

| Loại ghế | Giá |
|---|---|
| Standard | giá gốc |
| VIP | giá gốc + 20,000 VND |
| Couple | 2 × giá gốc + 10,000 VND |

Khách hàng phải xác minh email trước khi đặt vé, chỉ được thử giữ ghế tối đa 3 lần trong 15 phút, và tại mỗi thời điểm chỉ có một đơn Pending còn hiệu lực. Suất chiếu đã bắt đầu thì không đặt được nữa. Thanh toán hỗ trợ header tùy chọn `Idempotency-Key` và `paymentMethodToken` (`tok_decline` / `fail` trả `402` mà vẫn giữ nguyên Hold), và thanh toán lại một đơn đã Confirmed chỉ trả về đúng đơn đó. [Hướng dẫn đặt vé](docs/booking-walkthrough.vi.md) chạy vòng đời này trên một service đang chạy.

## Kiến trúc

Service chạy dưới dạng 2 replica stateless (`app`, `app-2`) đứng sau load balancer **Nginx**, dùng chung **PostgreSQL** cho dữ liệu bền vững và **Redis** cho trạng thái phân tán (blacklist JWT, rate limit, khóa ghế), cùng **Caffeine** cache sơ đồ phòng chiếu trong bộ nhớ. Bên trong mỗi replica, mã nguồn tuân thủ kiến trúc phân lớp nghiêm ngặt dưới `vn.edu.uet.cinema`.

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

| Layer | Trách nhiệm | Được phụ thuộc vào |
|---|---|---|
| `api` | Ánh xạ HTTP sang use case, rate limit request, kiểm tra đầu vào, trả lỗi | `business`, Spring Web |
| `business` | Quy tắc nghiệp vụ, use case, interface repository và gateway | Chỉ JDK |
| `persistence` | Hiện thực các port của business bằng JPA, Redis, Caffeine và payment gateway adapter | `business`, JPA, Redis, Caffeine |
| `config` | Quy tắc bảo mật, wiring bean, cache, OpenAPI, các wrapper (`BeanPostProcessor`) | Tất cả |

Các quyết định thiết kế:

- Business layer không import code nào của Spring, JPA, Redis hay web. Layer này sở hữu các interface repository/port và persistence layer hiện thực chúng, nhờ vậy quy tắc nghiệp vụ có thể đọc và unit test độc lập ([ADR 0001](docs/adr/0001-framework-free-business-layer.vi.md)).
- `ArchitectureTest` (ArchUnit) làm build thất bại khi một layer import package mà nó không được phép dùng.
- Filter chain của Spring Security kiểm tra JWT (bao gồm kiểm tra blacklist thu hồi token trên Redis qua `TokenRevocationConfig`) trước khi request tới controller. Mọi quy tắc truy cập nằm trong `config/SecurityConfig.java`, controller không chứa code xác thực.
- Tranh chấp ghế kết hợp distributed lock trên Redis (`RedisSeatLockManager` bọc quanh `BookingService` qua `SeatContentionConfig`, lấy khóa `SET NX PX` theo thứ tự `seatId` tăng dần và nhả khóa nguyên tử bằng Lua script, có fallback về `ReentrantLock` cục bộ khi Redis lỗi) cùng `UNIQUE(showtime_id, seat_id)` của PostgreSQL làm chốt chặn cuối ([ADR 0004](docs/adr/0004-seat-contention-via-unique-constraint-and-lazy-holds.vi.md)).

Khi hai khách hàng tranh nhau cùng một ghế, Redis lock loại xung đột ngay lập tức, và unique index trong PostgreSQL vẫn đảm bảo an toàn khi fallback/race:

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
    Note over S,DB: Nếu Redis gián đoạn, fallback sang local lock<br/>và PostgreSQL UNIQUE(showtime_id, seat_id) xử lý mọi race còn lại
```

## Yêu cầu của bài tập

| Yêu cầu | Đáp ứng ở đâu |
|---|---|
| REST + JSON với POST, GET và DELETE | [Tổng quan API](#tổng-quan-api) |
| Đặc tả OpenAPI / Swagger | springdoc, Swagger UI tại `/swagger-ui.html`, bản xuất nền tại [`docs/openapi.json`](docs/openapi.json) |
| Kiến trúc phân lớp, business layer không import web hay DB | `api` → `business` ← `persistence`, được kiểm tra bằng ArchUnit test ([ADR 0001](docs/adr/0001-framework-free-business-layer.vi.md)) |
| Repository / data access layer dùng ORM | Các adapter Spring Data JPA (Hibernate) hiện thực repository interface của business layer |
| Đăng nhập, có ít nhất một GET và một POST cần xác thực | Đăng nhập bằng JWT; `GET /api/bookings`, `POST /api/bookings` và các endpoint khác |
| Xác thực qua middleware của framework | Filter chain của Spring Security, quy tắc truy cập khai báo một lần trong `SecurityConfig` |
| Docker | [`Dockerfile`](Dockerfile) multi-stage, [`docker-compose.yml`](docker-compose.yml), image publish lên GHCR |
| Load test trên Kaggle CPU notebook | [`loadtest/`](loadtest/README.vi.md) với k6 ([ADR 0003](docs/adr/0003-load-test-on-kaggle-without-docker.vi.md)), kết quả trong [`docs/loadtest-baseline.vi.md`](docs/loadtest-baseline.vi.md) |

## Công nghệ

| Mảng | Công nghệ |
|---|---|
| Ngôn ngữ và runtime | Java 21 |
| Framework | Spring Boot 4.1 (Web MVC, Validation, Cache, Actuator) |
| Bảo mật | Spring Security 7, OAuth2 Resource Server (HS256 JWT + Redis revocation blacklist), BCrypt |
| Persistence | Spring Data JPA / Hibernate 7, PostgreSQL 17, Flyway (`V1`–`V12`) |
| Cache và trạng thái phân tán | Caffeine (cache sơ đồ ghế trong RAM), Redis 7 / Spring Data Redis (rate limit, token blacklist, khóa ghế) |
| Cân bằng tải | Nginx 1.27 (round-robin giữa `app` và `app-2`) |
| Tài liệu API | springdoc-openapi, Swagger UI |
| Kiểm thử | JUnit 6, Testcontainers (PostgreSQL & Redis), ArchUnit |
| Build và phân phối | Maven Wrapper, Docker, GitHub Actions, GHCR |
| Load test | k6 |

## Bắt đầu

Bạn cần Docker có Docker Compose.

```bash
git clone https://github.com/14m6d4/se-phase-01.git
cd se-phase-01
cp .env.example .env          # đặt secret của bạn trong .env
docker compose up --build
```

Service sẵn sàng khi cả hai replica đều log `Started CinemaApplication`.

| URL | Mục đích |
|---|---|
| http://localhost:8088/swagger-ui.html | Tài liệu API tương tác (qua Nginx load balancer) |
| http://localhost:8088/v3/api-docs | Đặc tả OpenAPI trực tiếp (JSON; `/v3/api-docs.yaml` cho YAML) |
| http://localhost:8088/actuator/health | Health check |

Docker Compose khởi chạy **5 container** (`nginx`, `app`, `app-2`, `db`, `redis`), tất cả chỉ lắng nghe trên `127.0.0.1`:
- `nginx` → `127.0.0.1:8088` (cổng truy cập chính cân bằng tải giữa `app` và `app-2`)
- `app` → `127.0.0.1:8081` (truy cập trực tiếp replica 1 khi cần)
- `db` (PostgreSQL 17) → `127.0.0.1:5433`
- `redis` (Redis 7) → `127.0.0.1:6379`

Tài khoản Admin ban đầu được bootstrap từ `ADMIN_EMAIL` và `ADMIN_PASSWORD` khi chưa có admin đang hoạt động (có thể đổi mật khẩu lúc đang chạy qua `PUT /api/me/password`). Compose không chạy nếu thiếu biến bắt buộc.

[Hướng dẫn phát triển](docs/development.vi.md) trình bày cách chạy không cần Compose, toàn bộ biến môi trường, ví dụ đăng nhập bằng `curl` và cấu trúc dự án.

## Tổng quan API

Base path: `/api`. Swagger UI (`/swagger-ui.html`) và `/v3/api-docs` cung cấp schema request/response mới nhất (lưu ý: [`docs/openapi.json`](docs/openapi.json) hiện là snapshot từ Phase 1).

| Tài nguyên | Endpoint | Quyền truy cập |
|---|---|---|
| **Auth** | `POST /auth/register` | Public |
| | `POST /auth/login` | Public |
| | `POST /auth/verify-email` | Public |
| | `POST /auth/logout` | Đã đăng nhập |
| | `GET /me`, `PUT /me/password`, `POST /me/verification` | Đã đăng nhập |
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
| **Bookings** | `GET /bookings`, `GET /bookings/{id}` | Khách hàng |
| | `POST /bookings`, `DELETE /bookings/{id}` | Khách hàng |
| | `POST /bookings/{id}/payment` *(tùy chọn header `Idempotency-Key` & body `paymentMethodToken`)* | Khách hàng |

Ghi chú cho các endpoint mới:
- `GET /api/movies?page=0&size=20` (tối đa `size=100`) trả metadata phân trang qua các response header: `X-Total-Count`, `X-Total-Pages`, `X-Page`, `X-Page-Size`.
- `POST /api/auth/logout` thu hồi JWT hiện tại trong Redis cho đến khi hết hạn (đang ẩn khỏi Swagger UI bằng `@Hidden`).

Đăng nhập trả về một bearer token có hiệu lực một giờ; gửi token qua header `Authorization: Bearer <token>`. Mọi lỗi đều có dạng `application/problem+json`:

| Status | Ý nghĩa |
|---|---|
| `400` | Body hoặc tham số của request không hợp lệ |
| `401` | Thiếu token, token sai, hết hạn hoặc đã bị thu hồi; sai thông tin đăng nhập |
| `402` | Thanh toán bị cổng thanh toán từ chối (Hold vẫn được giữ ở trạng thái `Pending`) |
| `403` | Đã xác thực nhưng không có role cần thiết |
| `404` | Không tìm thấy tài nguyên (kể cả đơn đặt vé của khách hàng khác) |
| `409` | Vi phạm quy tắc nghiệp vụ, ví dụ ghế đã có người lấy, email chưa xác minh, suất chiếu chồng giờ, Hold đã hết hạn |
| `429` | Vượt giới hạn tần suất API (`Retry-After`) hoặc vượt giới hạn số lần giữ ghế |
| `503` | Redis backend phục vụ rate limiting tạm thời không khả dụng |

Tiền là số nguyên tính bằng VND. Thời gian theo ISO-8601 có offset. Service chạy theo múi giờ `Asia/Ho_Chi_Minh`, và `?date=` lấy trọn ngày đó theo giờ Việt Nam.

## Kiểm thử

```bash
./mvnw verify
```

Docker phải đang chạy, vì integration test khởi động container PostgreSQL và Redis thật qua Testcontainers. Bộ test có bốn loại:

- Unit test cho business layer, không cần Spring context.
- Integration test cho controller, repository, cache, thu hồi token, rate limiting và tranh chấp ghế chạy trên PostgreSQL và Redis.
- Architecture test (ArchUnit) cho các quy tắc giữa các layer.
- Contract test, kiểm tra đặc tả OpenAPI được sinh ra có đủ mọi operation, response lỗi và yêu cầu bảo mật.

## Hiệu năng

### Baseline Phase 1 trên Kaggle

Capacity baseline của Phase 1 dùng [k6](https://k6.io/) v2.3.0 trên hai Kaggle CPU notebook công khai, chạy độc lập với nhau (1 instance service + PostgreSQL). Trong mỗi notebook, service, PostgreSQL và k6 dùng chung máy: k6 được ghim vào một CPU, service và PostgreSQL chạy trên CPU 1-3. [`docs/loadtest-baseline.vi.md`](docs/loadtest-baseline.vi.md) ghi lại snapshot mã nguồn, kết quả từng step, telemetry và phần so sánh. Tốc độ tính bằng it/s, tức số workflow hoàn tất mỗi giây; browse và book gửi hai HTTP request cho mỗi workflow.

![Capacity baseline summary](docs/loadtest/summary.png)

| Scenario | Step cao nhất còn giữ được, it/s (Run 1 / Run 2) | Tầng quá tải đầu tiên |
|---|---:|---|
| account | 1,200 / 1,200 | Hàng đợi request trong ứng dụng (thread Tomcat, Hikari pending) |
| browse | 400 / 400 | Chưa kết luận được: k6 dùng 92-93% core duy nhất của nó |
| book | 50 / none | Chưa xác định; iowait cao là manh mối đầu tiên |
| contention | 200 / 400 | Tranh chấp ở PostgreSQL và ứng dụng quanh truy vấn trạng thái ghế |
| race | 200 / 300 | Tranh chấp ở PostgreSQL và ứng dụng quanh truy vấn trạng thái ghế |

Đây là các step cao nhất trong cấu hình còn giữ được theo quy tắc của baseline, không phải năng lực tối đa của service. Cả 21 step contention và race đều qua kiểm tra SQL: không ghế nào bị đặt hai lần, và số `201` với `409` khớp nhau. Khi có tranh chấp, truy vấn đọc các ghế đã có người lấy của một suất chiếu (`booking` join với `booked_seat`) chiếm 51-149 s thời gian database mỗi step, nên đây là mục tiêu tối ưu đầu tiên của phase 2.

### Kết quả đo thực tế Phase 2 (local multi-instance)

Đo trên nhánh `main` hiện tại (`nginx` + 2 replica `app`/`app-2` + PostgreSQL 17 + Redis 7 trên Docker Desktop Windows: Intel Core i7-1255U, 16 GB RAM, k6 v2.3.0, mỗi step 20 giây, đặt `RATE_LIMIT_ENABLED=false` để không bị chặn 60 req/phút trên IP localhost, và cập nhật `email_verified = true` cho các tài khoản seed). Áp dụng đúng tiêu chí đạt/vỡ của ADR 0007 (`p95 <= 200 ms`, tỷ lệ lỗi ngoài dự kiến `<= 1%`, checks `>= 99%`, `0` dropped iterations, throughput đạt `>= 95%` mục tiêu).

| Scenario | Step cao nhất giữ được (it/s) | Độ trễ tại step cao nhất (p50 / p95 / p99) | Quan sát ở step tiếp theo |
|---|---:|---|---|
| account | 800 | 6.0 / 35.2 / 96.2 ms | Ở 1,200 it/s: p95 chỉ 42.8 ms (đạt 1,197.1 it/s) nhưng rơi 49 iterations; bão hòa ở 1,600 it/s (p95 564.5 ms) |
| browse | 400 *(800 req/s)* | 8.8 / 38.9 / 101.0 ms | Cache sơ đồ ghế Caffeine giữ p95 chỉ 38.9 ms tại 400 it/s; bão hòa quanh 404–492 it/s ở step 600–800 it/s |
| contention | 400 | 5.5 / 32.7 / 176.1 ms | Kiểm tra SQL đạt (`0` ghế đặt trùng). Ở 800 it/s: p95 vẫn chỉ 34.2 ms (đạt 786.2 it/s, 0 dropped), chỉ vỡ do 1.15% lỗi từ chối kết nối từ lớp port-forwarder Docker Desktop Windows trên `127.0.0.1:8088` |
| book | Không đo được *(chặn ở 50)* | — | Trả HTTP `429` (`Too many seat hold attempts`): cơ chế chống ôm ghế mới ở Phase 2 giới hạn mỗi khách tối đa 3 lần giữ ghế / 15 phút, trong khi script `book.js` của Phase 1 tái sử dụng cùng một VU/khách hàng liên tục |
| race | Không đo được *(chặn ở 50)* | — | Tương tự `book`: cùng một VU/khách hàng thắng nhiều lần sẽ chạm ngưỡng `429` của `HoldRateLimiter` |

Do bài đo chạy trên máy laptop Windows dùng Docker Desktop (kèm lớp port-forwarder loopback), mức trần tuyệt đối không tương đương trực tiếp với môi trường Linux của Kaggle; tuy vậy độ trễ `contention` rất thấp (`p95` chỉ `32.7–34.2 ms` ngay cả ở 800 it/s) nhờ Redis seat lock + 2 replica, và `browse` giữ vững 400 it/s (`800 req/s`) với `p95 = 38.9 ms` nhờ Caffeine cache. Ngoài ra, `loadtest/seed.sql` cùng `book.js`/`race.js` được viết cho Phase 1 nên cần cập nhật để tương thích với `V11` (`email_verified = true` và xoay vòng nhiều tài khoản khách hàng hơn cho `HoldRateLimiter`).

Các báo cáo benchmark bổ sung ở Phase 2 nằm tại [`docs/seat-layout-cache-report.md`](docs/seat-layout-cache-report.md), [`docs/movie-pagination-report.md`](docs/movie-pagination-report.md) và [`docs/rate-limiting-report.md`](docs/rate-limiting-report.md). [`loadtest/`](loadtest/README.vi.md) có các scenario, dữ liệu seed và cách chạy lại.

## CI/CD

GitHub Actions ([`ci.yml`](.github/workflows/ci.yml)) chạy với mỗi pull request và mỗi lần push lên `main`. Thay đổi chỉ chạm vào `docs/`, file Markdown hoặc `LICENSE` thì CI bỏ qua.

1. Job `verify` chạy test của các helper load test và `./mvnw verify`.
2. Khi push lên `main`, job `image` build Docker image rồi push lên `ghcr.io/14m6d4/se-phase-01`, gắn tag `latest` và commit SHA.

## Vấn đề đã biết

Phase 1 cố ý dừng lại trước 10 vấn đề dưới đây; Phase 2 xử lý dần từng vấn đề và đo đạc tác động bằng test và benchmark.

| Vấn đề | Mức độ | Tác động | Hướng xử lý ở phase 2 | Trạng thái hiện tại |
|---|---|---|---|---|
| Giữ ghế mà không mua | Cao | Nhiều tài khoản miễn phí có thể cùng nhau giữ ghế của một suất chiếu mà không thanh toán | Giới hạn số lần giữ ghế, xác minh email trước khi đặt vé | Đã xử lý |
| Thanh toán giả lập | Cao | Chưa có cổng thanh toán: thanh toán không thể thất bại và hoàn tiền không chuyển tiền thật | Tích hợp cổng thanh toán; thu tiền và hoàn tiền phải idempotent | Xử lý một phần |
| Không thu hồi được token | Cao | Token bị lộ vẫn dùng được hết một giờ; không có logout | Access token thời hạn ngắn kèm refresh token thu hồi được | Đã xử lý (dùng blacklist) |
| Không có rate limit | Cao | Mật khẩu có thể bị brute-force và các endpoint có thể bị làm ngập | Giới hạn theo IP và theo tài khoản | Xử lý một phần |
| Chỉ có một Admin | Trung bình | Admin lấy từ biến môi trường; không có audit; đổi mật khẩu phải khởi động lại | Quản lý Admin và audit log | Đã xử lý |
| Tranh chấp ghế chỉ do database xử lý | Trung bình | Khi có tranh chấp, service giữ được 200-400 it/s, và phần lớn thời gian database dành cho việc đọc ghế nào đã có người lấy | Đọc trạng thái ghế rẻ hơn, sau đó so sánh pessimistic locking, optimistic locking và hàng đợi đặt vé ([ADR 0004](docs/adr/0004-seat-contention-via-unique-constraint-and-lazy-holds.vi.md)) | Xử lý một phần |
| Sơ đồ ghế bị đọc lại ở mỗi request | Trung bình | Truy vấn tốn nhất của browse, dù sơ đồ ghế không bao giờ đổi | Cache sơ đồ ghế theo từng phòng chiếu | Đã xử lý |
| Chỉ một instance | Trung bình | Không có failover hay horizontal scaling; CI publish image nhưng chưa có gì deploy nó | Nhiều instance đứng sau một load balancer | Đã xử lý (Docker Compose) |
| Observability còn mỏng | Thấp | Chỉ có health và metrics | Tracing, structured log, cảnh báo | Chưa xử lý |
| Không phân trang | Thấp | `GET /movies`, `/cinemas` và `/bookings` trả về mọi dòng | Tham số `page` và `size` | Xử lý một phần (1/3) |

## Cách giải quyết các vấn đề đã biết

Chi tiết cách xử lý từng vấn đề trên nhánh `main` hiện tại (và phần còn tồn đọng nếu mới xử lý một phần):

1. **Giữ ghế mà không mua — Đã xử lý**
   - **Cách giải quyết**: Bổ sung các cột xác minh email (`email_verified`, `verification_token`, `verification_expires_at`) và bảng `hold_attempt` (`V11__email_verification_and_hold_rate_limit.sql`). Khách hàng phải xác minh email qua `POST /api/me/verification` + `POST /api/auth/verify-email` trước khi `BookingService.book(...)` cho phép giữ ghế (`409` nếu chưa xác minh). `JpaHoldRateLimiter` đếm số lần giữ ghế theo khách hàng và chặn khi vượt **3 lượt giữ ghế trong 15 phút** (`429 Too Many Requests`).

2. **Chỉ có một Admin — Đã xử lý**
   - **Cách giải quyết**: Thêm cột `enabled` trên bảng `account` và bảng `audit_log` (`V10__admin_management_and_audit.sql`). Admin hiện có thể tạo, xem danh sách, bật và tắt các Admin khác (`GET/POST /api/admins`, `POST /api/admins/{id}/enable|disable`, chặn tự tắt chính mình hoặc tắt Admin hoạt động cuối cùng); mọi tài khoản có thể đổi mật khẩu trực tiếp không cần restart (`PUT /api/me/password`); `AuditService` ghi nhật ký thao tác quản trị, tra cứu qua `GET /api/audit-logs?limit=`.

3. **Sơ đồ ghế bị đọc lại ở mỗi request — Đã xử lý**
   - **Cách giải quyết**: Cấu hình Caffeine cache `auditoriumById` (tối đa 500 phòng, TTL ghi 10 phút, bọc trong `TransactionAwareCacheManagerProxy`) tại `CacheConfig.java` và gắn `@Cacheable` / `@CacheEvict` trên `JpaAuditoriumRepository.findById` / `save` / `deleteById`. Kết quả benchmark nằm tại [`docs/seat-layout-cache-report.md`](docs/seat-layout-cache-report.md).
   - **Lưu ý**: Cache nằm trong bộ nhớ của từng instance; việc evict ở một replica không chủ động xóa cache ở replica kia cho tới khi hết TTL (rủi ro thấp do sơ đồ ghế không có API sửa đổi sau khi tạo).

4. **Chỉ một instance — Đã xử lý (Docker Compose / load test)**
   - **Cách giải quyết**: Mở rộng `docker-compose.yml` để chạy 2 replica stateless (`app`, `app-2`) đứng sau **Nginx 1.27** (`nginx/nginx.conf`, cổng `127.0.0.1:8088`) cân bằng tải round-robin, dùng chung PostgreSQL và Redis.
   - **Phần còn lại**: Chưa cấu hình CD tự động deploy lên môi trường production từ xa.

5. **Thanh toán giả lập — Xử lý một phần**
   - **Cách giải quyết**: Bổ sung `PaymentGateway`, `PaymentProcessor`, `PaymentTransaction` và bảng `payment_transaction` (`V12__payment_transactions_and_idempotency.sql` với `UNIQUE(kind, idempotency_key)`). `POST /api/bookings/{id}/payment` hỗ trợ header `Idempotency-Key` và `paymentMethodToken`; `SandboxPaymentGateway` cho phép mô phỏng từ chối thẻ (`tok_decline`/`fail` → `402 Payment Required`) mà vẫn giữ nguyên Hold để thử lại.
   - **Phần còn lại**: Vẫn dùng `SandboxPaymentGateway` giả lập trong bộ nhớ thay vì cổng thanh toán thật; hàm `PaymentProcessor.refund(...)` đã có ở business layer nhưng chưa được nối vào luồng hủy suất chiếu (`JpaShowtimeRepository.cancel` hiện mới cập nhật trạng thái bằng SQL).

6. **Không thu hồi được token — Đã xử lý (dùng Redis blacklist)**
   - **Cách giải quyết**: Bổ sung `POST /api/auth/logout` (`TokenRevocationController`), `UniqueJtiJwtEncoder` & `RevocableJwtDecoder` (`TokenRevocationConfig`) và `RedisTokenBlacklist` lưu mã băm SHA-256 của token bị thu hồi trong Redis theo đúng TTL còn lại của token (có fallback bộ nhớ cục bộ khi Redis gián đoạn).
   - **Khác biệt so với hướng ban đầu**: Vẫn giữ access token 1 giờ kết hợp Redis blacklist phía server thay vì chuyển sang cặp access token thời hạn ngắn + refresh token.

7. **Không có rate limit — Xử lý một phần**
   - **Cách giải quyết**: Triển khai `ApiRateLimitFilter` + `RedisRateLimitStore` dùng Lua script nguyên tử (`INCR` + `EXPIRE`) trên Redis cho toàn bộ `/api/**`, trả về `429` kèm header `Retry-After` (và `503` khi Redis lỗi), cùng `ClientIpResolver` chỉ tin header chuyển tiếp từ IP proxy tin cậy (`nginx`). Báo cáo đánh giá tại [`docs/rate-limiting-report.md`](docs/rate-limiting-report.md).
   - **Phần còn lại**: Rate limit tổng quát mới giới hạn theo IP (bật mặc định trong Docker Compose, mặc định `false` ở `application.yml`). Giới hạn theo tài khoản hiện mới có riêng cho thao tác giữ ghế (`HoldRateLimiter`), chưa áp dụng chung cho các endpoint khác như đăng nhập.

8. **Tranh chấp ghế chỉ do database xử lý — Xử lý một phần**
   - **Cách giải quyết**: Bổ sung `RedisSeatLockManager` bọc quanh `BookingService.book(...)` qua `SeatContentionConfig` (`BeanPostProcessor`). Khóa được lấy theo thứ tự `seatId` tăng dần (`SET NX PX`, TTL 10 giây) để tránh deadlock, nhả khóa nguyên tử bằng Lua script và fallback sang `ReentrantLock` cục bộ khi Redis gặp sự cố; `UNIQUE(showtime_id, seat_id)` của PostgreSQL vẫn là chốt chặn cuối.
   - **Phần còn lại**: Truy vấn đọc danh sách ghế đã có người lấy (`BookingEntityRepository.findOccupiedSeats`) — điểm nghẽn chính trong baseline Phase 1 — vẫn chưa được tối ưu hoặc cache.

9. **Không phân trang — Xử lý một phần (1/3 endpoint)**
   - **Cách giải quyết**: Bổ sung phân trang `page` (bắt đầu từ 0) và `size` (1–100, mặc định 20) cho `GET /api/movies` kèm metadata headers (`X-Total-Count`, `X-Total-Pages`, `X-Page`, `X-Page-Size`). Báo cáo đánh giá tại [`docs/movie-pagination-report.md`](docs/movie-pagination-report.md).
   - **Phần còn lại**: `GET /api/cinemas` và `GET /api/bookings` vẫn trả về toàn bộ danh sách chưa phân trang.

10. **Observability còn mỏng — Chưa xử lý**
    - Trên nhánh `main` hiện vẫn chỉ có Actuator `health` và `metrics`; structured logs, distributed tracing và cảnh báo chưa được tích hợp vào `main`.

## Tài liệu

| Tài liệu | Nội dung |
|---|---|
| [`GLOSSARY.vi.md`](GLOSSARY.vi.md) | Thuật ngữ nghiệp vụ: rạp, suất chiếu, đơn đặt vé, Hold, Refunded và các thuật ngữ khác |
| [`docs/openapi.json`](docs/openapi.json) | Snapshot OpenAPI 3.1 của Phase 1 (xem `/v3/api-docs` trên service đang chạy để lấy schema mới nhất) |
| [`docs/booking-walkthrough.vi.md`](docs/booking-walkthrough.vi.md) | Demo đặt vé từng bước trong Swagger UI hoặc bằng `curl` |
| [`docs/development.vi.md`](docs/development.vi.md) | Chạy không cần Compose, cấu hình, cấu trúc dự án |
| [`docs/adr/`](docs/adr/) | Các quyết định kiến trúc và lý do (mỗi ADR có bản `.vi.md`) |
| [`docs/loadtest-baseline.vi.md`](docs/loadtest-baseline.vi.md) | Kết quả load test trên Kaggle đã được chấp nhận |
| [`docs/seat-layout-cache-report.md`](docs/seat-layout-cache-report.md) | Báo cáo benchmark cache sơ đồ ghế bằng Caffeine |
| [`docs/movie-pagination-report.md`](docs/movie-pagination-report.md) | Báo cáo benchmark phân trang phim (tiếng Anh: [`docs/movie-pagination-report-en.md`](docs/movie-pagination-report-en.md)) |
| [`docs/rate-limiting-report.md`](docs/rate-limiting-report.md) | Báo cáo đánh giá rate limiting phân tán bằng Redis (tiếng Anh: [`docs/rate-limiting-report-en.md`](docs/rate-limiting-report-en.md)) |
| [`loadtest/README.vi.md`](loadtest/README.vi.md) | Các scenario load test, dữ liệu seed, cách chạy trên máy hoặc trên Kaggle |

## Giấy phép

Phát hành theo [giấy phép MIT](LICENSE).
