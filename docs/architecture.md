# Architecture

This is the target design. It is built step by step, starting with the
website and the API.

```mermaid
flowchart TD
    Web[Website - Next.js] --> CF
    Apps[Student apps - later] --> CF
    Staff[Staff app - later] --> CF
    Admin[Admin panel - later] --> CF
    CF[Cloudflare edge] --> API[Spring Boot API and Spring Security]
    API --> PG[(PostgreSQL)]
    API --> Redis[(Redis)]
    API --> Photos[Private photo storage]
    API <--> Razorpay[Razorpay]
    API --> Messages[WhatsApp and email]
```

## Principles

- **One API for every client.** The website, apps and admin panel all use the
  same backend, so security rules exist in one place.
- **The server decides.** Prices, totals, permissions and booking status are
  always worked out by the API. A total shown in a browser is an estimate.
- **One source for business values.** Prices, rules, contact info and feature
  flags live in `packages/config`. Secrets never do. The website and the API
  each get a copy when they are built.
- **Payments are confirmed by webhook.** A booking is confirmed only after a
  Razorpay webhook with a valid signature.
- **Closed by default.** An address of the API is open only if the security
  rules name it.
- **One error format.** Every error is RFC 9457 JSON with a request ID that is
  also in the log.
- **UTC on the server, Indian time for the business.** The log and stored times
  use UTC. Dates in a rule, such as "2 days ahead", use Asia/Kolkata.
- **Ready for more locations.** Campuses and cities are data, not code.

## Hosting until launch

| Part | Service |
| --- | --- |
| Website, API and Redis | Oracle Cloud Always Free VM |
| PostgreSQL | Neon |
| DNS, HTTPS and protection | Cloudflare |

This will be confirmed when staging is set up. On a developer's computer,
PostgreSQL and Redis run in Docker, with the same PostgreSQL major version as Neon:
see [local services](local-services.md). The API uses PostgreSQL since part 2.0 and Redis since
part 2.2.

## Data

Built in part 2.0. PostgreSQL holds everything that must last. Redis holds what is
short-lived: OTP codes and rate limits (part 2.2). An OTP code is never written to
PostgreSQL, and Redis has only its hash.

```mermaid
erDiagram
    users ||--o{ sessions : "has, deleted with the user"
    users |o--o{ audit_events : "concerns, kept when the user is deleted"
    sessions |o--o| sessions : "replaced_by"
```

| Table | One row per | Notes |
| --- | --- | --- |
| `users` | person who can log in | Phone in E.164, unique. Email optional, unique without regard to case. Password hash optional, for accounts that log in with an OTP only. `role` is `STUDENT`, `STAFF` or `ADMIN`; `status` is `ACTIVE`, `LOCKED` or `DISABLED`. Since part 2.3 (`V2`): `terms_accepted_at` (the agreement to the terms at sign-up) and `whatsapp_updates` (booking updates on WhatsApp, off by default) |
| `sessions` | refresh token | Only the SHA-256 hash of the token. Rotation keeps the `family_id` and sets `replaced_by`, so a reused token can end the whole family |
| `audit_events` | thing that happened to an account | Never changed after it is written. `detail` is a small JSON object and never holds passwords, OTP codes or tokens |

- **Flyway owns the tables.** The migrations are in
  [`backend/src/main/resources/db/migration`](../backend/src/main/resources/db/migration) and
  run when the API starts. Hibernate only checks that the Java classes match
  (`ddl-auto: validate`). A migration that is on `develop` is never changed; a change is a new
  file.
- **The database checks the rules that matter for security,** such as the phone format, a
  password hash that looks like Argon2id or BCrypt, and the lists of roles, statuses and event
  types, with `CHECK` constraints. A bug in the code cannot store a bad value. The lists are
  also Java enums, and a test fails when the two differ.
- **IDs are random UUIDs** made by the API (`UUID.randomUUID()`), so nobody can guess the ID of
  another account or session. Only `audit_events` uses a counting number, because it never
  leaves the server.
- **Times are `timestamptz`, in UTC.** The API sets them from one `Clock` bean, so tests can fix
  the time.
- **Spring Data JPA with Hibernate**, without open session in view: a request holds a database
  connection only inside a service method.
- **The Java code is split by feature:** `user` (accounts), `auth` (sessions, refresh and
  logout), `security` (access tokens, passwords, who may call what), `audit` (the audit log,
  with `AuditLog` to write it), `signup` (sign-up), `account` (changing and resetting a password).

### Redis

Every key starts with `ecr:` (`app.redis.key-prefix`). Nothing in Redis must last: losing it ends
the codes that were sent and starts the limits again.

| Key | Type | Holds | Expires |
| --- | --- | --- | --- |
| `ecr:otp:code:<slot>` | hash | `mac`: HMAC of the code; `tries`: tries so far | 5 minutes after sending |
| `ecr:otp:cooldown:<slot>` | text | `1` while a new code must wait | 30 seconds |
| `ecr:rl:<bucket>:<window ms>:<subject>` | sorted set | one random ID per allowed call, scored by its time | after the window |
| `ecr:ticket:<SHA-256 of the ticket>` | text | HMAC of the purpose and the phone, then the phone encrypted with a key derived from the ticket: a phone verified for sign-up (part 2.3) or a new password (part 2.5, 10 minutes), used once | 15 minutes after the code was checked |

`<slot>` is an HMAC of the purpose and the phone, and `<subject>` an HMAC of the phone or the
address: no key holds a phone number or an IP address. The buckets so far are `otp-ip-hour`,
`otp-phone-hour`, `otp-phone-day`, `otp-verify-ip-hour`, and for sign-up `sign-up-code-ip-hour`,
`sign-up-code-phone-hour` and `sign-up-complete-ip-hour`.

### Sign-up

Part 2.3. Three steps, four addresses under `/api/v1/auth/sign-up` (`signup` package):

```mermaid
sequenceDiagram
    participant W as Website
    participant A as API
    participant R as Redis
    participant P as PostgreSQL
    W->>A: start (name, phone, email)
    A->>P: does the phone have an account?
    A->>R: limits, cooldown, code hash (only for a new number)
    A-->>W: 202, the same either way
    W->>A: verify (phone, code)
    A->>R: check the code, store the hash of a ticket
    A-->>W: ticket
    W->>A: complete (ticket, details, password)
    A->>R: use the ticket up
    A->>P: user, audit rows, session
    A-->>W: access token and refresh cookie
```

Nothing about the person is stored before the phone is verified: the details of step 1 come again
with step 3. See [Sign-up today](security.md#sign-up-today).


### Login on the website

Part 2.6. The website calls the API from the browser (`web/src/lib/api`). The access token stays in
the memory of the page; the refresh token stays in the API's `HttpOnly` cookie, which scripts cannot
read:

```mermaid
sequenceDiagram
    participant B as Browser (website)
    participant A as API
    B->>A: login or finished sign-up
    A-->>B: access token (kept in memory) and refresh cookie
    B->>A: GET /api/v1/me with Authorization: Bearer
    Note over B: reload: the token in memory is gone
    B->>A: POST /api/v1/auth/refresh with the cookie
    A-->>B: new access token and new cookie
    Note over B: a call gets 401: one shared refresh, then the call again once
```

Details and rules: [Login on the website today](security.md#login-on-the-website-today) and
[web/README.md](../web/README.md#login-and-the-api).
