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

The same two images run everywhere; only settings differ ([deployment contract](deployment-contract.md),
[deploy/README.md](../deploy/README.md)). Staging runs on one of these at a time:

| Part | Oracle VM ([deploying staging](deploy-staging.md)) | Render, free ([deploying on Render](deploy-render.md)) |
| --- | --- | --- |
| Website and API | Oracle Cloud Always Free VM (Ampere, arm64), in Docker behind Caddy | Two free web services (Docker, amd64), Singapore |
| One origin for the browser | Caddy sends `/api/` to the API | The website forwards `/api/` to the API (`API_UPSTREAM_URL`) |
| Redis | A container on the VM | Render Key Value (Valkey), private network |
| PostgreSQL | Neon | Render Postgres (expires after 30 days) |
| HTTPS | Caddy with Let's Encrypt, on the VM | Render |
| DNS and protection | `sslip.io` | `onrender.com` |

Production gets a domain of our own and Cloudflare. On both staging setups only one address is
reachable by the browser, the website's, and the API gets exactly that origin in `WEB_ORIGIN`.
Cloudflare comes with production. On a developer's computer,
PostgreSQL and Redis run in Docker, with the same PostgreSQL major version as Neon:
see [local services](local-services.md). The API uses PostgreSQL since part 2.0 and Redis since
part 2.2.

## Data

Built in part 2.0. PostgreSQL holds everything that must last. Redis holds what is
short-lived: OTP codes and rate limits (part 2.2). An OTP code is never written to
PostgreSQL, and Redis has only its hash.

```mermaid
erDiagram
    users ||--o{ sessions : "has, deleted with the user"
    users |o--o{ audit_events : "concerns, kept when the user is deleted"
    sessions |o--o| sessions : "replaced_by"
    users ||--o{ addresses : "saves, deleted with the user"
    users ||--o{ bookings : "owns, blocks deleting the user"
    bookings ||--o{ booking_items : "stores, deleted with the booking"
    bookings ||--o{ booking_price_lines : "is priced by, deleted with the booking"
    bookings ||--o{ visits : "has a pick-up and a return, deleted with the booking"
    addresses |o--o{ visits : "copied into, link cleared if deleted"
    bookings ||--o{ payments : "is paid by, blocks deleting the booking"
    bookings ||--o{ booking_status_events : "has a timeline, deleted with the booking"
    visits ||--o| visit_handover_codes : "has a handover code, deleted with the visit"
    bookings ||--o{ booking_charges : "gets extra charges, blocks deleting the booking"
    booking_charges ||--o{ booking_charge_lines : "is priced by, deleted with the charge"
    booking_charges |o--o{ payments : "is paid by (same booking), blocks deleting the charge"
    users ||--o{ support_issues : "raises, blocks deleting the user"
    bookings |o--o{ support_issues : "concerns (same user), blocks deleting the booking"
    payments ||--o| receipts : "gets one receipt, blocks deleting the payment"
    receipts ||--o{ receipt_lines : "shows, never changed"
```

Since part 3.0 (`V3`) the database also holds bookings. `visit_slot_counters` (reserved visits per
kind, date and time slot) and `payment_webhook_events` (Razorpay webhooks already handled) stand
alone, without foreign keys.

| Table | One row per | Notes |
| --- | --- | --- |
| `users` | person who can log in | Phone in E.164, unique. Email optional, unique without regard to case. Password hash optional, for accounts that log in with an OTP only. `role` is `STUDENT`, `STAFF` or `ADMIN`; `status` is `ACTIVE`, `LOCKED` or `DISABLED`. Since part 2.3 (`V2`): `terms_accepted_at` (the agreement to the terms at sign-up) and `whatsapp_updates` (booking updates on WhatsApp, off by default) |
| `sessions` | refresh token | Only the SHA-256 hash of the token. Rotation keeps the `family_id` and sets `replaced_by`, so a reused token can end the whole family |
| `audit_events` | thing that happened to an account | Never changed after it is written. `detail` is a small JSON object and never holds passwords, OTP codes or tokens. Since part 3.0 also booking, payment and address events (`BOOKING_*`, `PAYMENT_*`, `WEBHOOK_REJECTED`, `ADDRESS_*`) |
| `addresses` | address a student saved (D15) | `kind` `HOSTEL` (hostel or block, room) or `HOME`/`OTHER` (house, street, city, state, 6-digit PIN code); the landmark is optional. `location_id` is an id of `locations` in settings.json. At most one default per user (partial unique index). Archived (`archived_at`), never deleted by the API |
| `bookings` | booking | `reference` is the public Booking ID, `ECR-` and 8 random Crockford base32 characters. `status` follows `BookingStatus`. `plan` is `BASIC`; `GROUP` and `CUSTOM` are allowed for Phase 3b. Price snapshot: `subtotal_paise − discount_paise = total_paise` (checked), `settings_version` (SHA-256 of the settings used) and `quote_expires_at`. `version` for optimistic locking. The user cannot be deleted while it has bookings |
| `booking_items` | item of a booking | `item_id` from settings.json, `quantity` 1–20, `source` `PLAN_INCLUDED` (price 0) or `ADD_ON` with the unit price of that moment |
| `booking_price_lines` | line of the price breakdown (C5, D16) | `kind`, `label`, `quantity`, `unit_paise`, `amount_paise = unit_paise × quantity`; only discounts are negative, and they always are |
| `visits` | pick-up or return | At most one of each per booking; no return while the student chose "Decide later". `visit_date` in Asia/Kolkata, `slot_id` from settings.json, and a copy of the address text, so the history never changes |
| `visit_slot_counters` | kind, date and time slot | `reserved` ≥ 0, changed only in single statements: `... WHERE reserved < :capacity` reserves, `... WHERE reserved > 0` releases. The capacity is `visits.slotCapacity` |
| `payments` | Razorpay order | Unique `provider_order_id` (`order_...`) and `provider_payment_id` (`pay_...`), amount, status, the kind of method for the invoice, refunded amount. Never card numbers, UPI ids or raw Razorpay answers. A booking with a payment cannot be deleted |
| `payment_webhook_events` | verified Razorpay webhook | Unique per event id, so a repeated webhook is handled once. Only the SHA-256 of the body, never the body |

Since part 4.0 (`V4`) the database also holds what the student dashboard (D1–D18) needs.
`receipt_counters` (the last receipt number of each financial year) stands alone.

| Table | One row per | Notes |
| --- | --- | --- |
| `booking_status_events` | change of a booking's status (D2 timeline) | `from_status` (NULL only for the first event, once per booking), `to_status`, `actor` (`STUDENT`, `SYSTEM`, `STAFF`, `WEBHOOK`), a short `note` without personal data (no run of 9 digits), `occurred_at`. The allowed changes are a `CHECK`, the same table as `BookingStatus`. Written only by `BookingRepository.save`, in the booking's transaction; a deferred constraint trigger on `bookings` refuses a commit whose status has no matching event. Never changed (trigger). Bookings older than `V4` got one event for their status then |
| `visit_handover_codes` | handover code of a visit (D2) | The 6-digit code the student shows at pick-up and return. Only `code_hash` (HMAC-SHA256, 32 bytes) and `code_ciphertext` (AES-256-GCM, 22 bytes, with its 12-byte `code_nonce`), never the code. `failed_attempts` 0–10, `locked_until`, `verified_at` (used once). A table of its own, so wrong tries never change the visit's `version` |
| `booking_charges` | extra money on a paid booking | `kind` `EXTEND_STORAGE` (D4) or `RETURN_CHANGE` (D3, with `return_date` and `return_slot_id`), `status` `PENDING_PAYMENT` → `PAID` / `CANCELLED` / `EXPIRED`, `extra_weeks` ≥ 1, `amount_paise` > 0, `quote_expires_at`, `settings_version`, `paid_at` exactly when PAID. At most one `PENDING_PAYMENT` per booking (partial unique index) |
| `booking_charge_lines` | line of a charge's price | Like `booking_price_lines`, but only `EXTRA_WEEKS`, `SHORT_NOTICE_FEE`, `SAME_DAY_FEE` and never negative |
| `payments.charge_id` | | NULL: the payment of the booking itself. Otherwise the charge it pays; the foreign key `(charge_id, booking_id)` → `booking_charges (id, booking_id)` makes sure it is a charge of the same booking |
| `users` (since `V4`) | | The D7 toggles next to `whatsapp_updates`: `email_receipts` (on by default), `sms_reminders` and `offers_and_referrals` (off), and `preferences_updated_at` |
| `support_issues` | problem a student raised (D13) | `reference` `ISS-` and 8 random Crockford base32 characters, `category` `DAMAGED_ITEM`, `MISSING_ITEM`, `WRONG_ITEM` or `OTHER`, optional booking and `item_id`, `subject` (≤ 120), `message` (≤ 2000, line breaks allowed), `status` `OPEN`, `IN_PROGRESS`, `RESOLVED`, `CLOSED` with `resolved_at` exactly when settled. The foreign key `(booking_id, user_id)` → `bookings (id, user_id)` keeps the booking the student's own. No photos yet |
| `receipt_counters` | Indian financial year | `financial_year` such as `2026-27` (April–March), `last_number`; changed only by one `INSERT … ON CONFLICT DO UPDATE … RETURNING` in the receipt's transaction |
| `receipts` | captured payment (D10, D16) | A payment receipt, not a GST tax invoice. `number` `RCPT-2026-27-000001` = `financial_year` + `sequence` (checked), unique; one per payment. A frozen copy of what it shows: Booking ID, payer's name, storage period, subtotal, discount, amount, method, paid at. No phone, email, address, card or UPI id. Never changed or deleted (trigger) |
| `receipt_lines` | line of a receipt | Frozen copy of the price lines (label, quantity, rate, amount); never changed |

- **Flyway owns the tables.** The migrations are in
  [`backend/src/main/resources/db/migration`](../backend/src/main/resources/db/migration) and
  run when the API starts. Hibernate only checks that the Java classes match
  (`ddl-auto: validate`). A migration that is on `develop` is never changed; a change is a new
  file.
- **The database checks the rules that matter for security,** such as the phone format, a
  password hash that looks like Argon2id or BCrypt, and the lists of roles, statuses and event
  types, with `CHECK` constraints. A bug in the code cannot store a bad value. The lists are
  also Java enums, and a test fails when the two differ.
- **IDs are random UUIDs** made by the API (`UUID.randomUUID()`), so nobody can guess the ID of
  another account or session. Only `audit_events` uses a counting number, because it never
  leaves the server.
- **Times are `timestamptz`, in UTC.** The API sets them from one `Clock` bean, so tests can fix
  the time.
- **Spring Data JPA with Hibernate**, without open session in view: a request holds a database
  connection only inside a service method.
- **The Java code is split by feature:** `user` (accounts), `auth` (sessions, refresh and
  logout), `security` (access tokens, passwords, who may call what), `audit` (the audit log,
  with `AuditLog` to write it), `signup` (sign-up), `account` (changing and resetting a password),
  and since part 3.0 `address` (saved addresses), `booking` (bookings, items, price lines, visits,
  slot counters, `BookingStatus`, `BookingReferences`), `payment` (payments and webhook events)
  and, since part 3.2, `availability` (dates and time slots). Since part 4.0 `booking` also has the
  timeline (`BookingStatusEvent`), handover codes (`HandoverCodes`) and charges (`BookingCharge`);
  `support` has support issues and `receipt` has receipts.
- **Reads for a student take the owner.** The booking, address and payment repositories have no
  `findById`: a student's read is `findByIdAndUserId`, `findByReferenceAndUserId` or
  `...ForOwner(bookingId, userId)`, so a booking of someone else looks like one that does not
  exist. Reads without an owner are named `...ForSystem...` and are for the server itself, such as
  the Razorpay webhook.
- **Money and snapshots.** A booking keeps the price worked out when it was priced, line by line,
  and each visit keeps a copy of its address. A later change of settings.json or of a saved address
  never changes a booking.

### The dashboard tables (part 4.0)

- **A status never changes without its event.** `Booking.moveTo` and `Booking.cancel` (and the
  constructor, for the first event) record a `BookingStatusEvent` on the entity;
  `BookingRepository.save` (a repository fragment, `BookingSavingImpl`) stores the booking and then
  those events in the same transaction. If code changes a status and forgets `save`, the deferred
  trigger `bookings_status_event_check` fails the commit, so the mistake shows in the first test.
- **Handover codes** are made, shown and checked only by `HandoverCodes`: made the first time the
  owner opens a paid visit, shown again by decrypting the stored copy, replaced on request,
  checked by staff with 5 wrong tries locking it for 15 minutes and 10 ending it.
- **Charges** (part 4.2) change the booking only once paid. A charge's payment is a normal
  `payments` row with `charge_id`; the webhook tells the two kinds apart by that column.
- **Receipts** are issued by `Receipts.issueFor(paymentId)`, idempotent under the payment's row
  lock; the number is taken last, in the same transaction, so a failure or a retry leaves no gap.

### Time slots (part 3.2)

Which dates and slots may be booked is worked out by `VisitCalendar` from settings.json
(`visits`, `storage`, `features.sameDay`) and `app.booking` in application.yaml, in Asia/Kolkata.
Whether a place is left comes from `visit_slot_counters`. The website reads both from
`GET /api/v1/availability`, which shows places only as `AVAILABLE`, `FEW_LEFT` or `FULL`.

A visit holds one place in its counter while its booking holds slots; the booking API (part 3.3,
`BookingService` and the expiry job `BookingExpiry`) changes the counter only through
`SlotReservations`, in the transaction that saves the booking. See
[Bookings API](../backend/README.md#bookings-api-part-33):

```mermaid
stateDiagram-v2
    [*] --> NotHeld: DRAFT (date and slot chosen, nothing reserved)
    NotHeld --> Held: priced, DRAFT → AWAITING_PAYMENT (reserve, or refuse when FULL)
    Held --> NotHeld: changed (→ DRAFT), price expired + grace (→ DRAFT), CANCELLED (release)
    Held --> Held: CONFIRMED, PICKED_UP, IN_STORAGE, OUT_FOR_DELIVERY (keep); new date or slot (move)
    Held --> Done: visit DONE, MISSED or CANCELLED (the counter of a past slot stays as history)
    Done --> [*]
```

- **The counter equals the number of visits holding a place.** `SlotReservations.sync(before,
  after)` takes the place held before and after a change (`heldBy(status, visit)`) and reserves,
  moves, releases or does nothing. A retried request changes nothing; a parallel copy fails the
  booking's `@Version` check and its counter change rolls back with it.
- **A move takes the new place before it gives back the old one,** in one transaction, so a
  student never loses a slot to a full one.
- **"Decide later"** is a booking without a return visit; the return is reserved when it is added.

### Redis

Every key starts with `ecr:` (`app.redis.key-prefix`). Nothing in Redis must last: losing it ends
the codes that were sent and starts the limits again.

| Key | Type | Holds | Expires |
| --- | --- | --- | --- |
| `ecr:otp:code:<slot>` | hash | `mac`: HMAC of the code; `tries`: tries so far | 5 minutes after sending |
| `ecr:otp:cooldown:<slot>` | text | `1` while a new code must wait | 30 seconds |
| `ecr:rl:<bucket>:<window ms>:<subject>` | sorted set | one random ID per allowed call, scored by its time | after the window |
| `ecr:ticket:<SHA-256 of the ticket>` | text | HMAC of the purpose and the phone, then the phone encrypted with a key derived from the ticket: a phone verified for sign-up (part 2.3) or a new password (part 2.5, 10 minutes), used once | 15 minutes after the code was checked |

`<slot>` is an HMAC of the purpose and the phone, and `<subject>` an HMAC of the phone or the
address: no key holds a phone number or an IP address. The buckets so far are `otp-ip-hour`,
`otp-phone-hour`, `otp-phone-day`, `otp-verify-ip-hour`, and for sign-up `sign-up-code-ip-hour`,
`sign-up-code-phone-hour` and `sign-up-complete-ip-hour`.

### Sign-up

Part 2.3. Three steps, four addresses under `/api/v1/auth/sign-up` (`signup` package):

```mermaid
sequenceDiagram
    participant W as Website
    participant A as API
    participant R as Redis
    participant P as PostgreSQL
    W->>A: start (name, phone, email)
    A->>P: does the phone have an account?
    A->>R: limits, cooldown, code hash (only for a new number)
    A-->>W: 202, the same either way
    W->>A: verify (phone, code)
    A->>R: check the code, store the hash of a ticket
    A-->>W: ticket
    W->>A: complete (ticket, details, password)
    A->>R: use the ticket up
    A->>P: user, audit rows, session
    A-->>W: access token and refresh cookie
```

Nothing about the person is stored before the phone is verified: the details of step 1 come again
with step 3. See [Sign-up today](security.md#sign-up-today).


### Login on the website

Part 2.6. The website calls the API from the browser (`web/src/lib/api`). The access token stays in
the memory of the page; the refresh token stays in the API's `HttpOnly` cookie, which scripts cannot
read:

```mermaid
sequenceDiagram
    participant B as Browser (website)
    participant A as API
    B->>A: login or finished sign-up
    A-->>B: access token (kept in memory) and refresh cookie
    B->>A: GET /api/v1/me with Authorization: Bearer
    Note over B: reload: the token in memory is gone
    B->>A: POST /api/v1/auth/refresh with the cookie
    A-->>B: new access token and new cookie
    Note over B: a call gets 401: one shared refresh, then the call again once
```

Details and rules: [Login on the website today](security.md#login-on-the-website-today) and
[web/README.md](../web/README.md#login-and-the-api).
