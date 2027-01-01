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
| 2027-01-01 | Access tokens are signed with HS256 (one shared key), not RS256 or EdDSA | The API both signs and checks its tokens; no other service checks them. One secret is simpler to keep and to change (`JWT_SECRET_PREVIOUS` and `kid`), and asymmetric keys would add a key pair and a JWKS address for nothing. Change to an asymmetric key when another service must check tokens without being able to make them |
| 2027-01-01 | CSRF: the refresh cookie is checked by `Origin` and `SameSite=Strict`, not by Spring's CSRF tokens | Only two addresses read the cookie, and browsers always send `Origin` with a `POST`. Tokens would need another cookie and a header on every call of the website |
| 2027-01-01 | Rotating a refresh token keeps the end of the login (30 days) | A stolen token cannot be kept alive forever by refreshing it; students log in again once a month |
| 2027-01-01 | The cool-down after wrong passwords (`locked_until`) stops only new password logins, never a refresh or an existing session | Anyone can type wrong passwords for someone's phone number; that must not log the owner out. Status `LOCKED` or `DISABLED` does end every session |
| 2027-01-01 | A rotated refresh token that comes back within 5 seconds is refused without ending the login | Two tabs refreshing at once would otherwise log the user out. A thief gains nothing in those seconds: the token is refused either way |

## Open

| Question | Needed by | Notes |
| --- | --- | --- |
| Prices, rules and contact details the client has not confirmed | Before launch | Listed with a question each under `unconfirmed` in [`settings.json`](../packages/config/settings.json) |
