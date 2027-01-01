# Decision log

Newest entries go at the bottom of each table.

## Decided

| Date | Decision | Why |
| --- | --- | --- |
| 2026-12-21 | One repository for web, API, config and infrastructure | Related changes stay together in one pull request |
| 2026-12-21 | Java and Spring Boot with PostgreSQL for the backend | Strong security tooling and reliable transactions for bookings and payments |
| 2026-12-21 | Next.js with TypeScript for the website | Fast public pages and one codebase for the booking flow and dashboard |
| 2026-12-21 | Business values in one config file | Requirements will change, and changes should not need code edits |
| 2026-12-21 | The desktop screens in Figma win over the style guide board | The board is older, and some of its colours no longer match the screens |
| 2026-12-21 | The settings file is plain JSON, with a schema and a checker | The website and the Java backend read the same file, and mistakes are explained before they reach either |
| 2026-12-21 | Money is stored in whole paise | No rounding errors, and the unit Razorpay uses |
| 2026-12-21 | The website only displays prices; the backend works out what is charged | A price in the browser can be changed by the visitor |
| 2026-12-21 | Unknown values are `null` and listed as `unconfirmed` | No made-up number can reach a student, and the questions for the client stay next to the values |
| 2026-12-21 | One price per item size, for the Custom plan and for extra items | The design uses the same amounts for both, and a price should be in one place |
| 2026-12-21 | TypeScript types are generated from the schema | The two cannot disagree |
| 2026-12-21 | Spring Boot 4.1 | It still receives free security patches; those for 3.5, the last 3.x line, ended on 30 June 2026 |
| 2026-12-21 | PostgreSQL 19, locally 19.0 | The newest stable major, and Neon supports it. Neon needs a new project for each major, so starting on the newest puts that off. Neon still offers 18 by default, and lacks a few extensions for 19 |
| 2026-12-21 | Redis 8, locally 8.12.2 | The newest stable version, with the security fixes of December 2026. We may use it under the AGPLv3. Valkey, a fork with the BSD licence, is the alternative if that ever becomes a problem |
| 2026-12-21 | Docker Compose is for development only | Servers need other passwords, users, backups and limits |
| 2026-12-21 | GitHub Actions with CodeQL, OSV-Scanner and Gitleaks | Free for a public repository, and no account or key at another company |
| 2026-12-21 | Actions are pinned to a commit, not to a version | The owner of an action can move a version to other code, but not a commit |
| 2026-12-21 | Any known vulnerability in a library fails the check, whatever its severity | Exceptions are written down with a reason and an end date, so none is forgotten |
| 2026-12-21 | No Dependency Review action | It would repeat the library scan, and it reads only the libraries named in `pom.xml`, not the ones they bring along |
| 2027-01-01 | Spring Data JPA with Hibernate, not plain JDBC | Three simple tables, optimistic locking and checked mappings for little code. Open session in view is off and Flyway, not Hibernate, changes the tables |
| 2027-01-01 | The database address comes from `SPRING_DATASOURCE_URL`, `_USERNAME` and `_PASSWORD` | Spring Boot reads these names by itself, and the password stays out of the address, which can appear in the log |
| 2027-01-01 | Random UUIDs made in the API, not counting numbers | IDs cannot be guessed, and an object has its ID before it is stored |
| 2027-01-01 | Database tests use Testcontainers, or a database named in `TEST_DATABASE_URL` | The tests run against real PostgreSQL in the pipeline, and also on a computer without Docker |
| 2027-01-01 | Rate limits use a sliding window (a sorted set per subject, in one Lua script), not a fixed window | A fixed window allows twice the limit where two windows meet: 10 OTP messages in a minute instead of 5 an hour. Our limits are small, so one entry per allowed call costs little. The time comes from Redis, so several API servers agree |
| 2027-01-01 | One server secret, `APP_PEPPER`, for the HMAC of OTP codes and of rate-limit subjects; a key is derived from it for each use | A copy of Redis then reveals no code, phone number or IP address, and a 6-digit code cannot be found by trying all values. One secret is less to manage, and the derived keys keep the uses apart |
| 2027-01-01 | Redis settings in `SPRING_DATA_REDIS_HOST`, `_PORT`, `_PASSWORD` and `_SSL_ENABLED`; `SPRING_DATA_REDIS_URL` is refused | The password stays out of an address that can reach the log, the same rule as for PostgreSQL. A remote Redis must use TLS |
| 2027-01-01 | Redis failures close the door: 503, never a request without its limit | A limit that is skipped when Redis is down would let anyone guess codes by first overloading Redis |
| 2027-01-01 | OTP codes go through an `OtpSender` slot. The default refuses to send; the `dev` profile writes codes to the log, behind two settings and a warning | The SMS provider is not chosen yet. A server without one fails loudly instead of pretending to send, and the log sender cannot be switched on by one mistake |
| 2027-01-01 | Access tokens are signed with HS256 (one shared key), not RS256 or EdDSA | The API both signs and checks its tokens; no other service checks them. One secret is simpler to keep and to change (`JWT_SECRET_PREVIOUS` and `kid`), and asymmetric keys would add a key pair and a JWKS address for nothing. Change to an asymmetric key when another service must check tokens without being able to make them |
| 2027-01-01 | CSRF: the refresh cookie is checked by `Origin` and `SameSite=Strict`, not by Spring's CSRF tokens | Only two addresses read the cookie, and browsers always send `Origin` with a `POST`. Tokens would need another cookie and a header on every call of the website |
| 2027-01-01 | Rotating a refresh token keeps the end of the login (30 days) | A stolen token cannot be kept alive forever by refreshing it; students log in again once a month |
| 2027-01-01 | The cool-down after wrong passwords (`locked_until`) stops only new password logins, never a refresh or an existing session | Anyone can type wrong passwords for someone's phone number; that must not log the owner out. Status `LOCKED` or `DISABLED` does end every session |
| 2027-01-01 | A rotated refresh token that comes back within 5 seconds is refused without ending the login | Two tabs refreshing at once would otherwise log the user out. A thief gains nothing in those seconds: the token is refused either way |
| 2027-01-01 | Sign-up stores nothing before the phone is verified: the details of step 1 and the password of step 3 all come with the last request, with a single-use ticket from step 2 | A record kept from step 1 could be overwritten by someone who starts a sign-up for the same number, who would then choose the password of another person's account. The design asks for the password in step 3 anyway |
| 2027-01-01 | Sign-up never says on step 1 that a number has an account, although the design has that state (D-B5, 4) | Anyone could check any number. A number with an account gets the same answer and no code; the owner learns it only after verifying the number, and the screen offers "Log in" |
| 2027-01-01 | A password reset does not log in; the user logs in with the new password | Design step 4 sends the user to login. Logging in at once would make the OTP alone a login, with the password only as a side effect, and would skip the check of the new password at the login address |
| 2027-01-01 | A reset ends every login; a change ends every login except the one that asked | Whoever reset the password may not be the owner, so nothing stays logged in. A change proves the current password, and D17 promises "You'll stay logged in" |
| 2027-01-01 | "Forgot password" answers the same for a known and an unknown number or email: the same 202, the same limits before the lookup, at least 400 ms per answer, and a refusal of the OTP service or of the SMS provider is logged, not shown | A 429 or 503 that only known numbers can get would reveal them as surely as a different message |
| 2027-01-01 | Password alerts go through a `SecurityAlerts` slot that sends nothing until Phase 5 | D17 promises a WhatsApp and email alert; notifications do not exist yet. The slot is called after every change and reset, so Phase 5 only replaces one class |
| 2027-01-01 | `VerifiedPhoneTickets` also keeps the phone, encrypted with AES-256-GCM under a key derived from the ticket, so a reset can send only the ticket | The reset screen (B4 step 3) has no phone field. Redis still never holds a number in plain text: without the ticket, which only the client has, the value cannot be opened. An HMAC alone would need the client to send the phone again |
| 2027-01-01 | Wrong passwords: 5 in a row pause password login for 15 minutes (`locked_until`); the count is kept in `users` and changed under a row lock; OTP login still works and sets it back | A pause stops guessing (at most 20 guesses an hour per account, with the rate limits on top) without letting anyone lock the owner out: OTP login, refreshes and sessions go on. The row lock counts parallel guesses exactly. Status `LOCKED` stays for staff |
| 2027-01-01 | A phone or email without an account gets the same pause, counted in Redis | Otherwise the pause itself would tell which phone numbers have an account. A count per identifier in Redis costs little and is bounded by the rate limits |
| 2027-01-01 | Every failure of password login is one 401 with one text; OTP login never shows the tries left | The login page must not tell who has an account, or whether a code is waiting for a phone the person may not own |
| 2027-01-01 | The login code request answers the same for every phone: the same limits and cooldown without sending (`OtpService.requestWithoutSending`, shared with sign-up) and at least 400 ms for every answer (`MinimumAnswerTime`) | A different answer, cooldown, limit or time for unknown phones would reveal accounts. Without an SMS provider both answer 503, so even that does not differ |
| 2027-01-01 | The CSRF check and the CORS rule with credentials cover every address under `/api/v1/auth`, whatever the method, instead of a list of addresses | Every address there gets the cookie or sets it. A login from another website could otherwise log the visitor into the attacker's account. Sign-up and "Forgot password" are covered without a rule of their own |
| 2027-01-01 | Every error that a screen must tell apart has one field, `reason`, in kebab-case, from one list (`ErrorReason`); the same key where the meaning is the same | Sign-up, login and account had grown `reason` and `code` with two styles. The website maps one field, and a new refusal cannot appear without a row in the table of backend/README.md (a test checks it) |

## Open

| Question | Needed by | Notes |
| --- | --- | --- |
| Prices, rules and contact details the client has not confirmed | Before launch | Listed with a question each under `unconfirmed` in [`settings.json`](../packages/config/settings.json) |
| SMS provider for OTP codes: MSG91 or Twilio | Before the first real sign-up | The client chooses. Either needs the sender ID and the message templates registered under India's DLT rules first. The provider becomes a new `OtpSender`; it must not log the code or the whole number, must throw `OtpDeliveryException` when it cannot send, and needs a timeout. Its key goes in an environment variable |
