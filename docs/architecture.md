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
see [local services](local-services.md). The API is not connected to either yet.
