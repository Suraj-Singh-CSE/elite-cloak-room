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

## Open

| Question | Needed by | Notes |
| --- | --- | --- |
| Spring Boot 3 or 4? | 0.8 | Free security patches for 3.5, the last 3.x line, ended on 30 June 2026. A supported 4.x version is recommended. |
| Referral discount amount | 0.7 | Not stated in the design |
| Final prices and contact details | Before launch | The design uses sample values |
