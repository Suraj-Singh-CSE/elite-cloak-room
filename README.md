# Elite Cloak Room

Student luggage pick-up, storage and drop-off. Students hand over what they
don't want to carry home at the end of a semester; it is stored safely and
brought back when they return.

The service starts at LPU, Phagwara, and is designed to expand to more
campuses and cities.

> **Status:** Phase 0 (foundation). There is no runnable app yet.

## Tech stack

| Layer | Choice |
| --- | --- |
| Website | Next.js, TypeScript |
| Backend API | Java 21, Spring Boot, Spring Security |
| Database | PostgreSQL |
| Sessions and rate limits | Redis |
| Edge protection | Cloudflare |
| Payments | Razorpay (test mode) |
| Mobile apps (later) | React Native (Expo) |

## Repository structure

| Folder | Contents |
| --- | --- |
| [`apps/web`](apps/web) | Website, booking flow and student dashboard |
| [`apps/api`](apps/api) | Backend API |
| [`config`](config) | Prices, rules, contact info and feature flags |
| [`infra`](infra) | Local services and deployment |
| [`docs`](docs) | Architecture, security and decisions |

## Phase 0 roadmap

- [x] 0.1 Repository structure, Git rules, README
- [ ] 0.2 Business config file
- [ ] 0.3 Local PostgreSQL and Redis
- [ ] 0.4 Backend skeleton
- [ ] 0.5 Database foundation
- [ ] 0.6 Security foundation
- [ ] 0.7 Website skeleton and design tokens
- [ ] 0.8 Shared UI components
- [ ] 0.9 CI pipeline and security scans
- [ ] 0.10 Staging deployment

## Working rules

1. `main` is changed only through pull requests.
2. Branches are named `phase-<n>/<part>-<short-name>`, for example
   `phase-0/01-repo-foundation`.
3. Commit messages follow `type: summary`, using `feat`, `fix`, `docs`,
   `chore`, `refactor` or `test`.
4. Secrets never go into Git. Copy `.env.example` to `.env` and fill it in
   locally.
5. Prices, business rules, contact info and feature flags live in `config/`,
   never hardcoded in the apps.

## Documentation

- [Architecture](docs/architecture.md)
- [Security checklist](docs/security.md)
- [Decision log](docs/decisions.md)
- [Reporting a vulnerability](SECURITY.md)
