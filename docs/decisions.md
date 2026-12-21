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

## Open

| Question | Needed by | Notes |
| --- | --- | --- |
| Spring Boot 3 or 4? | 0.8 | Free security patches for 3.5, the last 3.x line, ended on 30 June 2026. A supported 4.x version is recommended. |
| Prices, rules and contact details the client has not confirmed | Before launch | Listed with a question each under `unconfirmed` in [`settings.json`](../packages/config/settings.json) |
