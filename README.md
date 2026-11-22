# TOTP Authenticator Service

[![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)](https://openjdk.org/projects/jdk/17/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.5-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

A production-oriented Java **Spring Boot** service for enrolling TOTP accounts and verifying
time-based one-time passwords. It implements **RFC 4226 (HOTP)** and **RFC 6238 (TOTP)**
directly, stores shared secrets encrypted with AES-256-GCM, issues `otpauth://` enrollment
URIs with QR codes, rejects replayed OTPs, and rate-limits verification attempts.

It includes a responsive browser UI, a documented REST API, database-backed replay protection,
optional API-key authentication, and automated tests against the published RFC vectors.

### Engineering Highlights

- **Standards-first TOTP:** HOTP/TOTP implementation validated with RFC 4226 and RFC 6238 test vectors.
- **Security by design:** AES-256-GCM secret storage, constant-time OTP comparison, bounded clock drift,
  atomic replay rejection, rate limiting, validation, and structured error handling.
- **Clean architecture:** controllers, services, domain models, repositories, DTOs, configuration,
  and security concerns are separated into independently testable layers.
- **Operational readiness:** health endpoint, graceful shutdown, and configurable persistence.
- **53 automated tests** covering cryptography, API flows, security behaviour, and the web UI.

### Quick Start

```bash
git clone https://github.com/kapil3771/totp-authenticator.git
cd totp-authenticator
export TOTP_ENCRYPTION_KEY="$(openssl rand -base64 32)"
./mvnw spring-boot:run
```

Open **http://localhost:8080/**. Full setup, API, and architecture details follow below.

---

## Table of Contents

- [Objectives](#objectives)
- [Technology Stack](#technology-stack)
- [Architecture](#architecture)
- [Package Structure](#package-structure)
- [Web UI](#web-ui)
- [Engineering Highlights](#engineering-highlights)
- [Quick Start](#quick-start)
- [How TOTP Works](#how-totp-works)
  - [Shared Secret and Base32](#shared-secret-and-base32)
  - [Unix Time and Time Steps](#unix-time-and-time-steps)
  - [HOTP: HMAC and Dynamic Truncation](#hotp-hmac-and-dynamic-truncation)
  - [From HOTP to TOTP](#from-hotp-to-totp)
  - [Producing a Six-Digit OTP](#producing-a-six-digit-otp)
  - [Verification and Time Windows](#verification-and-time-windows)
  - [Clock Drift and Synchronization](#clock-drift-and-synchronization)
  - [QR Code Enrollment](#qr-code-enrollment)
- [Authentication Flow](#authentication-flow)
- [Security Design](#security-design)
- [REST API](#rest-api)
- [Database Design](#database-design)
- [Design Patterns and SOLID Principles](#design-patterns-and-solid-principles)
- [Setup and Installation](#setup-and-installation)
- [Configuration](#configuration)
- [Running the Application](#running-the-application)
- [Running Tests](#running-tests)
- [Code Examples from the Repository](#code-examples-from-the-repository)
- [Future Improvements](#future-improvements)
- [License](#license)
- [References](#references)

---

## Objectives

- Implement TOTP correctly, matching the published RFC test vectors.
- Keep business logic out of controllers and make each class independently testable.
- Never persist, return after enrollment, or log plaintext shared secrets.
- Allow authenticator apps to enroll through a standards-compatible QR code.
- Verify OTPs safely: constant-time comparison, bounded clock drift, replay rejection, rate limiting.
- Provide a clear API, structured errors, validation, and operational health checks.
- Remain small enough to understand, with no unnecessary frameworks or abstractions.

## Technology Stack

| Concern | Choice |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 3.2.5 (Web, Validation, Data JPA, Actuator) |
| Persistence | H2 file database by default; any JDBC database can be configured |
| QR generation | ZXing (`core`, `javase`) |
| Cryptography | JDK `Mac`, `Cipher` (`AES/GCM/NoPadding`), `SecureRandom`, `MessageDigest` |
| Testing | JUnit 5, AssertJ, MockMvc, Spring Boot Test, H2 in-memory |
| Build | Maven (wrapper included: `./mvnw`) |

## Architecture

The application uses a conventional layered architecture with a pure cryptographic core. It is
close to a clean design without unnecessary ports and adapters: HTTP, persistence, and crypto
are isolated behind focused classes, and the TOTP algorithm has no Spring or database dependencies.

```text
HTTP request
   │
   ▼
Controller  ── validation, status codes, locations
   │
   ▼
Service / application layer ── enrollment, verification, replay policy, rate limits
   ├───────────────► TotpGenerator (pure RFC 4226/6238 implementation)
   ├───────────────► SecretCipher (AES-256-GCM)
   ├───────────────► OtpAuthUriFactory + QrCodeService
   └───────────────► Repositories (Spring Data JPA)
                          │
                          ▼
                    H2 / relational DB
```

Request processing:

1. `ApiKeyFilter` optionally rejects calls without a configured shared API key.
2. Bean Validation checks request shape.
3. Controllers delegate to `AccountService`; they contain no TOTP logic.
4. `AccountService` decrypts the secret only in memory for the shortest possible time.
5. `TotpGenerator` computes/compares codes.
6. `ReplayProtectionService` atomically records the accepted time step.
7. `GlobalExceptionHandler` maps exceptions to a consistent `ApiError` JSON body.

## Package Structure

```text
src/main/java/com/totpauth
├── TotpAuthenticatorApplication.java
├── config/        Typed configuration records and Clock/SecureRandom beans
├── controller/    REST controllers
├── domain/        JPA entities and enums (TOTP algorithm, account status)
├── dto/           Request/response records and the common error body
├── exception/     Domain exceptions and the global exception handler
├── repository/    Spring Data JPA repositories
├── security/      AES-GCM secret encryption and optional API-key filter
├── service/       Application services, TOTP generator, QR/URI factories, rate limiting
└── util/          Base32 codec and constant-time string comparison
```

## Web UI

The service ships with a responsive, dependency-free web interface at the application root:
`http://localhost:8080/`. It supports:

- Enrolling accounts with name, issuer, algorithm, digits, and period.
- Displaying the enrollment QR code, Base32 secret, and `otpauth://` URI once.
- Listing accounts with live codes and a synchronized countdown.
- Verifying codes per account, including replay and clock-drift feedback.
- Deleting accounts.
- Optional `X-API-Key` configuration for deployments that enable API-key protection.

The UI is served from `src/main/resources/static` and uses the same REST API documented below.

## How TOTP Works

The authoritative specifications are **RFC 4226** (HOTP) and **RFC 6238** (TOTP). TOTP is a
thin time-based layer on top of HOTP.

### Shared Secret and Base32

Enrollment creates a random secret `K`. This implementation uses **20 random bytes (160 bits)**,
the size recommended by RFC 4226 §4, produced by `SecureRandom`:

```java
byte[] secret = new byte[20];
secureRandom.nextBytes(secret);
```

Authenticator apps exchange secrets as **Base32** text (RFC 4648 alphabet `A–Z2–7`, case
insensitive, spaces/dashes/padding ignored). 160 bits become 32 Base32 characters. Base32 is an
encoding, **not encryption**: anyone who sees the secret can generate valid codes.

### Unix Time and Time Steps

Unix time is the number of seconds since `1970-01-01T00:00:00Z`. TOTP divides it into fixed
periods, normally 30 seconds:

```text
T = floor(unixSeconds / 30)
```

`T` is the moving counter (a time step). At second 59, T = 1; at second 60, T = 2. Codes change
exactly when `unixSeconds % 30 == 0`.

### HOTP: HMAC and Dynamic Truncation

HOTP turns a secret and an 8-byte counter into a numeric code:

```text
HMAC = HMAC-SHA1(K, counter)
offset = HMAC[19] & 0x0F
binary = ((HMAC[offset]   & 0x7F) << 24)
       | ((HMAC[offset+1] & 0xFF) << 16)
       | ((HMAC[offset+2] & 0xFF) << 8)
       |  (HMAC[offset+3] & 0xFF)
OTP = binary % 10^digits
```

The low nibble of the final HMAC byte selects one of 16 four-byte windows. Masking the top bit
prevents signed-integer issues and keeps the result positive. This is RFC 4226 dynamic
truncation, implemented in `TotpGenerator.hotp(...)`.

RFC 6238 permits HMAC-SHA1, HMAC-SHA256, and HMAC-SHA512. SHA1 remains the default because it is
the interoperable TOTP baseline; the API can request SHA256 or SHA512 when the authenticator app
supports them. The enum `TotpAlgorithm` maps each algorithm to its JCE MAC name.

### From HOTP to TOTP

TOTP uses HOTP with the time step as its counter:

```text
TOTP(K, time) = HOTP(K, floor(time / period))
```

This is why client and server do not need to communicate for every code: both independently know
the shared secret and the current time. `TotpGenerator` exposes:

- `hotp(secret, counter, algorithm, digits)` for RFC 4226 counters.
- `generate(secret, instant, algorithm, digits, period)` for RFC 6238 time-based codes.
- `verify(...)` for the bounded-window comparison.
- `timeStep(...)` and `secondsRemaining(...)` for status information.

### Producing a Six-Digit OTP

After dynamic truncation, `binary % 1_000_000` yields 0–999,999. The value is zero-padded to six
characters, so `42` becomes `000042`. Digits 6–8 are supported and stored per account. A code is
valid only for the time step that produced it; the same secret produces a new code in the next step.

### Verification and Time Windows

Real devices can drift and users type slowly, so a server checks nearby steps. The default here is
`windowSteps = 1`:

```text
check T-1, T, T+1
```

The response includes `drift`: `-1` for the previous step, `0` for current, `1` for next. Larger
windows increase tolerance but also the chance that an intercepted code can be reused before it
leaves the window. The window is configurable, but ±1 (90 seconds of total coverage with a
30-second period) is a common, defensible default.

All comparisons use `MessageDigest.isEqual(...)` in `ConstantTime`, not `String.equals`, to avoid
timing side channels.

### Clock Drift and Synchronization

Authenticator apps and servers use their own clocks. TOTP synchronization is implicit: the app
and server remain aligned because both derive the counter from current Unix time. There is no
per-code handshake. If a phone's clock is significantly wrong, codes fail; the bounded window
absorbs small drift only. Production hosts should run NTP/chrony. The application injects a
`Clock` bean, which makes time deterministic in tests.

### QR Code Enrollment

Enrollment returns a **Key URI Format** value:

```text
otpauth://totp/Issuer:AccountName?secret=BASE32SECRET&issuer=Issuer&algorithm=SHA1&digits=6&period=30
```

`OtpAuthUriFactory` URL-encodes labels and values. `QrCodeService` renders the URI as a PNG using
ZXing and returns a `data:image/png;base64,...` URI. Scanning it makes the authenticator app store
the issuer, account name, secret, algorithm, digit count, and period. Manual key entry uses the
same Base32 secret.

## Authentication Flow

```mermaid
sequenceDiagram
    participant User
    participant Client
    participant API
    participant DB
    participant App as Authenticator App

    User->>Client: Request enrollment
    Client->>API: POST /api/v1/accounts
    API->>API: Generate 160-bit SecureRandom secret
    API->>API: AES-256-GCM encrypt secret
    API->>DB: Store account + ciphertext (status PENDING)
    API-->>Client: secretBase32 + otpauthUri + QR PNG (once)
    Client-->>App: Show QR code
    App->>App: Store secret, compute TOTP every 30 s
    User->>Client: Enter current 6-digit code
    Client->>API: POST /api/v1/accounts/{id}/verify
    API->>API: Validate, rate-limit, decrypt secret
    API->>API: Check T-1, T, T+1 in constant time
    API->>DB: Insert used (account, timeStep) with unique constraint
    DB-->>API: Success or duplicate => replay
    API->>DB: Mark account ACTIVE, lastVerifiedAt
    API-->>Client: valid=true, drift, status ACTIVE
```

Later login-style verification uses the same `verify` endpoint: a fresh time step is accepted,
while a previously accepted step is rejected with HTTP `409 OTP_REPLAY`.

## Security Design

- **Strong secret generation:** `SecureRandom`, 160 bits, Base32 encoded for enrollment.
- **Encryption at rest:** AES-256-GCM with a random 12-byte IV per encryption. Ciphertext layout
  is `IV || ciphertext || 128-bit tag`. GCM detects tampering and wrong keys.
- **Key management:** the AES key comes from `TOTP_ENCRYPTION_KEY` (Base64, exactly 32 bytes).
  The checked-in default is for local development only. Production deployments must supply a
  secret-manager-backed value and rotate it with a planned data migration.
- **Secrets are write-only from the API's perspective:** plaintext appears only in the create
  response. List/get/code responses never contain it, and no secret is logged.
- **Replay protection:** a successful OTP consumes its `(accountId, timeStep)` pair. A unique
  database constraint makes this atomic under concurrency; a duplicate becomes `409 OTP_REPLAY`.
  Old records are deleted hourly by `ReplayCleanupJob`.
- **Rate limiting:** verification is limited per account + client address in a fixed window
  (default 10 attempts / 60 seconds) and returns `429` with `Retry-After`.
- **Constant-time comparison:** prevents byte-by-byte timing differences during OTP checks.
- **Input validation:** Jakarta Bean Validation rejects blank names, malformed codes, unsupported
  digit counts, and unreasonable periods. Path UUIDs are validated by Spring.
- **Bounded drift:** default ±1 step, configurable but not unbounded.
- **Optional API key:** set `TOTP_API_KEY` to require `X-API-Key` on `/api/**`; health checks stay
  public. For production, also place the API behind TLS, user authentication, and a gateway/WAF.
- **Operational hygiene:** Hibernate SQL is not logged with parameters, exceptions return a generic
  message, and `open-in-view` is disabled.

Limitations to address for multi-tenant production use: this service models authenticator
accounts, not end users. The API key is a shared deployment secret, not per-user authorization,
and the rate limiter is in-process. A clustered deployment should use a shared limiter (for
example Redis) and real user authentication/authorization.

## REST API

Base path: `/api/v1/accounts`. All request/response bodies are JSON.

### Create / enroll an account

`POST /api/v1/accounts` → `201 Created`, `Location` header.

```json
{
  "name": "alice",
  "issuer": "GitHub",
  "algorithm": "SHA1",
  "digits": 6,
  "periodSeconds": 30
}
```

`issuer`, `algorithm`, `digits`, and `periodSeconds` are optional. Defaults are the configured
issuer, `SHA1`, `6`, and `30`.

```json
{
  "id": "aba79ee6-b6cc-42ab-9f10-7643b86a22f0",
  "name": "alice",
  "issuer": "GitHub",
  "secretBase32": "UJ55CN7VYHBETMZQOX6G6K6ICDXBPU2F",
  "otpauthUri": "otpauth://totp/GitHub:alice?secret=UJ55CN7VYHBETMZQOX6G6K6ICDXBPU2F&issuer=GitHub&algorithm=SHA1&digits=6&period=30",
  "qrCodeDataUri": "data:image/png;base64,iVBORw0KGgo...",
  "algorithm": "SHA1",
  "digits": 6,
  "periodSeconds": 30,
  "status": "PENDING",
  "createdAt": "2026-01-01T00:00:00Z"
}
```

This is the **only** response that contains `secretBase32`. Store it securely or display it once.

### List accounts

`GET /api/v1/accounts` → `200 OK`

```json
[
  {
    "id": "aba79ee6-b6cc-42ab-9f10-7643b86a22f0",
    "name": "alice",
    "issuer": "GitHub",
    "algorithm": "SHA1",
    "digits": 6,
    "periodSeconds": 30,
    "status": "ACTIVE",
    "createdAt": "2026-01-01T00:00:00Z",
    "lastVerifiedAt": "2026-01-01T00:00:12Z"
  }
]
```

### Get one account

`GET /api/v1/accounts/{id}` → `200 OK` or `404 ACCOUNT_NOT_FOUND`.

### Get the current live code

`GET /api/v1/accounts/{id}/code` → `200 OK`

```json
{
  "accountId": "aba79ee6-b6cc-42ab-9f10-7643b86a22f0",
  "code": "287082",
  "digits": 6,
  "periodSeconds": 30,
  "secondsRemaining": 18,
  "periodEndsAt": "2026-01-01T00:00:30Z"
}
```

This endpoint supports an authenticator-style UI. Exposing live OTPs is sensitive; protect the API
with TLS and the optional API key or an authenticated gateway.

### Verify an OTP

`POST /api/v1/accounts/{id}/verify` → `200 OK`

```json
{ "code": "287082" }
```

Success:

```json
{
  "valid": true,
  "drift": 0,
  "matchedTimeStep": 58907520,
  "status": "ACTIVE",
  "message": "OTP verified successfully"
}
```

Invalid or expired code (account stays in its current status):

```json
{
  "valid": false,
  "status": "PENDING",
  "message": "Invalid or expired OTP"
}
```

Replay — `409 Conflict`:

```json
{
  "timestamp": "2026-01-01T00:00:13Z",
  "status": 409,
  "error": "Conflict",
  "code": "OTP_REPLAY",
  "message": "This OTP has already been used. Replay attempts are rejected.",
  "path": "/api/v1/accounts/aba79ee6-b6cc-42ab-9f10-7643b86a22f0/verify"
}
```

Rate limited: `429 Too Many Requests` with `Retry-After`, code `RATE_LIMITED`.

### Delete an account

`DELETE /api/v1/accounts/{id}` → `204 No Content` or `404 ACCOUNT_NOT_FOUND`.

### Error shape

Validation failures use `400 VALIDATION_FAILED` and a `fieldErrors` map:

```json
{
  "timestamp": "2026-01-01T00:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "code": "VALIDATION_FAILED",
  "message": "Request validation failed",
  "path": "/api/v1/accounts",
  "fieldErrors": { "name": "name is required" }
}
```

### Health

`GET /actuator/health` → `200 {"status":"UP"}`.

## Database Design

Default: H2 file database at `./data/totpdb`, configured through `spring.datasource.*`. Hibernate
`ddl-auto=update` keeps local setup friction low; production should use Flyway/Liquibase migrations.

**`totp_accounts`**

| Column | Type | Notes |
|---|---|---|
| `id` | UUID | Primary key |
| `name` | VARCHAR(100) | Account label |
| `issuer` | VARCHAR(100) | Service/issuer label |
| `encrypted_secret` | VARCHAR(1024) | `Base64(IV || ciphertext || GCM tag)` |
| `algorithm` | VARCHAR(10) | `SHA1`, `SHA256`, `SHA512` |
| `digits` | INT | 6–8 |
| `period_seconds` | INT | 15–120, normally 30 |
| `status` | VARCHAR(16) | `PENDING` until first successful verification |
| `created_at` | TIMESTAMP | UTC |
| `last_verified_at` | TIMESTAMP | Last accepted OTP |
| `version` | BIGINT | JPA optimistic locking |

**`used_time_steps`**

| Column | Type | Notes |
|---|---|---|
| `id` | BIGINT | Primary key |
| `account_id` | UUID | Account reference |
| `time_step` | BIGINT | Accepted TOTP counter |
| `used_at` | TIMESTAMP | Cleanup timestamp |

Unique constraint: `(account_id, time_step)`. This is the replay guard.

## Design Patterns and SOLID Principles

Patterns are used only where they solve a real problem:

- **Repository:** Spring Data JPA isolates persistence from business logic.
- **Service/Facade:** `AccountService` exposes enrollment/verification use cases and coordinates
  crypto, persistence, rate limiting, and replay protection.
- **DTO separation:** request/response records prevent entities from leaking into the API and
  prevent secrets from being serialized accidentally.
- **Strategy via enum:** `TotpAlgorithm` encapsulates the JCE MAC name and creation for SHA1/256/512,
  so callers do not branch on algorithm strings.
- **Factory:** `OtpAuthUriFactory` builds standards-compliant enrollment URIs; `QrCodeService`
  converts them to PNG data URIs.
- **Proxy (framework-level):** Spring AOP proxies apply `@Transactional` boundaries and scheduling
  without polluting domain code.
- **Dependency Injection and composition:** services receive collaborators through constructors;
  there is no service locator or static mutable state in the business path.

SOLID in practice:

- **Single Responsibility:** controllers handle HTTP; `TotpGenerator` only computes codes;
  `SecretCipher` only encrypts/decrypts; `ReplayProtectionService` only enforces one-time use.
- **Open/Closed:** new HMAC algorithms are added inside `TotpAlgorithm` without changing the
  generator's public API.
- **Liskov:** repository implementations are interchangeable Spring Data proxies.
- **Interface Segregation:** small repository interfaces expose only the queries needed.
- **Dependency Inversion:** high-level services depend on repository abstractions and the `Clock`
  abstraction, not concrete JDBC details. The project does not manufacture interfaces for
  single-implementation classes where they add no value.

## Setup and Installation

Prerequisites: **JDK 17+**. Maven is optional because `mvnw` is included.

```bash
git clone <repository-url>
cd totp-authenticator
./mvnw clean verify
```

The first `./mvnw` run downloads Maven and dependencies.

## Configuration

| Environment variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP port |
| `TOTP_DATASOURCE_URL` | `jdbc:h2:file:./data/totpdb;AUTO_SERVER=TRUE` | JDBC URL |
| `TOTP_DATASOURCE_USERNAME` | `sa` | DB username |
| `TOTP_DATASOURCE_PASSWORD` | empty | DB password |
| `TOTP_DATASOURCE_DRIVER` | `org.h2.Driver` | JDBC driver |
| `TOTP_ENCRYPTION_KEY` | **required** | Base64 32-byte AES-256 key |
| `TOTP_API_KEY` | empty (disabled) | When set, require `X-API-Key` on `/api/**` |
| `TOTP_RATE_LIMIT_MAX_ATTEMPTS` | `10` | Verification attempts per window |
| `TOTP_RATE_LIMIT_WINDOW_SECONDS` | `60` | Rate-limit window |
| `TOTP_VERIFICATION_WINDOW_STEPS` | `1` | Accepted steps before/after current |
| `TOTP_ISSUER` | `TotpAuthenticator` | Default issuer |

Generate a production encryption key:

```bash
openssl rand -base64 32
```

Never commit that value. Losing it means stored secrets cannot be decrypted; rotate with a
migration that decrypts with the old key and re-encrypts with the new one.

## Running the Application

```bash
export TOTP_ENCRYPTION_KEY="$(openssl rand -base64 32)"
./mvnw spring-boot:run
```

Then:

```bash
curl -s -X POST http://localhost:8080/api/v1/accounts \
  -H 'Content-Type: application/json' \
  -d '{"name":"alice","issuer":"GitHub"}'
```

Open the returned `qrCodeDataUri` in a browser, scan it with an authenticator app, and verify the
displayed code:

```bash
curl -s -X POST http://localhost:8080/api/v1/accounts/<id>/verify \
  -H 'Content-Type: application/json' \
  -d '{"code":"123456"}'
```

Build a runnable jar:

```bash
./mvnw clean package
java -jar target/totp-authenticator-1.0.0.jar
```

## Running Tests

```bash
./mvnw test
```

The current suite contains **53 tests**, including:

- RFC 4226 HOTP vectors for counters 0–9.
- RFC 6238 TOTP vectors for HMAC-SHA1, HMAC-SHA256, and HMAC-SHA512.
- Six-digit truncation and leading-zero handling.
- Current/previous/next-step acceptance and out-of-window rejection.
- Base32 round trips, normalization, and malformed input.
- AES-GCM round trip, random IVs, wrong-key failure, and key-length validation.
- End-to-end enrollment, QR/otpauth response, encrypted-at-rest storage, live code generation.
- Activation, replay rejection, clock drift, expired codes, invalid codes.
- Request validation, not-found/invalid-UUID errors, deletion, rate limiting.
- Optional API-key filter and public actuator health.

## Code Examples from the Repository

TOTP counter and generation (`TotpGenerator`):

```java
public long timeStep(Instant instant, int periodSeconds) {
    return Math.floorDiv(instant.getEpochSecond(), periodSeconds);
}

public String generate(byte[] secret, Instant instant, TotpAlgorithm algorithm,
                       int digits, int periodSeconds) {
    return hotp(secret, timeStep(instant, periodSeconds), algorithm, digits);
}
```

Replay protection is enforced by the database, not by a check-then-insert race:

```java
@Transactional(propagation = Propagation.REQUIRES_NEW)
public void recordOrThrow(UUID accountId, long timeStep) {
    try {
        repository.saveAndFlush(new UsedTimeStep(accountId, timeStep, clock.instant()));
    } catch (DataIntegrityViolationException e) {
        throw new ReplayAttackException();
    }
}
```

## Future Improvements

- Replace `ddl-auto=update` with Flyway migrations.
- Add per-user authentication and per-user ownership of TOTP accounts.
- Move rate limiting to Redis for multi-instance deployments.
- Add account naming uniqueness per owner and audit events for sensitive operations.
- Support encrypted key rotation tooling.
- Add OpenAPI/Swagger documentation and contract tests.
- Add backup/recovery codes and hardware security key fallback where appropriate.
- Add metrics for verification outcomes (without secret or OTP labels).

## License

This project is licensed under the MIT License. See [LICENSE](LICENSE) for details.

## References

- RFC 4226 — HOTP: An HMAC-Based One-Time Password Algorithm  
  <https://www.rfc-editor.org/rfc/rfc4226>
- RFC 6238 — TOTP: Time-Based One-Time Password Algorithm  
  <https://www.rfc-editor.org/rfc/rfc6238>
- RFC 4648 — Base16, Base32, and Base64 Data Encodings  
  <https://www.rfc-editor.org/rfc/rfc4648>
- Google Authenticator Key URI Format  
  <https://github.com/google/google-authenticator/wiki/Key-Uri-Format>
- NIST SP 800-38D — Galois/Counter Mode (GCM)  
  <https://csrc.nist.gov/pubs/sp/800/38/d/final>
- OWASP Password Storage Cheat Sheet (general key-storage and cryptographic guidance)  
  <https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html>
