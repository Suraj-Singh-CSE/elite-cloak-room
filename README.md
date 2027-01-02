# Elite Cloak Room

[![CI](https://github.com/Suraj-Singh-CSE/elite-cloak-room/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Suraj-Singh-CSE/elite-cloak-room/actions/workflows/ci.yml?query=branch%3Amain)
[![Security](https://github.com/Suraj-Singh-CSE/elite-cloak-room/actions/workflows/security.yml/badge.svg?branch=main)](https://github.com/Suraj-Singh-CSE/elite-cloak-room/actions/workflows/security.yml?query=branch%3Amain)

Student luggage pick-up, storage and drop-off. Students hand over what they
don't want to carry home at the end of a semester; it is stored safely and
brought back when they return.

The service starts at LPU, Phagwara, and is designed to expand to more
campuses and cities.

> **Status:** Phase 3 done. Phase 1 gave the public website with a strict Content Security Policy;
> Phase 2 login and security (sign-up with a phone code, password and OTP login, rotating refresh
> tokens in a secure cookie, changing and resetting a password). Phase 3 added booking and payment
> for the Basic plan: the five-step booking flow, prices worked out on the server only, dates and
> time slots with places that cannot be oversold, and Razorpay in test mode with a booking confirmed
> only by its signed webhook. Both the login system and the booking and payment system were attacked
> and the attacks kept as tests ([Attack scenarios](docs/security.md#attack-scenarios),
> [Booking and payment attack scenarios](docs/security.md#booking-and-payment-attack-scenarios)).
> The backend needs PostgreSQL, Redis and `JWT_SECRET` to start.

## Tech stack

| Layer | Choice |
| --- | --- |
| Website | Next.js, TypeScript |
| Backend API | Java 21, Spring Boot 4.1, Spring Security |
| Database | PostgreSQL 19 |
| Sessions and rate limits | Redis 8 |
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
| [`docs`](docs) | Architecture, security, pipeline, local services and decisions |
| [`scripts`](scripts) | Checks for the local services |
| [`deploy`](deploy) | The files of each platform: `staging` (Oracle VM) and `render` |

## Getting started

### Website

You need Node.js 22.22.2 or newer. The pipeline uses the version in
[`.nvmrc`](.nvmrc). From the repository root:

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

You need Java 21. Maven is downloaded for you. The backend also needs PostgreSQL:
start it as described [below](#postgresql-and-redis), and export `POSTGRES_PASSWORD` from
your `.env` first.

Linux and macOS:

```bash
set -a; . ./.env; set +a
cd backend
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Windows (PowerShell):

```powershell
$env:POSTGRES_PASSWORD = "the password from .env"
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

The API answers on <http://localhost:8080/api/v1/health>, and its documentation
is on <http://localhost:8080/api/docs>. Before sharing changes, run
`./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`). Its tests start their own
PostgreSQL in Docker; without Docker, see
[database tests](docs/local-services.md#database-tests). More is in
[`backend/README.md`](backend/README.md).

### PostgreSQL and Redis

The backend needs PostgreSQL (see
[the backend and PostgreSQL](docs/local-services.md#the-backend-and-postgresql)). The
website runs without either. You need Docker with Compose:

- **Windows and macOS:** install
  [Docker Desktop](https://docs.docker.com/desktop/) and open it. On Windows, keep
  the WSL 2 option that the installer suggests.
- **Linux:** install [Docker Engine](https://docs.docker.com/engine/install/) with
  the Compose plugin.

1. Copy the example file, unless you already have a `.env`:

   Linux and macOS: `cp .env.example .env`

   Windows (PowerShell): `Copy-Item .env.example .env`

2. In `.env`, set `POSTGRES_PASSWORD` and `REDIS_PASSWORD`. The file has a command
   that makes a random password. Nothing starts without them.
3. Start both and check them:

   ```bash
   npm run services:start
   npm run services:check
   ```

`npm run services:stop` stops them and keeps the data. More commands, problems and
updates are in [`docs/local-services.md`](docs/local-services.md).

## Pipeline

GitHub runs these checks on every pull request, and on `main` and `develop` after
every change:

| Check | What it covers |
| --- | --- |
| Website | Settings file, lint, types, tests and build |
| Backend | Build, tests against PostgreSQL, and format |
| Local services | PostgreSQL and Redis start, and refuse wrong passwords |
| Code scan | Unsafe code in the website, the backend and the pipeline |
| Library scan | Known vulnerabilities in npm and Java libraries |
| Secret scan | Passwords and keys in any commit |
| Staging files, Image (api), Image (web), Render Blueprint | The staging scripts, compose file and Caddyfile, both container images, and the Render Blueprint (not required) |

The three scans also run every Monday. What to do when a check fails is in
[`docs/pipeline.md`](docs/pipeline.md).

## Phase 0 roadmap

- [x] 0.1 Repo setup
- [x] 0.2 Next.js app setup
- [x] 0.3 Design tokens
- [x] 0.4 Shared components, part 1
- [x] 0.5 Shared components, part 2
- [x] 0.6 Component sheet page (review point)
- [x] 0.7 Settings file
- [x] 0.8 Backend skeleton
- [x] 0.9 Docker for local PostgreSQL and Redis
- [x] 0.10 Pipeline (review point)

## Phase 1 roadmap

- [x] 1.0 Fix scan
- [x] 1.1 Shared sections
- [x] 1.2 Landing page
- [x] 1.3 Pricing
- [x] 1.4 How it works
- [x] 1.5 About
- [x] 1.6 Contact & support
- [x] 1.7 Policies
- [x] 1.8 404 page
- [x] 1.9 Final pass: sitemap, robots.txt, link previews, preloading, Content Security Policy,
  accessibility and Lighthouse checks

## Phase 2 roadmap

- [x] 2.0 Database base: tables for accounts, sessions and the audit log
- [x] 2.1 Security core: Argon2id password hashing, 15-minute access tokens, rotating refresh
  tokens with reuse detection, secure cookie, CSRF protection (issue #3). The rate limits per IP
  and per phone came with 2.2
- [x] 2.2 OTP service: 6-digit codes stored hashed in Redis, 5-minute expiry, 5 tries, resend
  cooldown, SMS provider slot; Redis setup and the rate limiter
- [x] 2.3 Sign-up API (3 steps: details → verify phone → finish), without revealing which
  numbers have an account
- [x] 2.4 Login API (password, OTP, refresh, log out this device / all devices, who am I), with the
  cool-down after 5 wrong passwords (the account lock, moved here from 2.5)
- [x] 2.5 Account API: forgot password in 3 steps that do not reveal whether an account exists,
  change password (logs out the other devices); a reset also ends the lock after wrong passwords
- [x] 2.6 Website login plumbing (API client, login state, protected pages, logged-in navbar,
  continue booking after login)
- [x] 2.7 Sign-up screens (B1 steps 1–3, B7 welcome, B5 states), kept out of search engines
- [x] 2.8 Login and forgot-password screens (B2, B4, D17 change password, D18 log out)
- [x] 2.9 Security check and finish: the login system attacked end to end (OTP and password
  guessing, account enumeration, stolen tokens, CSRF, token tampering, secrets, extra fields), one
  leak fixed, the attacks kept as tests

## Phase 3 roadmap

Booking and payment, for the Basic plan. Group and Custom plans: Phase 3b.

- [x] 3.0 Booking database: addresses, bookings with a random public Booking ID and a price
  snapshot, items, price lines, visits with a copy of the address, time-slot counters, payments and
  the webhook log; every student read takes the owner; `visits.slotCapacity` in the settings
- [x] 3.1 Pricing engine: every amount worked out on the server from the student's choices and
  settings.json, stored in one transaction with the settings version and a 30-minute expiry;
  shared test vectors keep the pricing page's estimate in line
- [x] 3.2 Dates and slots: which pick-up and return dates and time slots can be booked (Indian
  dates, notice rules, horizon, closed days, 2-hour lead time), places left as Available / Few left
  / Full from `GET /api/v1/availability`, and `SlotReservations` for the booking API
- [x] 3.3 Booking API: drafts, changes, the price on the server and the places held in one step
  (the only way to AWAITING_PAYMENT), cancelling before payment, saved addresses, every request
  checked against its owner, and a job that moves unpaid prices back to DRAFT after a 15-minute
  grace and expires old drafts; see [backend](backend/README.md#bookings-api-part-33)
- [x] 3.4 Payments (Razorpay test mode): orders for the server's total, the checkout's answer
  checked but never trusted, the signed webhook as the only confirmation, refunds for late or
  wrong payments; see [payments](docs/payments.md)
- [x] 3.5 Booking flow shell + steps 1–2: `/book` resumes or starts a draft, the booking's id in
  the address, the step registry for steps 3–5, the summary with an estimate until the server's
  price, the plan and the items and add-ons; see [the booking flow](web/README.md#booking-flow)
- [x] 3.6 Steps 3–4: the pick-up address (saved addresses, the D15 pop-up to add or edit one), the
  month calendars of the availability API with their day states and the time slots, the storage
  period, "Decide later" with extra weeks or a return date with its extra weeks, the drop-off
  address; see [steps 3 and 4](web/README.md#step-3-and-step-4)
- [x] 3.7 Step 5 + confirmation: review with Edit, the server's price lines with a countdown, the
  terms, Razorpay's checkout (loaded on step 5 only, allowed in the CSP), "Confirming your payment…"
  until the API reads the booking as CONFIRMED (only the signed webhook confirms), the failed,
  cancelled and unavailable states, and C6 at `/book/<id>/confirmed`; see
  [step 5](web/README.md#step-5--review--pay)
- [x] 3.8 Security check and finish: the booking and payment system attacked like a tester
  (ownership, price tampering, forged and replayed payments, races, slot capacity, input, secrets,
  rate limits), one finding fixed (numbers sent as text or with decimals were rounded), the attacks
  kept as tests, a full pass in Chrome; see
  [Booking and payment attack scenarios](docs/security.md#booking-and-payment-attack-scenarios)

## Phase 4 roadmap

The student dashboard (D1–D10, D13–D18).

- [x] 4.0 Dashboard database: the booking timeline (every status change with its actor, enforced by
  the database), handover codes for pick-up and drop-off (hashed and encrypted, never in plain
  text, 5 tries then a lock), extra charges with their payments, notification preferences, support
  issues and payment receipts numbered without gaps per financial year; see
  [the dashboard tables](docs/architecture.md#the-dashboard-tables-part-40)
- [ ] 4.1 Dashboard API
- [ ] 4.2 Return + extend storage (with their extra payments)
- [ ] 4.3 Profile API
- [ ] 4.4 Support + receipts API
- [ ] 4.5 Dashboard shell + home
- [ ] 4.6 Booking screens
- [ ] 4.7 Account screens
- [ ] 4.8 Security check and finish

Later: D12 cancel after payment (client rules), D6 refer & earn, D11 notifications (Phase 5), real
item photos (Staff app).

## Staging

A staging copy with a public HTTPS address and Razorpay in test mode, in one of two places. Both use
the same images and the same settings ([deployment contract](docs/deployment-contract.md)); how to
move between them is in [deploy/README.md](deploy/README.md).

- **Oracle Cloud Always Free VM:** Caddy, the website, the API and Redis in Docker, and Neon for
  PostgreSQL. Deployed by hand with the **Deploy staging** workflow:
  [docs/deploy-staging.md](docs/deploy-staging.md).
- **Render, free plan** (while Oracle has no free capacity): the website, the API, a Key Value and
  Postgres, from the Blueprint [`deploy/render/render.yaml`](deploy/render/render.yaml). Deployed by
  hand in Render's Dashboard: [docs/deploy-render.md](docs/deploy-render.md). The services sleep
  after 15 minutes and the free database expires after 30 days.

## What's next

- **Phase 3b: Group and Custom plans,** once the client confirms their rules (what happens when a
  roommate has not joined when the hold ends; whether an extra item costs the same as in the Custom
  plan; see `unconfirmed` in `packages/config/settings.json`).
- **Phase 4: the student dashboard,** see the [Phase 4 roadmap](#phase-4-roadmap).

The open items of the [security checklist](docs/security.md) that wait for them are noted there.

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
- [Payments with Razorpay (test mode)](docs/payments.md)
- [Pipeline](docs/pipeline.md)
- [Deployment contract: the settings of every platform](docs/deployment-contract.md)
- [Deploying the staging server (Oracle VM)](docs/deploy-staging.md)
- [Deploying staging on Render (free)](docs/deploy-render.md)
- [Moving between platforms](deploy/README.md)
- [PostgreSQL and Redis on your own computer](docs/local-services.md)
- [Decision log](docs/decisions.md)
- [Reporting a vulnerability](SECURITY.md)
