# Backend API

Java 21 and Spring Boot 4.1. This service owns all business rules, prices,
permissions and data. So far it has a health address, the security rules that
every later part builds on, one error format, API documentation, the database
tables for accounts, sessions and the audit log, the OTP service and rate limits in Redis,
the security core of login (password hashing, access tokens, rotating refresh tokens in
a cookie, refresh and logout), sign-up, the login addresses (password and OTP login with a
cool-down after wrong passwords, "log out on all devices" and "who am I"), and changing and
resetting a password.

## Run it

You need Java 21, PostgreSQL and Redis: `mvnw` downloads the right Maven version and
checks it. For PostgreSQL and Redis on your own computer, see
[`docs/local-services.md`](../docs/local-services.md#the-backend-and-postgresql); with the
`dev` profile, export `POSTGRES_PASSWORD` and `REDIS_PASSWORD` first. Run the commands in this folder.

| | Linux and macOS | Windows (PowerShell) |
| --- | --- | --- |
| Start | `./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"` | `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"` |
| Check before sharing | `./mvnw clean verify` | `.\mvnw.cmd clean verify` |
| Format the code | `./mvnw spotless:apply` | `.\mvnw.cmd spotless:apply` |

- Health: <http://localhost:8080/api/v1/health>
- API documentation: <http://localhost:8080/api/docs>

`verify` compiles with every warning as an error, runs the tests and checks the
format. The tests start PostgreSQL and Redis in Docker; without Docker, set `TEST_DATABASE_URL`
([database tests](../docs/local-services.md#database-tests)) and `TEST_REDIS_URL`
([Redis tests](../docs/local-services.md#redis-tests)). The build needs `../packages/config`, so a container image must be built
from the root of the repository.

## Settings of the server

They are in [`application.yaml`](src/main/resources/application.yaml), which is
safe for production. The `dev` profile adds what is only for your own computer:
the documentation, readable log lines, and access for `http://localhost:3000`.

| Environment variable | Default | Meaning |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | none | `dev` on your own computer, never on a server |
| `SERVER_ADDRESS` | `127.0.0.1` | Who can connect. A container needs `0.0.0.0` |
| `SERVER_PORT` | `8080` | Port |
| `WEB_ORIGIN` | none (`dev`: `http://localhost:3000`) | Exact addresses of websites that may call the API from a browser, separated by commas. The API does not start with `*` |
| `SPRING_DATASOURCE_URL` | none (`dev`: compose, from `POSTGRES_PORT` and `POSTGRES_DB`) | JDBC address of PostgreSQL. On a server with `?sslmode=require` or stronger |
| `SPRING_DATASOURCE_USERNAME` | none (`dev`: `POSTGRES_USER`) | Database user |
| `SPRING_DATASOURCE_PASSWORD` | none (`dev`: `POSTGRES_PASSWORD`) | Database password |
| `SPRING_DATA_REDIS_HOST` | `localhost` (`dev`: `127.0.0.1`) | Redis server |
| `SPRING_DATA_REDIS_PORT` | `6379` (`dev`: `REDIS_PORT`) | Redis port |
| `SPRING_DATA_REDIS_PASSWORD` | none (`dev`: `REDIS_PASSWORD`) | Redis password. Required |
| `SPRING_DATA_REDIS_SSL_ENABLED` | `false` | TLS to Redis. Required when Redis is on another computer |
| `APP_PEPPER` | none (`dev`: a fixed value) | Server secret for the hashes of OTP codes and rate-limit subjects, at least 32 characters |
| `JWT_SECRET` | none (`dev`: a random key at every start) | Key that signs access tokens: base64 of at least 32 random bytes, from `openssl rand -base64 32`. The API does not start without it outside `dev`. Different on every server, never in a file of the repository |
| `JWT_SECRET_PREVIOUS` | none | The key before the last change, still accepted. See below |
| `ACCESS_TOKEN_LIFETIME` | `15m` | How long an access token is valid: 1 to 15 minutes |
| `REFRESH_TOKEN_LIFETIME` | `30d` | How long a login lasts: 1 hour to 90 days. Refreshing does not make it longer |

The backend reads real environment variables. It does not open the `.env` file.
Without a database address, a Redis password or `APP_PEPPER` it does not start; nor with
`SPRING_DATA_REDIS_URL`, or a Redis on another computer without TLS. Outside `dev`, it does
not start without `JWT_SECRET` either.

### Change the signing key

1. Set `JWT_SECRET_PREVIOUS` to the old key and `JWT_SECRET` to a new one, and restart.
   Tokens signed with the old key keep working; new ones use the new key.
2. After 15 minutes, every old token has run out: remove `JWT_SECRET_PREVIOUS` and restart.

If a key may have leaked, skip the waiting: set only the new key. Everyone then needs a new
access token, which the website gets by itself with the refresh cookie.

## Login addresses

Every address under `/api/v1/auth` needs the `Origin` header of the website (CSRF) and may set
or read the refresh cookie. A login answers like a refresh: the cookie, and
`{"accessToken": "…", "expiresIn": 900}`. Errors are RFC 9457 JSON with a `reason` key for the
website (the same keys as sign-up where the meaning is the same), and `retryAfter` (seconds, also
in `Retry-After`) on a 429. See
[The login addresses today](../docs/security.md#the-login-addresses-today).

| Address | Body | Answers |
| --- | --- | --- |
| `POST /api/v1/auth/login/password` | `{"identifier": "98765 43210" or "a@b.in", "password": "…"}` | 200 tokens. 401 `wrong-credentials` for every failure. 429 `password-login-paused` during the cool-down, 429 `too-many-attempts`. 400 for a missing field |
| `POST /api/v1/auth/login/otp/request` | `{"phone": "98765 43210"}` | 202 `{"codeSentTo": "+91********10", "resendAfter": 30, "validFor": 300}`, whether or not the phone has an account, and never faster than 400 ms. 429 `resend-cooldown` or `too-many-attempts`. 400 `invalid-phone`. 503 without an SMS provider |
| `POST /api/v1/auth/login/otp/verify` | `{"phone": "…", "code": "482719"}` | 200 tokens. 401 `code-not-accepted` for a wrong, expired or used code and a phone without an account. 429 `too-many-attempts` |
| `POST /api/v1/auth/logout-all` | none; `Authorization: Bearer` | 204, ends every session of the user and deletes the cookie |
| `POST /api/v1/auth/refresh`, `/logout` | the cookie | as before (part 2.1) |
| `GET /api/v1/me` | `Authorization: Bearer` | 200 `{"id", "fullName", "phoneMasked", "email" (or null), "role", "hasPassword", "createdAt"}`. 401 without a token, or when the account is locked or disabled |

The numbers are in `app.login` in `application.yaml`: 5 wrong passwords in a row pause password
login for 15 minutes (OTP login still works); 20 password logins per client address and 10 per
phone or email in 15 minutes; wrong passwords for a phone or email without an account are
remembered for 7 days in Redis, so that it pauses the same way; every answer of the code request
takes at least 400 ms (`app.login.minimum-answer-time`).

The numbers of the OTP service (5 minutes, 5 tries, 30 seconds, 5 per hour, 10 per day, 20
requests and 30 checks per address) are in `app.otp` in `application.yaml`. They belong to the
security design, so they are not in `packages/config`. `app.otp.sender` is `disabled` (every code is
refused with 503) until an SMS provider is added; the `dev` profile uses `log`, which needs
`app.otp.allow-log-sender=true`.

## Business settings

Prices and rules come from
[`packages/config/settings.json`](../packages/config/README.md). The build copies
the file into the jar, so a change needs a new build. The API does not start if
a value is missing, unknown or of the wrong kind, and says which one. A value
that the client has not confirmed is `null`.

`npm run check:config` checks more: rules between values, and whether a feature
may be switched on. The backend does not repeat those checks.

When the schema changes, `BusinessSettingsSchemaTest` fails until
`BusinessSettings` has the same names, types and limits.

The server and its log use UTC. Work out business dates, such as "2 days ahead",
with `business.timeZone` (Asia/Kolkata), never with the time zone of the server.

## Rules for new code

- **Every address is closed** until `SecurityConfiguration` opens it. Without a
  login, an unknown address therefore answers 401, not 404. Every address under
  `/api` needs an access token in `Authorization: Bearer`, except the health check,
  refresh, logout, sign-up, the login addresses and "Forgot password". A new address that anyone
  may call goes into `WITHOUT_ACCESS_TOKEN` there; every address under `/api/v1/auth` already gets
  the Origin check. Get the caller with `@AuthenticationPrincipal
  AuthenticatedUser user` (user ID, session ID, role).
- **Passwords** only through `PasswordPolicy` (the rules) and `PasswordHasher` (Argon2id).
  Never log or return a password, a token or a hash.
- **Sessions** only through `SessionService`: `create` after a login, `rotate`,
  `logout`, `revoke`, `revokeAllForUser`. The refresh token goes only into the cookie
  (`RefreshCookie`); an address that reads or sets the cookie must be under `/api/v1/auth`,
  where the Origin check and the CORS rule with credentials of `SecurityConfiguration` already
  cover every address. Record how the person logged in with `create(user, userAgent, ip,
  LoginMethod)`.
- **A step after an OTP code** (finishing a sign-up, a new password) takes a ticket from
  `VerifiedPhoneTickets`: `issue` after `VERIFIED`, `consume` right before the change. When the
  client sends only the ticket, read the phone with `peekPhone` and use it up with `consumePhone`.
- **An answer that reveals an account** is a bug: a phone or email without an account must get
  the same status, body, headers, limits and time as one with an account. See `SignUpService`,
  `PasswordLoginService`, `OtpLoginService` and "Forgot password".
- **An answer that must not reveal which way it went** (an account exists or not): wrap the work
  in `MinimumAnswerTime.atLeast(floor, work)`, which also covers exceptions.
- **An invalid phone number** (`InvalidPhoneNumberException`) becomes `400` with a fixed text and
  `reason: invalid-phone` in `ApiExceptionHandler`, wherever it is thrown; catch it yourself only
  to name the field.
- **Errors with a text of their own** (a screen needs more than "The request is not valid."):
  start from `Problems.create(status, request)` and set a fixed detail written in the code, and a
  key for the screen, as `SignUpController`, `LoginController` and `AccountErrors` do. Never put
  input or an exception message in it.
- **Errors** are always RFC 9457 JSON with a request ID. Throw an exception; do
  not build an error body. Messages of exceptions go to the log, never to the
  client. The ID is also in the `X-Request-Id` header and on the log lines of the
  request.
- **Packages** are named after features. `web` has what all of them share.
- **Request bodies** can be 64 KB. Photo uploads will need their own limit.

| Package | Contents |
| --- | --- |
| `health` | Health address |
| `security` | Who may call what, CORS, the Origin check, access tokens (`AccessTokens`, `JwtKeys`), passwords (`PasswordHasher`, `PasswordPolicy`) |
| `web` | Error format, request ID, body limit, security headers |
| `docs` | API documentation |
| `settings` | Business settings |
| `database` | Refuses a remote database address without TLS |
| `user` | Accounts: `UserAccount` and its repository; "who am I" (`MeController`) |
| `login` | Password and OTP login, the cool-down after wrong passwords (`LoginAttempts`), "log out on all devices" (`LoginController`) |
| `auth` | Login sessions (refresh tokens): `LoginSession`, `SessionService`, the cookie, refresh and logout (`AuthController`) |
| `audit` | The audit log: `AuditLog` writes events |
| `redis` | Refuses unsafe Redis settings; `RedisCommands` turns every Redis failure into 503 |
| `secret` | `Pepper`: HMAC-SHA256 with the server secret |
| `ratelimit` | `RateLimiter`: sliding-window limits in Redis |
| `otp` | `OtpService`: one-time codes, and the `OtpSender` slot for an SMS provider; `VerifiedPhoneTickets`: single-use proof that a phone was verified |
| `signup` | Sign-up in three steps: `SignUpController`, `SignUpService` |
| `account` | Changing the password (D17) and "Forgot password" (B4); `SecurityAlerts`, the slot for the alerts of Phase 5 |

The `Clock` bean in `ClockConfiguration` gives the current time; use it instead of
`Instant.now()`, so tests can fix the time.

## Database

Flyway creates and changes the tables when the API starts, from
[`src/main/resources/db/migration`](src/main/resources/db/migration). Hibernate only checks
them. Never edit a migration that is on `develop`; add a new one. How to write and test
one: [`docs/local-services.md`](../docs/local-services.md#migrations). What the tables
hold: [Data](../docs/architecture.md#data).

- A list in a `CHECK` constraint (roles, statuses, revoke reasons, audit event types) is
  also a Java enum. `SchemaTest` fails until both are the same.
- Write audit events only with `AuditLog`, which checks the detail. Never put a password,
  an OTP, a token or a hash in it.

## Redis, rate limits and OTP codes

- **The client address** for limits and the audit log comes only from `ClientIp.of(request)`.
- **A rate limit:** `rateLimiter.check("login-ip-hour", ClientIp.rateLimitSubject(ip), 20,
  Duration.ofHours(1))`. If it is not `allowed()`, answer 429 with `Retry-After` set to
  `retryAfter()`. Several limits that must count together go in one `check(List)`. The subject is
  hashed; never build a key with a phone number or an address yourself.
- **Phone numbers** come from `PhoneNumber.parse(text)`, which accepts what people type and gives
  E.164 (`+919876543210`). It throws `InvalidPhoneNumberException` (400) without repeating the
  text, and prints as `+91********10`.
- **OTP codes:** `otpService.request(phone, purpose, ip)` and `otpService.verify(phone, purpose,
  code, ip)`. Give the same answer whether or not the phone has an account. `verify` already limits
  checks per address (`app.otp.verify-per-ip-per-hour`, 30): answer `LIMITED` with 429 and
  `Retry-After` set to `retryAfter()`. Do not show `WRONG_CODE` and `NEW_CODE_NEEDED` in a way that
  tells someone who does not own the phone whether a code is waiting for it: either use one message
  for both ("The code is wrong or has expired"), or show the tries left only in a flow where the
  person has just requested the code in the same session.
- **Redis down** throws `RedisUnavailableException`, which becomes 503. Do not catch it to let the
  request through.
- **Tests** use `TestRedis`, like `TestDatabase`; call `TestRedis.deleteTestKeys(redis)` before each
  test.

## Sign-up

Part 2.3, design D-B1. Four addresses, all `POST` with a JSON body, no access token, and only from
the website (`Origin` must be one of `WEB_ORIGIN`, otherwise 403). What they guarantee:
[Sign-up today](../docs/security.md#sign-up-today).

| Address | Body | Answer |
| --- | --- | --- |
| `/api/v1/auth/sign-up/start` | `fullName`, `phone`, `email` (optional) | `202` `{"codeSentTo": "+91********10", "resendAfter": 30, "validFor": 300}`, the same whether or not the number has an account |
| `/api/v1/auth/sign-up/resend` | `phone` | the same as `start` |
| `/api/v1/auth/sign-up/verify` | `phone`, `code` | `200` `{"ticket": "…", "validFor": 900}` |
| `/api/v1/auth/sign-up/complete` | `ticket`, `phone`, `fullName`, `email` (optional), `password`, `acceptedTerms` (must be `true`), `whatsappUpdates` (optional, default `false`) | `201` `{"accessToken": "…", "expiresIn": 900}` and the refresh cookie, like `/api/v1/auth/refresh` |

Errors are RFC 9457 JSON with a fixed `detail`, a `reason` for the screen and the request ID:

| Status | `reason` | When |
| --- | --- | --- |
| 400 | `invalid` | A field is not valid. `errors` lists `{field, message}`; the value is never repeated |
| 400 | `code-not-accepted` | `verify`: the code is wrong, badly formed, expired, used up, or none was sent. One answer for all |
| 400 | `verification-expired` | `complete`: the ticket is missing, unknown, expired, used, or for another phone |
| 409 | `phone-not-available` | `complete`: the number has an account (only a verified owner gets this far) |
| 409 | `email-not-available` | `complete`: the email address belongs to another account. The ticket still works |
| 429 | `too-many-attempts` | A limit or the resend cooldown. `Retry-After` and `retryAfter` give the seconds |

The limits are in `app.sign-up` in `application.yaml`: 10 code requests per client address and 5 per
phone in any hour (start and resend together), and 20 attempts to finish per address in any hour.
The limits of `app.otp` apply as well: the 30-second cooldown, 5 codes per phone per hour and 10 per
day, and 30 code checks per address per hour. The ticket lives 15 minutes
(`app.verified-phone-tickets.valid-for`). Every answer of `start` and `resend` takes at least
400 ms (`app.sign-up.minimum-answer-time`), so its time does not tell whether a code was sent.

For the screens (part 2.7): never show the design's step-1 state "An account with this mobile number
already exists" (D-B5, 4), because the API never reveals it; step 2 should offer "Already have an
account? Log in" instead.

Not built here: the referral code of step 3 belongs to pricing and checkout (Phase 4); "Passwords
don't match" is checked by the screen; "Continue with Google" is not part of Phase 2.

## Passwords: change and reset

Built in part 2.5. Numbers in `app.account` of `application.yaml`; asking for a reset code uses
those of `app.otp`. Why: [security](../docs/security.md#changing-and-resetting-a-password-today).

| Address | Body | Answers |
| --- | --- | --- |
| `POST /api/v1/account/password` (access token) | `{currentPassword, newPassword}` | 204: stored, every other login ended, this one stays. 400 `CURRENT_PASSWORD_WRONG`; 401 `LOGIN_ENDED` (the login of the token is over); 403 `ACCOUNT_NOT_ACTIVE`; 409 `NO_PASSWORD` ("This account has no password yet. Use Forgot password to set one.") or `PASSWORD_CHANGED_MEANWHILE`; 422 `PASSWORD_RULES`; 429 |
| `POST /api/v1/auth/password/forgot/request` | `{identifier}`: mobile number or email | 202 `{codeSentTo, resendAfter, validFor}`, the same with or without an account: `codeSentTo` is the typed number masked, or `null` for an email address; `resendAfter` 30, `validFor` 300 (seconds). 400 `IDENTIFIER_INVALID`; 429 |
| `POST /api/v1/auth/password/forgot/verify` | `{identifier, code}` | 200 `{ticket, validFor: 600}`. 400 `CODE_INVALID` for a wrong or expired code, no code and no account alike; 429 |
| `POST /api/v1/auth/password/forgot/reset` | `{ticket, newPassword}` | 204: stored, every login ended, the cool-down ended, nobody logged in. 400 `TICKET_INVALID`; 422 `PASSWORD_RULES` (the ticket still works); 429 |

- **Errors** have a `code` for the website. 429 has `Retry-After` and `retryAfter` (seconds).
  422 has `problems`: `[{code, rule, message}]`, where `code` is a `PasswordPolicy.Problem` and
  `rule` is the line of the D17 checklist: `LENGTH`, `NUMBER_AND_SYMBOL`, `NOT_OLD`, or
  `NOT_PHONE`, which the checklist does not show.
- **Limits:** change 5 per user per 15 minutes. Request: 1 per number or email per 30 seconds,
  5 per hour, 10 per day, 20 per client address per hour. Verify: 10 per number or email and 30
  per client address per hour. Reset: 20 per client address per hour. Asking and checking take at
  least 400 ms (`MinimumAnswerTime`, `app.account.minimum-answer-time`).
- **The forgot addresses** need the `Origin` of the website, like refresh and logout, and ignore
  an `Authorization` header.
- **Reset tickets** come from the shared `VerifiedPhoneTickets`, with a life of 10 minutes
  (`app.account.ticket-valid-for`). The reset sends only the ticket: the phone is read with
  `peekPhone` before the rules are checked, and `consumePhone` uses the ticket up right before the
  new hash is stored.
- **`SecurityAlerts`** is told after every change and reset. `NoSecurityAlerts` sends nothing;
  Phase 5 replaces it with the WhatsApp and email alert.

## Choices

- **One health address, without Spring Boot Actuator.** It says that the API
  answers, and nothing else. Actuator would add more addresses to protect and has
  nothing to check until there is a database.
- **Tomcat's own errors**, such as a header above 8 KB, use the same format.
- **springdoc 3.2.0** is the last version made for Spring Boot 4.1. Update both
  together. It uses Jackson 2 for itself; our code uses Jackson 3.
- **google-java-format 1.36.1**: 1.37.0 does not work with Spotless 3.12.0.
- **Spring Data JPA with Hibernate**, with open session in view off and `ddl-auto:
  validate`. Plain JDBC would need more code for the same three tables, and no check
  that the code and the tables match.
- **The tests get their database from `TestDatabase`,** through a Spring test customizer
  in `src/test/resources/META-INF/spring.factories`. It comes before every other setting,
  so a `SPRING_DATASOURCE_URL` of your own computer is never used by a test. `TestRedis` does
  the same for Redis and the server secret. Another customizer gives every test a random
  `JWT_SECRET`, so the tests start the API as a server does, and no key is written in the
  repository.
- **Lettuce, the Redis client of Spring Boot,** refuses commands at once while the connection is
  down, instead of keeping them until it is back. A request then gets its 503 without waiting.
- **No Redis health check.** The health address says only that the API answers, so it cannot be
  used to learn about Redis.
- **Access tokens with Spring Security's resource server and Nimbus**
  (`spring-boot-starter-security-oauth2-resource-server`), not a JWT parser of our own.
  We sign the tokens ourselves; no other login server is involved. HS256: see
  [decisions](../docs/decisions.md).
- **Bouncy Castle** (`bcprov-jdk18on`) only because Spring Security's
  `Argon2PasswordEncoder` needs it. Spring Boot does not manage its version, so
  `pom.xml` does.

See [`docs/security.md`](../docs/security.md) for the security rules, and for what
must happen when login and the server are set up.
