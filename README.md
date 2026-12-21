# Elite Cloak Room

Student luggage pick-up, storage and drop-off. Students hand over what they
don't want to carry home at the end of a semester; it is stored safely and
brought back when they return.

The service starts at LPU, Phagwara, and is designed to expand to more
campuses and cities.

> **Status:** Phase 0 (foundation). The website runs with a placeholder home
> page. The backend runs with a health check and its security rules.

## Tech stack

| Layer | Choice |
| --- | --- |
| Website | Next.js, TypeScript |
| Backend API | Java 21, Spring Boot 4.1, Spring Security |
| Database | PostgreSQL |
| Sessions and rate limits | Redis |
| Edge protection | Cloudflare |
| Payments | Razorpay (test mode) |
| Mobile apps (later) | React Native (Expo) |

## Repository structure

| Folder | Contents |
| --- | --- |
| [`web`](web) | Website, booking flow and student dashboard |
| [`backend`](backend) | Backend API |
| [`packages`](packages) | Code and settings shared between apps |
| [`packages/config`](packages/config) | Prices, rules, contact info and feature flags, with a checker |
| [`docs`](docs) | Architecture, security and decisions |

## Getting started

### Website

You need Node.js 22.22.2 or newer. From the repository root:

```bash
npm ci
npm run dev
```

The website opens on <http://localhost:3000>. Before sharing changes, run:

```bash
npm run check:config
npm run lint
npm run typecheck
npm test
npm run build
```

To change a price, a rule or a contact detail, see
[`packages/config/README.md`](packages/config/README.md). More about the website
is in [`web/README.md`](web/README.md).

### Backend

You need Java 21. Maven is downloaded for you.

Linux and macOS:

```bash
cd backend
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Windows (PowerShell):

```powershell
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The API answers on <http://localhost:8080/api/v1/health>, and its documentation
is on <http://localhost:8080/api/docs>. Before sharing changes, run
`./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`). More is in
[`backend/README.md`](backend/README.md).

## Phase 0 roadmap

- [x] 0.1 Repo setup
- [x] 0.2 Next.js app setup
- [x] 0.3 Design tokens
- [x] 0.4 Shared components, part 1
- [x] 0.5 Shared components, part 2
- [x] 0.6 Component sheet page (review point)
- [x] 0.7 Settings file
- [x] 0.8 Backend skeleton
- [ ] 0.9 Docker for local PostgreSQL and Redis
- [ ] 0.10 Pipeline (review point)

## Working rules

1. `main` holds approved work and is changed only through pull requests from
   `develop`.
2. `develop` collects finished parts. Each part is built on its own branch,
   named `phase-<n>/<part>-<short-name>`, and joins `develop` after review.
3. Commit messages follow `type: summary`, using `feat`, `fix`, `docs`,
   `chore`, `refactor` or `test`.
4. Secrets never go into Git. Copy `.env.example` to `.env` and fill it in
   locally.
5. Prices, business rules, contact info and feature flags live in
   `packages/config`, never hardcoded in the apps.

## Documentation

- [Architecture](docs/architecture.md)
- [Security checklist](docs/security.md)
- [Decision log](docs/decisions.md)
- [Reporting a vulnerability](SECURITY.md)
