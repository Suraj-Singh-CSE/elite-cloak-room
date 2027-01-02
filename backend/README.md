# Backend API

Java 21 and Spring Boot 4.1. This service owns all business rules, prices,
permissions and data. So far it has a health address, the security rules that
every later part builds on, one error format, API documentation, the database
tables for accounts, sessions and the audit log, the OTP service and rate limits in Redis,
the security core of login (password hashing, access tokens, rotating refresh tokens in
a cookie, refresh and logout), sign-up, the login addresses (password and OTP login with a
cool-down after wrong passwords, "log out on all devices" and "who am I"), and changing and
resetting a password. Part 2.9 attacked all of it; the attacks are tests (`AttackScenariosTest`).
Phase 3 adds the booking tables (part 3.0), prices worked out on the server (part 3.1), dates and
slots (part 3.2), the booking and address API (part 3.3) and payments with Razorpay in test mode
(part 3.4).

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
| `APP_ENVIRONMENT` | none (`dev`: `development`) | Where the API runs: `development`, `staging` or `production`. Required outside `dev`; checked before anything else. See [Environments](#environments) |
| `APP_STAGING_FEATURE_OVERRIDES` | none | Staging only: features of settings.json switched on for this server, separated by commas. Only `onlinePayment` so far |
| `APP_OTP_SENDER` / `APP_OTP_ALLOW_LOG_SENDER` | `disabled` / `false` (`dev`: `log` / `true`) | `log` writes OTP codes to the log instead of an SMS; needs both. Refused in production |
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
| `APP_REDIS_PLAINTEXT_HOSTS` | none | Names of Redis services on a private Docker network of this server that may do without TLS, such as `redis` on the staging server. One word each, never a host of another computer |
| `APP_PEPPER` | none (`dev`: a fixed value) | Server secret for the hashes of OTP codes and rate-limit subjects, at least 32 characters |
| `JWT_SECRET` | none (`dev`: a random key at every start) | Key that signs access tokens: base64 of at least 32 random bytes, from `openssl rand -base64 32`. The API does not start without it outside `dev`. Different on every server, never in a file of the repository |
| `JWT_SECRET_PREVIOUS` | none | The key before the last change, still accepted. See below |
| `ACCESS_TOKEN_LIFETIME` | `15m` | How long an access token is valid: 1 to 15 minutes |
| `REFRESH_TOKEN_LIFETIME` | `30d` | How long a login lasts: 1 hour to 90 days. Refreshing does not make it longer |
| `RAZORPAY_KEY_ID` | none | Razorpay test key id (`rzp_test_...`). Required when `features.onlinePayment` is on; a live key stops the start. See [Payments](#payments) |
| `RAZORPAY_KEY_SECRET` | none | Secret of that key. Required with online payment on |
| `RAZORPAY_WEBHOOK_SECRET` | none | Secret of the Razorpay webhook, at least 16 characters. Required with online payment on; without it the webhook answers 503 |

The backend reads real environment variables. It does not open the `.env` file.
Without a database address, a Redis password or `APP_PEPPER` it does not start; nor with
`SPRING_DATA_REDIS_URL`, or a Redis on another computer without TLS. Outside `dev`, it does
not start without `JWT_SECRET` and `APP_ENVIRONMENT` either. On a hosting platform, `DATABASE_URL`
and `REDIS_URL` may replace the separate database and Redis settings; every variable of a server
is in [docs/deployment-contract.md](../docs/deployment-contract.md).

`Dockerfile` builds the image for a server (Temurin 21 JRE, its own user, a health check on
`/api/v1/health`, JVM settings by memory in `docker/start.sh`); see [deploying staging](../docs/deploy-staging.md) and the [deployment contract](../docs/deployment-contract.md).

### Environments

`app.environment` (`APP_ENVIRONMENT`) says where the API runs. `Deployment` checks its rules before
any other bean is made, so a wrong setting stops the start with the reason
(`DeploymentEnvironmentFailureAnalyzer`), before the API connects to anything:

| | `development` | `staging` | `production` |
| --- | --- | --- | --- |
| Needed | set by the `dev` profile; the tests set it too | on the staging server | on the live server |
| The `dev` profile | yes | refused | refused |
| `APP_STAGING_FEATURE_OVERRIDES` | refused | allowed (`onlinePayment` only) | refused |
| OTP codes in the log (`app.otp.sender=log`) | allowed | allowed: there is no SMS provider yet, and only test data | refused |
| Live Razorpay keys (`app.payments.allow-live-keys=true`) | refused | refused | allowed |

- **Staging feature overrides** switch a feature on for one staging server, on top of
  settings.json, which stays as it is. `onlinePayment` is the only one allowed, so that a real
  Razorpay test payment can be made while `npm run check:config` keeps the committed file at
  `false` (cancellation and tax are not confirmed yet). Features that the website reads when it is
  built (packing, same day, early bird, referral, the plans) are refused: the website and the API
  would disagree. The API logs a warning at start that names them.
- Tests: `DeploymentTest` (every rule), `StagingFeatureOverridesTest` (the settings that the API
  uses) and `StagingStartTest` (the whole API starting as the staging server does).

### Change the signing key

1. Set `JWT_SECRET_PREVIOUS` to the old key and `JWT_SECRET` to a new one, and restart.
   Tokens signed with the old key keep working; new ones use the new key.
2. After 15 minutes, every old token has run out: remove `JWT_SECRET_PREVIOUS` and restart.

If a key may have leaked, skip the waiting: set only the new key. Everyone then needs a new
access token, which the website gets by itself with the refresh cookie.

## Error reasons

Every error is RFC 9457 JSON (`application/problem+json`) with `status`, `title`, a fixed `detail`
and `requestId`. Errors that a screen must tell apart also have a `reason`, in kebab-case; the
website chooses its message by `reason`, never by the text of `detail`. A 429 also has `retryAfter`
(seconds) and the `Retry-After` header. The one list is `web/ErrorReason`; `ErrorReasonTest` fails
when a reason is missing here.

A body that is not JSON, or has a value of the wrong type, answers 400 without a `reason`. Whole
numbers and booleans must be JSON numbers and booleans: `1.5`, `1e1`, `"2"` or `"true"` are refused
(`StrictJsonInput`, since part 3.8).

| `reason` | Status | Where | Meaning |
| --- | --- | --- | --- |
| `invalid` | 400 | sign-up, availability, bookings, addresses | A field or parameter is not valid. `errors` lists `{field, message}`; the value is never repeated |
| `invalid-phone` | 400 | every address that reads a phone | Not a 10-digit Indian mobile number |
| `identifier-invalid` | 400 | forgot password: request, verify | Neither a mobile number nor an email address |
| `too-many-attempts` | 429 | sign-up, login, account, availability, payments, bookings, addresses | A limit (or, in sign-up, the resend cooldown). Wait `retryAfter` seconds |
| `resend-cooldown` | 429 | login: code request | A code was sent a moment ago. Wait `retryAfter` seconds |
| `code-not-accepted` | 400 (sign-up, forgot), 401 (login) | sign-up verify, login with a code, forgot verify | The code is wrong, badly formed, expired, used up, or none was sent (or, in login and forgot, the phone has no usable account). One answer for all |
| `verification-expired` | 400 | sign-up complete, forgot reset | The ticket of a verified phone is missing, unknown, expired, used, or for another phone or purpose |
| `phone-not-available` | 409 | sign-up complete | The number has an account (only a verified owner gets this far) |
| `email-not-available` | 409 | sign-up complete | The email address belongs to another account. The ticket still works |
| `wrong-credentials` | 401 | login with a password | Unknown phone/email, no password, wrong password, or an account that cannot log in. One answer for all |
| `password-login-paused` | 429 | login with a password | 5 wrong passwords: password login is paused for `retryAfter` seconds; a code still works |
| `current-password-wrong` | 400 | change password | The current password is wrong |
| `no-password` | 409 | change password | The account has no password yet (OTP only): use "Forgot password" to set one |
| `password-changed-meanwhile` | 409 | change password | The password changed while this change was checked. Try again |
| `account-not-active` | 403 | change password | The account is locked or disabled |
| `login-ended` | 401 | change password | The login of the access token has ended. Log in again |
| `payments-unavailable` | 503 | payments: start, verify, webhook | Online payment is switched off (`features.onlinePayment`), or the Razorpay keys (the webhook: its secret) are not set |
| `payment-provider-unavailable` | 503 | payments: start | Razorpay did not answer in time or refused the order. Nothing was stored; try again |
| `booking-not-payable` | 409 | payments: start | The booking does not wait for payment (a draft, confirmed, cancelled or expired), or has no total |
| `quote-expired` | 409 | payments: start | The price of the booking has expired; price it again |
| `payment-in-progress` | 409 | payments: start; bookings: change, quote, cancel | A payment of the booking is authorised or captured already; wait for the webhook |
| `payment-not-verified` | 400 | payments: verify | The checkout's answer is for an order of another booking, or its signature is wrong. One answer for all |
| `booking-changed` | 409 | bookings: change, quote, cancel | The `version` sent is not the booking's any more (another tab changed it). Load it again |
| `booking-not-editable` | 409 | bookings: change, quote | The booking is confirmed, cancelled or expired |
| `booking-not-cancellable` | 409 | bookings: cancel | The booking is paid (cancelling with a refund comes in Phase 4), cancelled or expired |
| `plan-not-available` | 409 | bookings: create, quote | Group or Custom plan (Phase 3b) |
| `location-not-available` | 409 | bookings, addresses | The location (or the location of the chosen address) is not live |
| `too-many-drafts` | 409 | bookings: create | 3 bookings in DRAFT or AWAITING_PAYMENT already; finish, cancel or resume one |
| `too-many-addresses` | 409 | addresses: save | 10 saved addresses already; remove one |
| `address-not-found` | 404 | bookings: change | The `addressId` of a visit is not one of the caller's saved addresses, or was removed. The same for another student's address |
| `add-on-not-available` | 400 | bookings: change | An add-on that is not in settings.json or cannot be added to the plan |
| `packing-not-available` | 409 | bookings: change, quote | Packing chosen while `features.packing` is off |
| `pickup-required` | 409 | bookings: change, quote | A return or a price needs the pick-up first |
| `slot-full` | 409 | bookings: quote | The time slot is full; nothing was priced or reserved. `visit` is `PICKUP` or `RETURN` |
| `slot-past` | 409 | bookings: change, quote | The date or slot has passed. `visit` says which |
| `slot-outside-window` | 409 | bookings: change, quote | The date is beyond the 90 days of pick-ups, or the return is outside the storage window (also after the pick-up moved). `visit` says which |
| `slot-closed` | 409 | bookings: change, quote | A closed date or weekday. `visit` says which |
| `slot-too-soon` | 409 | bookings: change, quote | Too little notice for the date, or the slot starts within 2 hours. `visit` says which |
| `password-rules` | 422 | change password, forgot reset | The new password breaks rules. `problems` lists `{reason, rule, message}`: `reason` is `too-short`, `too-long`, `no-number`, `no-symbol`, `same-as-old` or `same-as-phone`; `rule` is the line of the D17 checklist, `LENGTH`, `NUMBER_AND_SYMBOL`, `NOT_OLD`, or `NOT_PHONE` (which the checklist does not show) |

Errors without a `reason` (401 without a valid access token, 403 from the `Origin` check, 404,
415, 503 …) are told apart by their status.

## Login addresses

Every address under `/api/v1/auth` needs the `Origin` header of the website (CSRF) and may set
or read the refresh cookie. A login answers like a refresh: the cookie, and
`{"accessToken": "…", "expiresIn": 900}`. Errors: see [Error reasons](#error-reasons). See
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
  refresh, logout, sign-up, the login addresses, "Forgot password" and Razorpay's webhook (checked by
  its signature; CORS refuses it to every website). A new address that anyone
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
  `PasswordLoginService`, `OtpLoginService` and "Forgot password". That includes the limits that
  other addresses share: a request that counts in a limit of the OTP service for an account must
  count in it without one, or the next request elsewhere tells them apart.
- **A new attack, or a new address under `/api/v1/auth`:** add it to `AttackScenariosTest`
  (`security` package), the list of attacks that [Attack scenarios](../docs/security.md#attack-scenarios)
  points to.
- **An answer that must not reveal which way it went** (an account exists or not): wrap the work
  in `MinimumAnswerTime.atLeast(floor, work)`, which also covers exceptions.
- **An invalid phone number** (`InvalidPhoneNumberException`) becomes `400` with a fixed text and
  `reason: invalid-phone` in `ApiExceptionHandler`, wherever it is thrown; catch it yourself only
  to name the field.
- **Errors with a text of their own** (a screen needs more than "The request is not valid."):
  start from `Problems.create(status, request)`, set a fixed detail written in the code, and set
  `reason` to an `ErrorReason` key, as `SignUpController`, `LoginController` and `AccountErrors`
  do; or throw an `ApiRefusal` (since part 3.3), which `ApiExceptionHandler` answers the same way. A new refusal gets a new `ErrorReason` and a row in [Error reasons](#error-reasons). Never put
  input or an exception message in the detail.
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
| `address` | Saved addresses (D15): `Address`, `AddressLines` (the text, shared with visits), `AddressRepository`; the address API (part 3.3): `AddressController`, `AddressService` |
| `booking` | Bookings: `Booking`, `BookingStatus` (the allowed changes), `BookingReferences` (the public Booking ID), items, price lines, visits and `VisitSlotCounterRepository` (time-slot capacity), each with its repository; the booking API (part 3.3): `BookingController`, `BookingService`, `BookingExpiry` and its job, `StudentRateLimits`; since part 4.0 the timeline (`BookingStatusEvent`, `StatusActor`), handover codes (`HandoverCodes`, `VisitHandoverCode`) and charges (`BookingCharge`, `BookingChargeLine`) |
| `payment` | Razorpay payments (part 3.4): `RazorpayClient`, `PaymentService` (start, checkout check), `RazorpayWebhookService` (the only place that confirms a booking), the keys (`RazorpayCredentials`), and the tables `Payment`, `PaymentWebhookEvent` with their repositories |
| `availability` | Dates and time slots (part 3.2): `VisitCalendar` (the rules), `SlotAvailability` (places left), `SlotReservations` (reserve, release, move for the booking API), `AvailabilityController` |
| `support` | Support issues (part 4.0, D13): `SupportIssue`, `IssueCategory`, `IssueStatus`, `SupportIssueReferences`, `SupportIssues` |
| `receipt` | Payment receipts (part 4.0, D10, D16): `Receipt`, `ReceiptLine`, `FinancialYear`, `Receipts` (issues them), `ReceiptCounters` |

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

### Bookings (part 3.0)

- **Read a booking, address, item, price line, visit or payment for a student only with a method
  that takes the owner's user ID:** `findByIdAndUserId`, `findByReferenceAndUserId`,
  `findByBookingIdForOwner(bookingId, userId)`. Answer 404 when it finds nothing, the same as for a
  booking that does not exist. Methods named `...ForSystem...` skip the owner and are only for the
  server itself (the webhook, staff tools later); never pass them an ID from a request.
- **Change a booking's status only with `Booking.moveTo` and `Booking.cancel`.** They follow the
  table of `BookingStatus` and throw `BookingTransitionException` otherwise. The details and the
  price change only while the booking is a `DRAFT`; moving back from `AWAITING_PAYMENT` to `DRAFT`
  drops the price's expiry, so it must be priced again.
- **Make Booking IDs with `BookingReferences.newReference()`**, and check input with
  `BookingReferences.isValid` before a lookup.
- **Price a booking only with `QuoteService.quote`** (see [Pricing](#pricing-part-31)). It stores
  the price with `Booking.recordQuote` and replaces the `BookingPriceLine`s and `BookingItem`s as a
  whole (`deleteByBookingId`, then `saveAll`), in the same transaction. Never take an amount from a
  request.
- **Visits copy the address** (`Visit.atSavedAddress`); never join a booking to the saved address
  for its history.
- **Time slots:** since part 3.2, only through `SlotReservations` (see
  [Dates and slots](#dates-and-slots-part-32)), which checks the calendar first and then uses
  `VisitSlotCounterRepository.reserve` / `release` inside the transaction that saves the visit.
  Never read the count, add one and save it.
- **Webhooks:** call `PaymentWebhookEventRepository.recordIfNew` first; 0 means the event was
  handled already. Never store the body of a webhook, a card number or a UPI id.
- The ids of items, time slots and locations come from settings.json. The database checks only
  their format; check that they exist before saving.

### Dashboard tables (part 4.0)

- **Change a booking's status only with `Booking.moveTo(target, actor, [note,] now)` and
  `Booking.cancel(reason, actor, now)`, then `BookingRepository.save`, also for a managed booking.**
  The booking records a `BookingStatusEvent`; `save` stores it in the same transaction. Without
  `save`, the commit fails (`bookings_status_event_check`). The actor is `STUDENT`, `SYSTEM`,
  `STAFF` or `WEBHOOK`; a note is short plain text written in the code, never personal data. Read
  the timeline with `BookingStatusEventRepository.findByBookingIdForOwner`.
- **Handover codes only through `HandoverCodes`:** `showForOwner(userId, visitId)` (makes the code
  the first time), `rotateForOwner` (a new code), `verifyForStaff(visitId, code)` (for the Staff
  app: `VERIFIED`, `WRONG`, `LOCKED`, `BLOCKED`, `ALREADY_USED`, `NO_CODE`). A visit of another
  student or one that cannot have a code throws `HandoverCodes.UnavailableException` (`isFound()`
  false → 404). Never log the code; `HandoverCode.toString()` leaves it out.
- **Charges:** `BookingCharge.extendStorage` / `returnChange`, priced by the server with its
  `BookingChargeLine`s (no discounts). It ends once: `markPaid` (signed webhook only), `cancel` or
  `expire`. A Razorpay order for a charge is `Payment.forCharge(bookingId, chargeId, …)`; the
  webhook tells it apart by `Payment.isForCharge()`. `PaymentRepository.findBookingPaymentsForOwner`
  gives the booking's own payments, `findByChargeIdForOwner` those of a charge.
- **Notification preferences:** `UserAccount.changePreferences(NotificationPreferences, now)` sets
  the four D7 toggles at once and `preferences_updated_at`; it returns false and touches nothing if
  nothing changed. Audit a change as `PREFERENCES_UPDATED` (part 4.3).
- **Support issues only through `SupportIssues.raise`,** which checks the booking with the owner's
  id and the item against the booking's items; `moveForSystem` follows `IssueStatus`. Issue IDs come
  from `SupportIssueReferences` (`ISS-` and 8 Crockford base32 characters).
- **Receipts only through `Receipts.issueFor(paymentId)`**, for a captured payment, after an
  owner-scoped read of the payment when the student asks. It is idempotent and numbers receipts
  without gaps per financial year (`ReceiptCounters`, in the same transaction). Read them with
  `ReceiptRepository.findByIdForOwner`, `findByPaymentIdForOwner` and `findForOwner`.

## Pricing (part 3.1)

`PricingEngine` (package `pricing`) is the only code that works out an amount. The browser sends
choices (plan, add-ons and quantities, packing, extra weeks, pick-up date, location), never a
price. The engine is pure: no database and no clock; the caller passes `today`, the date in
`business.timeZone`. Every amount is a whole number of paise in a `long`, added and multiplied with
`Math.addExact`/`multiplyExact`, so an impossible amount throws instead of wrapping around.

`QuoteService.quote(userId, booking, addOns, pickupDate)` is what part 3.3 calls. In one
transaction it locks the booking (owner-scoped), prices it, replaces its `booking_price_lines` and
`booking_items`, stores the subtotal, discount, total, `settings_version` and `quote_expires_at`,
and writes the audit event `BOOKING_QUOTED` (booking ID and total only). Plan, location, extra
weeks and packing come from the booking. A `DRAFT` is priced as it is; an `AWAITING_PAYMENT`
booking goes back to `DRAFT` (the only way `Booking` allows a new price), and the caller moves it
to `AWAITING_PAYMENT` again, with a new Razorpay order for the new total. Any other status throws
`BookingTransitionException`; a refused choice throws `PricingException` with a `PricingFailure`,
and nothing is changed.

### The rules

With today's settings (packing, same day, early bird and referral switched off), a Basic booking
with nothing extra costs ₹559 (`55900`).

| Line (kind) | When | Amount | Label, as in C5 and D16 | Example today |
| --- | --- | --- | --- | --- |
| `PLAN` | always; only Basic in Phase 3 (Group and Custom: `PLAN_NOT_AVAILABLE`) | `plans.basic.pricePaise` | `Basic Plan · 60 days` | ₹559 |
| `ADD_ON`, one per item | an item with `canBeAddOn`, quantity 1–20 (else `NOT_AN_ADD_ON`, `UNKNOWN_ITEM`, `QUANTITY_OUT_OF_RANGE`) | quantity × `itemPrices.standardPaise` or `bulkyPaise`, by the item's size | `Cycle × 1` | cycle ₹299, medium box ₹149 |
| `PACKING` | chosen, and `features.packing` on (else `PACKING_NOT_AVAILABLE`) | `packing.pricePaise` | `Packing service` | off |
| `VISITS` | pick-up at least `visits.freeFromDaysAhead` days ahead | 0 | `Pick-up & drop-off · Free` | 2+ days ahead |
| `SAME_DAY_FEE` | pick-up today and `features.sameDay` on | `visits.sameDayPaise` | `Same-day pick-up` | off: today is refused |
| `SHORT_NOTICE_FEE` | pick-up 1 to `freeFromDaysAhead − 1` days ahead and `visits.shortNoticePaise` set | `shortNoticePaise` | `Short-notice pick-up` | `null`: tomorrow is refused |
| `EXTRA_WEEKS` | 1 to `storage.maxExtraWeeks` weeks (else `EXTRA_WEEKS_OUT_OF_RANGE`) | weeks × `storage.extraWeekPaise` | `Extra storage · 2 weeks` | 2 weeks ₹298 |
| `DISCOUNT_EARLY_BIRD` | `features.earlyBird` on and pick-up on or after today + `discounts.earlyBird.fromDaysAhead` | − `percent` % of plan + add-ons + packing + extra weeks, rounded half up | `Early-bird discount · 10%` | off (Basic + cycle 14 days ahead: −₹85.80) |
| `DISCOUNT_REFERRAL` | a referral and `features.referral` on (else `REFERRAL_NOT_AVAILABLE`) | − `discounts.referral.friendDiscountPaise`, at most what is left after the early bird | `Referral discount` | off; Phase 3 has no referral input |

- A pick-up date before today is never allowed (`PICKUP_DATE_IN_PAST`). A date before the free
  ones without a fee that allows it is `PICKUP_DATE_TOO_SOON`. The short-notice fee never stands
  in for a same-day pick-up: today needs `features.sameDay`.
- The location must exist (`UNKNOWN_LOCATION`) and be live (`LOCATION_NOT_LIVE`).
- Lines come in the order of the table; add-ons in the order of `items` in settings.json. Lines of
  0 are left out, except `VISITS`. A fee replaces the `VISITS` line.
- The subtotal is the sum of the lines that are not discounts, the discount the sum of the
  discount lines (never above the subtotal), and the total the subtotal minus the discount.
- `storage_days` of the booking is `storage.includedDays`; extra weeks are counted apart.
- Taxes are included in the prices (`tax.includedInPrices`): there is no GST line. TODO once the
  client confirms GST: show the tax part on the invoice (D16 says "Included [to confirm]").

**Rounding.** Only the early-bird percentage can give a fraction of a paisa. It is rounded to whole
paise half up, `(base × percent + 50) / 100`, so exactly half a paisa goes to the student:
₹858.05 at 10 % gives a discount of ₹85.81. All other amounts are whole paise already.

**Settings version.** `settings_version` is SHA-256, in lower-case hex, of the exact bytes of
settings.json in the jar, worked out once at start-up (`SettingsVersion`). The raw bytes, not a
re-written JSON, so `sha256sum packages/config/settings.json` at the commit of that time gives the
same value. Any change of the file gives a new version.

**Quote validity.** A price may be paid for `app.booking.quote-valid-for` (30 minutes by default,
from 1 minute to 1 day); then the booking is priced again.

**Shared test vectors.** [`packages/config/pricing-cases.json`](../packages/config/pricing-cases.json)
has the cases of the table with their expected lines and totals, including switches turned on by
an `override`. `PricingCasesTest` runs them against the engine, and `pricing-cases.test.ts` against
the estimate of the pricing page. A case the page cannot show (it has no date, location or referral)
has a `websiteSkip` with the reason; every other case must give the same amounts on both sides.
The amounts follow settings.json: when a price changes, update the cases with it.

## Dates and slots (part 3.2)

The package `availability` decides which dates and time slots may be booked and how many places
are left. What a date costs (same-day fee, early-bird discount) is the pricing engine's job (part
3.1); this part only says whether a date is allowed and gives the facts a price needs (`daysAhead`,
`notice`, `extraWeeks`).

### The rules (`VisitCalendar`)

Every date is a local date in `business.timeZone` (Asia/Kolkata), never in the time zone of the
server. `VisitCalendar` takes the time as a parameter, so every rule is tested at any moment.

| Rule | Pick-up | Return |
| --- | --- | --- |
| Window | today … today + `app.booking.pickup-horizon-days` (90) | pick-up + 1 day … pick-up + `storage.includedDays` − 1 + `storage.maxExtraWeeks` × 7 |
| Today | only if `features.sameDay` is on | the same |
| 1 day ahead up to `visits.freeFromDaysAhead` − 1 | only if `visits.shortNoticePaise` is set (it is `null`: not offered) | the same |
| Closed | `app.booking.closed-dates` (ISO dates) and `closed-weekdays` | the same |
| A slot | starts at least `app.booking.same-day-lead-time` (2 h) from now; one that has started is past | the same |

- **Storage days are counted with the pick-up date as day 1**, as C4 shows ("60 days included,
  15 May – 13 Jul"). A return on the last included day needs no extra week.
- **`extraWeeksFor(pickupDate, returnDate)`** = the days after the last included day, divided by 7
  and **rounded up**: with a pick-up on 15 May, 13 Jul → 0, 14–20 Jul → 1, 21 Jul → 2. The booking
  API (3.3) and the pricing engine (3.1) take the extra weeks from the chosen return date with it.
- **"Decide later"** (C4) is a booking without a return visit; nothing is reserved for it.
- The states, in the order in which they win: `PAST`, `OUTSIDE_WINDOW`, `CLOSED`, `TOO_SOON`,
  then `FULL` or `AVAILABLE` from the counters (`SlotState`).

### Places left (`SlotAvailability`)

`between(kind, from, to, pickupDate)` gives each date with its facts and, for each slot, the
capacity (`visits.slotCapacity`), the places taken, the places left and the state. At most 62 days
per call, read with one query. These exact numbers stay on the server.

### Reserving (`SlotReservations`, for the booking API)

A scheduled visit holds a place while its booking is `AWAITING_PAYMENT`, `CONFIRMED`, `PICKED_UP`,
`IN_STORAGE` or `OUT_FOR_DELIVERY` (`SlotReservations.heldBy(status, visit)`). So the booking API
reserves when a booking is priced (DRAFT → AWAITING_PAYMENT), releases when it is priced again
(→ DRAFT), expires or is cancelled, and keeps the place when it is confirmed.

- **Call `sync(before, after, pickupDate)`** with `heldBy` of the booking before and after the
  change, **in the transaction that saves the booking and its visits.** It reserves, moves,
  releases or does nothing. A retried request finds `before == after` and changes nothing; two
  copies at the same moment are stopped by the booking's `@Version`, and the loser's counter change
  rolls back with it.
- `reserve` checks the calendar first and throws `SlotNotBookableException` (`UNKNOWN_SLOT`,
  `PAST`, `OUTSIDE_WINDOW`, `CLOSED`, `TOO_SOON`) without reserving; it answers `RESERVED` or
  `FULL`. `move` takes the new place first and gives the old one back only if that worked, in one
  transaction. `release` never goes below 0 and is not checked against the calendar.
- A place already held stays held even if it could not be booked now (for example within the lead
  time): `sync` with the same place does nothing.

### `GET /api/v1/availability`

Needs `Authorization: Bearer` (any logged-in user). 120 calls per user per minute
(`app.booking.availability-per-user-per-minute`), invalid ones included.

| Parameter | |
| --- | --- |
| `kind` | `PICKUP` or `RETURN` (required) |
| `from`, `to` | `YYYY-MM-DD`, both included, at most 62 days, each within 730 days of today (required) |
| `pickupDate` | `YYYY-MM-DD`; required for `RETURN`, refused for `PICKUP` |

```json
{
  "kind": "RETURN", "timeZone": "Asia/Kolkata", "today": "2027-01-01",
  "from": "2027-03-01", "to": "2027-03-31", "pickupDate": "2027-01-10",
  "firstDate": "2027-01-11", "lastDate": "2027-06-30", "includedUntil": "2027-03-10",
  "timeSlots": [{ "id": "morning", "start": "09:00", "end": "11:00" }, "…"],
  "dates": [{
    "date": "2027-03-11", "state": "AVAILABLE", "daysAhead": 69, "notice": "FREE",
    "sameDay": false, "tooSoon": false, "closed": false,
    "insideIncludedDays": false, "extraWeeks": 1,
    "slots": [{ "id": "morning", "state": "FEW_LEFT" }, "…"]
  }, "…"]
}
```

- A slot's `state`: `AVAILABLE`, `FEW_LEFT` (at most `app.booking.few-left-threshold`, 3, places
  left), `FULL`, `PAST`, `CLOSED`, `TOO_SOON` or `OUTSIDE_WINDOW`. **No counts:** see
  [decisions](../docs/decisions.md). A date's `state` is that of its best slot, or why the date
  cannot be booked.
- `notice` is `SAME_DAY`, `SHORT_NOTICE` or `FREE` (`null` for a past date); `insideIncludedDays`
  and `extraWeeks` are set for returns inside the window only. `firstDate`/`lastDate` are the
  window and the notice rules, closed dates aside; `includedUntil` is for returns only.
- Errors: 401 without a valid token; 400 `invalid` with `errors` (`kind`, `from`, `to`,
  `pickupDate`); 429 `too-many-attempts` with `retryAfter` and `Retry-After`.

The rules of `app.booking` are in `application.yaml`, not in packages/config, because the client
has not been asked about them yet and a change there needs the website too. The horizon, closed
dates and lead time should move to settings.json once the client decides them.

## Bookings API (part 3.3)

The booking flow (C1–C6, C9) on top of parts 3.0–3.2 and 3.4: `BookingController` and
`BookingService` in the package `booking`. Every address needs `Authorization: Bearer` and works
only on the caller's own bookings: they read only with the owner-scoped methods of the
repositories, so another student's booking answers **404 exactly like a missing one** (the same
status, detail and headers). Requests carry choices, never amounts: an extra field such as
`totalPaise` is ignored, and every amount comes from `PricingEngine`. Why:
[Bookings and addresses today](../docs/security.md#bookings-and-addresses-today-part-33).

### The lifecycle

```text
POST /bookings ──► DRAFT ──PATCH (choices)──► DRAFT
                     │
                     └─POST …/quote──► AWAITING_PAYMENT ──signed webhook (3.4)──► CONFIRMED
                         prices (QuoteService)   │   places held                places still held
                         + reserves its places   │
                         (SlotReservations.sync) ├─PATCH ─────────────────────► DRAFT, places released
                         in one transaction      └─price expired + 15 min grace,
                                                   no payment on its way (job) ► DRAFT, places released
DRAFT untouched for 30 days (job) ──► EXPIRED
DRAFT, AWAITING_PAYMENT ──POST …/cancel──► CANCELLED, places released
```

- **`quote` is the only way to AWAITING_PAYMENT.** In one transaction it locks the booking, prices
  it with `QuoteService.quote` (lines, items, totals, settings version, `quoteExpiresAt` = now + 30
  minutes), moves it to AWAITING_PAYMENT and reserves the pick-up and (if chosen) the return with
  `SlotReservations.sync`. A full slot (`slot-full`) or a refused date rolls all of it back: no
  price lines, the status and version as before. A booking that waits for payment already is priced
  again and keeps its places (`sync` with the same place does nothing).
- **A change of a booking that waits for payment** moves it back to DRAFT and releases its places
  in the same transaction; it must be priced again, with a new Razorpay order for the new total.
- **`version`.** Every change, price and cancel sends the `version` of the booking the client last
  read; another one answers 409 `booking-changed` and changes nothing. The row is locked (`select …
  for update`) while it is changed, and every change gives a new version, also one of the visits or
  add-ons only.
- **A payment on its way** (a payment AUTHORIZED or CAPTURED) blocks changes, new prices and
  cancelling: 409 `payment-in-progress`. The webhook decides first.
- **Cancelling** is for DRAFT and AWAITING_PAYMENT only in Phase 3. A paid booking answers 409
  `booking-not-cancellable`: refunds follow the client's cancellation rules, which are not confirmed
  yet (`cancellation` in settings.json), so that is Phase 4.

### Addresses

| Address | Body | Answers |
| --- | --- | --- |
| `POST /api/v1/bookings` | `{plan: "BASIC", locationId: "lpu", resumeDraft?: true}` | 201 the new DRAFT (Booking ID from `BookingReferences`, `storageDays` from settings.json, `draftStep` 1, the items of the plan). With `resumeDraft: true`, 200 and the draft of the same plan and location changed last, if there is one. 400 `invalid` (`plan`, `locationId`); 409 `plan-not-available` (GROUP, CUSTOM), `location-not-available`, `too-many-drafts` (3 in DRAFT or AWAITING_PAYMENT; resuming works at the limit) |
| `GET /api/v1/bookings?limit=20&before=…` | none | 200 `{bookings: [summary], nextBefore}`, the newest first; `limit` 1–50 (20); `before` is `nextBefore` of the previous page (`null` on the last). A summary: `id, reference, version, status, plan, locationId, draftStep, pickupDate, pickupSlotId, totalPaise (null for a draft), quoteExpiresAt, createdAt, updatedAt`. 400 `invalid` (`limit`, `before`, also an id of someone else's booking) |
| `GET /api/v1/bookings/{id}` | none | 200 the booking (below). 404 |
| `PATCH /api/v1/bookings/{id}` | `{version, addOns?, packing?, customerNote?, whatsappUpdates?, draftStep?, pickup?, return?}` | 200 the booking. 400 `invalid`, `add-on-not-available`; 404; 404 `address-not-found`; 409 `booking-changed`, `booking-not-editable`, `payment-in-progress`, `packing-not-available`, `pickup-required`, `location-not-available`, `slot-past`, `slot-outside-window`, `slot-closed`, `slot-too-soon` |
| `POST /api/v1/bookings/{id}/quote` | `{version}` | 200 the booking, AWAITING_PAYMENT, with `priceLines`, the totals and `quoteExpiresAt`. 404; 409 `booking-changed`, `booking-not-editable`, `payment-in-progress`, `pickup-required`, `slot-full`, `slot-*`, `plan-not-available`, `location-not-available`, `packing-not-available`; 400 `invalid`, `add-on-not-available` (settings changed since the draft) |
| `POST /api/v1/bookings/{id}/cancel` | `{version}` | 200 the booking, CANCELLED; its visits CANCELLED and places released. 404; 409 `booking-changed`, `booking-not-cancellable`, `payment-in-progress` |

Errors of every address also: 401 without a valid access token; 429 `too-many-attempts`. The limits
per user, bookings and addresses together, in any minute: 60 changes (`POST`, `PATCH`, `DELETE`)
and 120 reads (`app.booking.writes-per-user-per-minute`, `reads-per-user-per-minute`), refused
requests included.

**The fields of a change.** A field left out is not changed.

| Field | Rule |
| --- | --- |
| `addOns` | `{itemId: quantity}` of items with `canBeAddOn` (C2), 1–20 each; replaces the add-ons as a whole; 0 removes one. Checked by `PricingEngine.itemsFor` and stored as `booking_items` at once (the quote writes them again) |
| `packing` | `true` only while `features.packing` is on |
| `customerNote` | at most 500 characters, line breaks allowed, no other control characters; `""` removes it |
| `draftStep` | 1–5, the step to resume at (C9) |
| `pickup` | `{date: "YYYY-MM-DD", slotId, addressId}`, all three. The address must be one of the caller's saved addresses, not archived, at a live location; the visit keeps a copy of its text. The calendar must allow the slot (`VisitCalendar`); whether a place is left is decided by the quote |
| `return` | `{date, slotId, addressId}` after a pick-up: the extra weeks follow from the date (`VisitCalendar.extraWeeksFor`). Or `{decideLater: true, extraWeeks?}` (C4): no return visit (one chosen before is removed) and the extra weeks bought by hand, 0–`storage.maxExtraWeeks` (0 when left out). A new pick-up date checks the chosen return again |

**The booking** (`BookingViews.BookingView`):

```json
{
  "id": "…", "reference": "ECR-7K3M9QXD", "version": 4, "status": "AWAITING_PAYMENT",
  "plan": "BASIC", "locationId": "lpu", "draftStep": 5, "storageDays": 60,
  "includedUntil": "2027-03-03", "extraWeeks": 0, "packing": false, "whatsappUpdates": true,
  "customerNote": null,
  "items": [{ "itemId": "mattress", "source": "PLAN_INCLUDED", "quantity": 1 }, "…",
            { "itemId": "cycle", "source": "ADD_ON", "quantity": 1 }],
  "addOns": { "cycle": 1 },
  "pickup": { "kind": "PICKUP", "date": "2027-01-03", "slotId": "midday", "start": "11:00",
              "end": "13:00", "status": "SCHEDULED", "addressId": "…",
              "address": { "kind": "HOSTEL", "locationId": "lpu", "hostel": "BH-4", "room": "512",
                           "landmark": null, "house": null, "…": null } },
  "return": null,
  "priceLines": [{ "kind": "PLAN", "label": "Basic Plan · 60 days", "quantity": 1,
                   "unitPaise": 55900, "amountPaise": 55900 }, "…"],
  "subtotalPaise": 85800, "discountPaise": 0, "totalPaise": 85800, "currency": "INR",
  "quoteExpiresAt": "2027-01-01T10:30:00Z",
  "payment": { "status": "CAPTURED", "method": "UPI", "amountPaise": 85800,
               "refundedPaise": 0, "capturedAt": "…" },
  "createdAt": "…", "updatedAt": "…", "confirmedAt": null, "cancelledAt": null
}
```

- A **draft has no price**: `priceLines` is empty and the amounts and `quoteExpiresAt` are `null`
  (the website shows its estimate). A price left from before a booking went back to DRAFT is not
  shown.
- `payment` is the newest payment, without Razorpay ids, signatures or keys; `null` before one.
- `return: null` is "Decide later" (or not chosen yet).

### Expiry (`BookingExpiry`, `BookingExpiryJob`)

Every minute (`app.booking.expiry-job.every`, a pause between runs; `enabled: false` switches it
off, as the tests do), at most 200 bookings of each kind per run (`batch`):

| What | When | Then |
| --- | --- | --- |
| An unpaid price | AWAITING_PAYMENT, `quote_expires_at` older than `app.booking.payment-grace` (15 minutes), and no payment AUTHORIZED or CAPTURED | back to **DRAFT**, its places released; audit `BOOKING_EXPIRED` with `stage: price`, `status: DRAFT`. The student keeps what they filled in and prices it again |
| An old draft | DRAFT not changed for `app.booking.draft-expires-after` (30 days) | **EXPIRED** (final); audit `BOOKING_EXPIRED` with `stage: draft` |

- The grace lets a UPI payment started just before the price expired still be confirmed: until
  then the webhook finds AWAITING_PAYMENT and confirms it. `POST …/payments` refuses an expired
  price at once (`quote-expired`), so no new payment starts in the grace.
- **Safe twice and on several servers.** Each booking gets a transaction of its own: it is claimed
  with `select … for update skip locked` (a booking that a student, a payment start, the webhook or
  another server holds is skipped until the next run, never waited for), read again with
  `findForSystemByIdForUpdate` and checked again under that lock. A run that finds nothing changes
  nothing.
- **With the webhook.** The webhook locks the payment, then the same booking row. If it commits
  first, the booking is CONFIRMED and keeps its places; if the job commits first, the webhook finds
  a DRAFT and refunds the payment in full (`booking-not-payable`). Tested in
  `BookingPaymentFlowTest`, also with both at once.

## Addresses API (part 3.3)

Saved addresses (D15): `AddressController` and `AddressService` in the package `address`. Bearer
token, the caller's own addresses only: another student's address answers 404 like a missing one.
The same limits as the bookings, counted together.

| Address | Body | Answers |
| --- | --- | --- |
| `GET /api/v1/addresses` | none | 200 `{addresses: [address]}`, not archived, the oldest first |
| `POST /api/v1/addresses` | `{kind, locationId, label?, hostel, room, landmark?}` (HOSTEL) or `{kind: "HOME" \| "OTHER", locationId, label?, house, street, landmark?, city, state, pinCode}`, and `makeDefault?` | 201 the address. 400 `invalid` with the fields (required, lengths as in the database, no control characters, a 6-digit PIN code not starting with 0, a known location); 409 `location-not-available`, `too-many-addresses` (10) |
| `PATCH /api/v1/addresses/{id}` | the same fields, all replaced; or only `{makeDefault: true}` | 200 the address. 404 (not the caller's, or archived); 400; 409 |
| `DELETE /api/v1/addresses/{id}` | none | 204: **archived**, never deleted (bookings keep their copy anyway). 404 |

An address: `{id, kind, label, locationId, hostel, room, house, street, landmark, city, state,
pinCode, isDefault, createdAt, updatedAt}`. Fields of the other kind are ignored when saving, and
`null` in the answer.

- **The default.** The first address saved is the default. `makeDefault: true` moves it, with
  `AddressRepository.clearDefault` and `Address.makeDefault` in one transaction. Removing the default
  makes the oldest remaining address the default, so the booking flow always has one to preselect;
  `makeDefault: false` is ignored.
- **One change at a time per student.** Every change first locks the student's row in `users`, so
  two saves at the same moment cannot pass the limit of 10 and two default switches cannot leave two
  defaults (the partial unique index is the last guard).
- **Audit:** `ADDRESS_CREATED`, `ADDRESS_UPDATED` (`fieldsChanged`, `madeDefault`) and
  `ADDRESS_ARCHIVED` (`newDefaultId`), with ids only, never the text.

## Payments

Part 3.4: Razorpay's Standard Checkout, **in test mode only** (a live key stops the start unless
`app.payments.allow-live-keys=true`). Setting up the Dashboard and running with test keys:
[docs/payments.md](../docs/payments.md). Why: [security](../docs/security.md#payments-today).

```text
price (3.1/3.3) ──► POST …/payments ──► Razorpay order ──► checkout in the browser
   AWAITING_PAYMENT     (server total)                            │
                                                                  ▼
                        POST …/payments/verify  ◄── payment id + signature (for the screen only)
                        answers "processing"; never confirms
                                                                  │
Razorpay ──► POST /api/v1/payments/razorpay/webhook (signed) ──► CONFIRMED, or a full refund
```

| Address | Body | Answers |
| --- | --- | --- |
| `POST /api/v1/bookings/{bookingId}/payments` (access token) | none | 200 `{keyId, orderId, amountPaise, currency: "INR", bookingReference, prefill: {name}}`. The amount is the booking's `total_paise`, never from the request. A second call gives back the open order of the same amount (no second order). 404 for a booking of someone else (the same as a missing one); 409 `booking-not-payable`, `quote-expired`, `payment-in-progress`; 429 `too-many-attempts` (20 per user per 15 minutes); 503 `payments-unavailable`, `payment-provider-unavailable` |
| `POST /api/v1/bookings/{bookingId}/payments/verify` (access token) | `{razorpay_order_id, razorpay_payment_id, razorpay_signature}` from the checkout | 200 `{status: "processing" \| "confirmed"}`. Checks that the order is one of this booking and the signature (HMAC-SHA256 of `order_id\|payment_id` with the key secret, constant time); records the payment id. Never confirms. 400 `payment-not-verified` (audited as `WEBHOOK_REJECTED` with `source: checkout`); 404; 429 (30 per user per 15 minutes); 503 |
| `POST /api/v1/payments/razorpay/webhook` (no token, for Razorpay) | Razorpay's event, raw | 200 (empty) when handled, ignored or repeated. 400 for a missing, repeated or wrong `X-Razorpay-Signature` or a missing `X-Razorpay-Event-Id`, audited as `WEBHOOK_REJECTED`, nothing stored. 429 above 600 per minute per address. 500 when the server failed (Razorpay sends it again). 503 without `RAZORPAY_WEBHOOK_SECRET` |

The webhook, in one transaction: check the signature of the raw bytes before reading JSON →
`recordIfNew(eventId, type, sha256(body))` (0: repeated, answer 200) → lock the payment by its order
id → lock the booking → act:

| Event | What happens |
| --- | --- |
| `payment.authorized` | Payment `AUTHORIZED`. Nothing is confirmed; capture is automatic in the Dashboard |
| `payment.captured`, `order.paid` | Amount = the order's amount, currency INR → payment `CAPTURED` (the kind of method only) and audit `PAYMENT_CAPTURED`. Booking `AWAITING_PAYMENT` with the same total → `CONFIRMED` and audit `BOOKING_CONFIRMED`. Otherwise a full refund (below). The same payment again → nothing |
| `payment.failed` | Payment `FAILED` with Razorpay's short reason (letters only, no numbers) and audit `PAYMENT_FAILED`. The order can still be paid |
| `refund.processed` | Payment `PARTIALLY_REFUNDED` or `REFUNDED` with the amount refunded so far, audit `PAYMENT_REFUNDED` |
| anything else | `IGNORED` |

A captured payment is **refunded in full instead of confirming** (audit `PAYMENT_REFUNDED`, stage
`requested`) when: its amount or currency is not the order's (`amount-mismatch`; the payment row is
left as it was); the booking was priced again (`total-changed`); the booking expired, was cancelled
or went back to a draft (`booking-not-payable`); or the booking is paid already, by another order
or another payment of the same order (`duplicate-payment`). The refund is asked for inside the
transaction with `X-Refund-Idempotency: ecr-refund-<payment id>-<amount>`: if Razorpay fails, the
whole webhook is rolled back and answered 500, and Razorpay's retry asks again with the same key.

- **Never confirm a booking anywhere else.** Only `RazorpayWebhookService` calls
  `moveTo(CONFIRMED)`.
- **Slots:** a booking holds its places from pricing on (part 3.2, `SlotReservations`), so the
  webhook reserves nothing when it confirms, and a late payment for an expired or cancelled booking
  (whose places were released) is refunded. The expiry job of part 3.3 (`BookingExpiry`) moves an
  unpaid booking back to `DRAFT` under its row lock (`findForSystemByIdForUpdate`, the lock the
  webhook takes too) before releasing its places, so it cannot cross a confirmation: a capture that
  arrives afterwards finds a DRAFT and is refunded (`booking-not-payable`), tested in
  `BookingPaymentFlowTest`.
- **Tests** never call Razorpay: `FakeRazorpay` (the JDK's HTTP server) stands in for the API, and
  the keys are made at run time.
- **`RazorpayClient.fetchPayment`** reads a payment for a reconciliation job; nothing calls it yet.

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

Errors: `invalid`, `code-not-accepted` (verify), `verification-expired`, `phone-not-available` and
`email-not-available` (complete), `too-many-attempts`; see [Error reasons](#error-reasons).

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
| `POST /api/v1/account/password` (access token) | `{currentPassword, newPassword}` | 204: stored, every other login ended, this one stays. 400 `current-password-wrong`; 401 `login-ended` (the login of the token is over); 403 `account-not-active`; 409 `no-password` ("This account has no password yet. Use Forgot password to set one.") or `password-changed-meanwhile`; 422 `password-rules`; 429 `too-many-attempts` |
| `POST /api/v1/auth/password/forgot/request` | `{identifier}`: mobile number or email | 202 `{codeSentTo, resendAfter, validFor}`, the same with or without an account: `codeSentTo` is the typed number masked, or `null` for an email address; `resendAfter` 30, `validFor` 300 (seconds). 400 `identifier-invalid`; 429 `too-many-attempts` |
| `POST /api/v1/auth/password/forgot/verify` | `{identifier, code}` | 200 `{ticket, validFor: 600}`. 400 `code-not-accepted` for a wrong or expired code, no code and no account alike; 429 `too-many-attempts` |
| `POST /api/v1/auth/password/forgot/reset` | `{ticket, newPassword}` | 204: stored, every login ended, the cool-down ended, nobody logged in. 400 `verification-expired`; 422 `password-rules` (the ticket still works); 429 `too-many-attempts` |

- **Errors** have a `reason`, see [Error reasons](#error-reasons). 422 has `problems`:
  `[{reason, rule, message}]`, where `reason` is a `PasswordPolicy.Problem` in kebab-case and
  `rule` is the line of the D17 checklist: `LENGTH`, `NUMBER_AND_SYMBOL`, `NOT_OLD`, or
  `NOT_PHONE`, which the checklist does not show.
- **Limits:** change 5 per user per 15 minutes. Request: 1 per number or email per 30 seconds,
  5 per hour, 10 per day, 20 per client address per hour. Verify: 10 per number or email and 30
  per client address per hour. Reset: 20 per client address per hour. Asking and checking take at
  least 400 ms (`MinimumAnswerTime`, `app.account.minimum-answer-time`). A number or email address
  without an account counts in the limits of the OTP service too, which login and sign-up share
  (`OtpService.requestWithoutSending`, `countRequestWithoutPhone`, `verifyWithoutPhone`).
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
