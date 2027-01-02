# Security checklist

Taken from the "04 · Tech & Security" design board. An item is ticked only
when it is built and tested for the whole product. A note says what exists so
far.

**Where Phase 2 leaves it:** Phase 2 (login and security) fully delivers the cool-down after 5
attempts, the 5-minute OTP expiry, Argon2 password hashes, 15-minute access tokens, rotating refresh
tokens with reuse detection, secure cookies on the web and CSRF protection (issue #3). The Content
Security Policy and the scans were ticked before. Everything else stays open: rate limits and
request timeouts until the proxy and the booking addresses exist, HTTPS and Cloudflare with the
server (Phase 6), the phone apps, bookings and payments, the admin panel, secrets on servers and
backups. [Attack scenarios](#attack-scenarios) lists what part 2.9 attacked, and
[Known limits after Phase 2](#known-limits-after-phase-2) what is accepted for now.

**Where Phase 3 leaves it:** Phase 3 (booking and payment, Basic plan) fully delivers ownership
checks on every request, random internal IDs, totals worked out only on the server, bookings
confirmed only by Razorpay's signed webhook and parameterised queries for all code. Part 3.8
attacked the whole booking and payment system and keeps the attacks as tests
([Booking and payment attack scenarios](#booking-and-payment-attack-scenarios)); what is accepted for
now is in [Known limits after Phase 3](#known-limits-after-phase-3).

## The API today

Built in part 0.8. The tests in `backend` cover all of it except the 10 seconds
and `X-Forwarded-*`, which were tried by hand:

- Every address except the health check, refresh, logout, the four sign-up addresses, the three
  login addresses, the three "Forgot password" addresses and Razorpay's webhook (part 3.4, signed
  instead, see [Payments today](#payments-today)) answers 401 without a valid access
  token (since part 2.1, see [Login today](#login-today); sign-up since part 2.3, see
  [Sign-up today](#sign-up-today); login since part 2.4, see
  [The login addresses today](#the-login-addresses-today); "Forgot password" since part 2.5).
  There is no default user.
- Errors never contain exception messages, class names or parts of the request.
  They have a random request ID, which is also in the log. An ID sent by the
  client is ignored.
- Scripts on other websites are refused, except on the exact addresses in
  `WEB_ORIGIN`.
- Every answer forbids framing, content sniffing, caching, referrers and, with a
  Content Security Policy, loading anything. HSTS is on outside the `dev` profile.
- A request body can be 64 KB and the headers 8 KB. A connection that sends
  nothing is closed after 10 seconds.
- The API documentation is open only in the `dev` profile.
- `X-Forwarded-*` headers are ignored, because anyone can send them.
- Numbers and yes/no values in a request body must be sent as JSON numbers and booleans: `1.5`,
  `1e1`, `"2"` or `"true"` for a whole number or a boolean answer 400 (`StrictJsonInput`, since part
  3.8; before, Jackson rounded them).

### CSRF

Spring's CSRF tokens are off. They protect logins that the browser sends by
itself. The access token is in the `Authorization` header, which another website
cannot make a browser send. The refresh token is in a cookie, which the browser
does send by itself, so since part 2.1 (issue #3) the addresses that read it or set it
are protected in four ways. Since part 2.4 this covers every address under
`/api/v1/auth`: refresh, logout, the four sign-up addresses (the last one sets the cookie), the
login addresses, "log out on all devices" and the "Forgot password" addresses of part 2.5, without a
rule for each.

1. The cookie is `HttpOnly`, `Secure`, `SameSite=Strict`, with
   `Path=/api/v1/auth`: it goes only to the addresses under that path, never to the
   rest of the API. See `RefreshCookie`.
2. Every request under `/api/v1/auth/**`, whatever its method, is refused with 403
   unless it has exactly one `Origin` header that is exactly one of
   `WEB_ORIGIN`. A request without `Origin` is refused too. See
   `OriginCheckFilter`. A login from another website therefore cannot set a cookie of the
   attacker's account in the visitor's browser (login CSRF).
3. CORS allows credentials only under `/api/v1/auth`, only for `POST`, and only
   for the exact addresses in `WEB_ORIGIN`. Every other address still allows no
   credentials. The website may read `Retry-After`, for its timers.
4. `AuthEndpointsTest`, `SignUpEndpointsTest`, `LoginEndpointsTest` and `ForgotPasswordTest`
   prove that requests from
   other websites, from the API's own address, with two `Origin` headers or without one are
   refused on every one of these addresses, and that they neither log in, send a code, make an
   account, rotate nor end a session. `AttackScenariosTest` (part 2.9) adds `null` and look-alike
   origins and preflights from other websites, for all of them in one place.

The three "Forgot password" addresses (part 2.5) read no cookie, but they are public and send
SMS, so the same rule under `/api/v1/auth/` covers them. Changing the password
(`/api/v1/account/password`) needs the access token in the `Authorization` header, which another
website cannot send.

A refused refresh never deletes the cookie: if another tab has just rotated the
token, that would delete its new one.

The code scan reports the switched-off tokens as `java/spring-disabled-csrf-protection`.
[Pipeline](pipeline.md#the-csrf-alert) says how to dismiss that alert, and when to
open it again.

### When the server is set up

- Only Cloudflare or our own proxy may reach the port of the API.
- Rate limits and logs need the address of the visitor. Trust forwarded headers
  only from the exact addresses of that proxy; never switch them on for everyone.
  `ClientIp` has a TODO for this: set it up once, with Tomcat's `RemoteIpValve` and the exact
  proxy addresses, and keep `ClientIp` reading `getRemoteAddr()`.
- HTTPS ends at the proxy. The proxy must redirect HTTP to HTTPS. HSTS covers
  only the address of the API, not its subdomains; decide that for the whole
  domain at the same time.
- Slow uploads must be limited at the proxy: the 10 seconds start again with
  every byte that arrives.

## Staging today

The staging server ([deploying staging](deploy-staging.md)): one Oracle Cloud VM with Caddy, the
website, the API and Redis in Docker, and Neon for PostgreSQL. It is for test data only. Nothing
below is tested on a real server by the pipeline; the pipeline checks the files (`Staging files`)
and builds and starts both images (`Image (api)`, `Image (web)`).

What it protects:

- **HTTPS only.** Caddy gets the certificate from Let's Encrypt, redirects HTTP to HTTPS (308) and
  sends HSTS for one day, without `includeSubDomains` or preload, because the address may change.
  TLS 1.2 and newer, Caddy's defaults.
- **One origin** (`https://<STAGING_HOST>/` and `/api/`): the refresh cookie stays `SameSite=Strict`
  and the Origin check of the API (`WEB_ORIGIN`) gets exactly that origin.
- **Only 22, 80 and 443 are open,** in Oracle's security list and in the VM's firewall. Only Caddy
  publishes ports; the website, the API and Redis are reachable from Caddy or the API only, on
  internal Docker networks. The website and Redis cannot reach the internet at all.
- **Containers:** read-only file systems, no Linux capabilities (Caddy only the one to open 80 and
  443), `no-new-privileges`, limits for memory, CPU and processes, their own users (the API `10001`,
  the website `node`, Redis `redis`; the official Caddy image runs as root without capabilities),
  images tagged by commit SHA.
- **SSH:** keys only, no root login, only `ubuntu` and `deploy`, no forwarding, fail2ban. GitHub
  connects with its own key (option `restrict`) and checks the VM's pinned host key
  (`StrictHostKeyChecking yes`, never `no`).
- **Secrets** live only in the GitHub Environment `staging` (used only by the workflow of `develop`
  and `main`) and in `/srv/ecr/.env` on the VM (mode 600, owner `deploy`). They are not in the
  images, the repository or the workflow's log; `write-env.sh` checks each value and refuses a line
  break or a quote. The registry token is the workflow's own, valid for one run, and is deleted from
  the VM after the pull.
- **Only reviewed code:** the workflow runs by hand only, never for pull requests, and deploys only
  a commit that is on `develop` or `main`.
- **`app.environment=staging`** (`Deployment`, checked before anything else): the `dev` profile is
  refused, live Razorpay keys are refused (also by `write-env.sh` and `RazorpayCredentials`), and
  `APP_STAGING_FEATURE_OVERRIDES` may switch on `onlinePayment` only, on staging only. Production
  refuses the overrides, the log OTP sender and the OTP test numbers
  ([below](#test-phone-numbers)).
- **Never indexed:** `X-Robots-Tag: noindex, nofollow` from Caddy and the website, `noindex,
  nofollow` on every page, `robots.txt` disallows everything. An optional password for the whole
  site (`STAGING_BASIC_AUTH_HASH`) leaves only the webhook, which has its signature, and the health
  check open.
- **The HTML is never cached:** Caddy caches nothing; every page has its own CSP nonce.

What it does not protect, accepted for staging:

- **The API sees every visitor with Caddy's address.** `ClientIp` still reads only the address of
  the connection and `X-Forwarded-*` stays ignored, so the limits per address (OTP, sign-up, login,
  webhook) count all visitors together, and the audit log has Caddy's address. Fine for a few
  testers; trusting Caddy's `X-Forwarded-For` (Tomcat's `RemoteIpValve` with Caddy's exact address)
  is Phase 6. The limits per phone and per user still work.
- **OTP codes are in the API's log,** because there is no SMS provider. Whoever can read the log on
  the VM can log in as anyone; the workflow never prints it. Production refuses this.
- **`deploy` is as powerful as root** (group `docker`). Its key is only in GitHub.
- **Redis without TLS** on the internal network `data`, by name (`APP_REDIS_PLAINTEXT_HOSTS=redis`);
  the traffic never leaves the VM. It still needs its password.
- **Neon with `sslmode=require`** encrypts, but does not check Neon's certificate. `verify-full` with
  the certificate of Neon's authority is the next step, with the database user of fewer rights
  (Phase 6). One database user runs the migrations and uses the tables.
- **SSH is open to the whole internet,** because GitHub's runners have many addresses. Keys only
  and fail2ban.
- **No Cloudflare, no protection against floods,** and `sslip.io`, a service of others, resolves the
  address. A domain of our own comes with production.
- **No backups** beyond what Neon's free plan keeps. Test data only.

## Staging on Render

The second staging setup ([deploying on Render](deploy-render.md)): the website, the API, a Key
Value and Postgres on Render's free plan, with the same images and settings as the Oracle VM
([deployment contract](deployment-contract.md)). Test data only. Everything of
[staging today](#staging-today) about `app.environment=staging`, test keys, `noindex` and the log
OTP sender holds here too. What differs:

What it protects:

- **One origin for the browser:** `https://ecr-staging-web.onrender.com`. `*.onrender.com` is on the
  Public Suffix List, so the API's own address is another *site*; the browser never uses it. The
  website forwards `/api/*` on the server (`API_UPSTREAM_URL`,
  [`api-upstream.ts`](../web/src/lib/api-upstream.ts)), with `Origin`, `Cookie` and the raw body,
  so the refresh cookie stays `SameSite=Strict` on the website's host and the Origin check of the
  API sees the website's origin. Only a fixed list of request headers is passed on; nothing is
  cached. `API_UPSTREAM_URL` must be https (no user or password in it), or the website does not
  start.
- **HTTPS by Render,** which redirects HTTP to HTTPS and ends TLS in front of both services. The
  website reaches the API over HTTPS as well: free web services cannot receive traffic from Render's
  private network.
- **Postgres has no public address:** an empty IP allow list, so only services of the same
  account and region reach it, over Render's private network, with TLS (`DATABASE_URL` gets
  `sslmode=require`; Render's internal certificates cannot be verified).
- **Redis is at Upstash, over the internet:** an account has one free Key Value only. The API
  reaches Upstash with TLS (`rediss://`) and a password, both of which it insists on; the URL is a
  Render secret (`sync: false`). Anyone with that URL could read the codes and limits, so it is
  never written anywhere else.
- **Secrets** are Render's environment variables: generated by Render (`JWT_SECRET`, `APP_PEPPER`,
  `RAZORPAY_WEBHOOK_SECRET`) or typed in once (`sync: false`), never in the repository or the
  images. The API's variables are also build arguments of its Docker build (Render passes them);
  `backend/Dockerfile` declares none, so none ends up in the image.
- **Only reviewed code:** the services deploy by hand from `develop` (`autoDeployTrigger: off`);
  Render's GitHub app needs read access to this repository only.

What it does not protect, accepted for staging:

- **The API sees every visitor with an address of Render's proxy,** never the visitor's: it reads
  only the address of the connection and ignores `X-Forwarded-For` (Render does not document that its
  proxy removes one a visitor sent, so it could hold any address). Requests through the website come
  from the website's outgoing address, through Render's proxy again. So all visitors share the
  limits per address (OTP, sign-up, login, webhook), and one visitor can use them up for everyone
  (10 sign-up codes an hour). The limits per phone and per user still work. Trusting a forwarded
  address needs a header that only Render sets, with Render's exact proxy addresses: Phase 6, with
  Cloudflare.
- **The API's own address is public** (`https://ecr-staging-api.onrender.com`): anyone can call it
  directly, with the same checks (Origin, tokens, rate limits) as through the website. Calls from a
  browser on another origin fail the Origin check and `SameSite=Strict`.
- **Redis traffic is not encrypted** on Render's private network; it stays inside Render's region,
  but it is a network Render runs for many customers, not one VM. It holds only OTP hashes, rate
  limits and tickets of minutes, behind a password.
- **Sleeping and cold starts:** a service that slept 15 minutes takes about a minute to wake and the
  API up to two more to start. During that time the website answers `/api/*` with 502 or 504, and a
  Razorpay webhook may time out; Razorpay sends it again later, and the booking stays "waiting for
  payment" until then.
- **Data expires:** the free Postgres stops 30 days after it was created and is deleted 14 days
  later, with no backup. Upstash's free database may keep data on disk; it only holds short-lived codes and limits. Test data only, by design.
- **No protection against floods** beyond Render's own; the free hours and bandwidth of the month can
  be used up by traffic, which suspends every free service until the next month.
- **OTP codes are in Render's log,** which everyone with access to the Render account can read.
- **Test phone numbers with the code `000000`** (`APP_OTP_TEST_NUMBERS`, [below](#test-phone-numbers)):
  anyone who knows them can log in to their accounts.

## Test phone numbers

So that testers need neither the log nor an SMS, a staging server may name up to 10 test phone
numbers in `APP_OTP_TEST_NUMBERS` (`app.otp.test-numbers`). The Render Blueprint names
`+919000000001` to `+919000000005`. For these numbers only
([`OtpTestNumbers`](../backend/src/main/java/com/elitecloakroom/api/otp/OtpTestNumbers.java)):

- **The code is always `000000`,** for every purpose (sign-up, login with a code, "Forgot
  password"). It is a constant in the code, not a setting. It is stored like any code, as its HMAC
  with `APP_PEPPER`, and **nothing is sent**: no SMS and no line with the code in the log.
- **Everything else is unchanged:** the same answers, the 30-second cooldown, the limits per phone
  and per address, the 5 tries, the 5-minute expiry, a code used once, and the same answers whether
  the number has an account or not (with the same minimum answer time). A sign-up for a test number
  that already has an account sends nothing and stores no code, as for any number.
- **Every other number** keeps its random code from `SecureRandom`.
- **Told apart in the audit log:** `OTP_SENT` and `OTP_FAILED` of a test number have
  `testNumber: true` in their detail (no new event type). A successful check is recorded by the step
  that follows (such as `SIGN_UP` or `LOGIN_SUCCEEDED`) for the test number's account.

Why this is acceptable on staging, and never in production:

- **Refused in production.** `Deployment` checks the setting before any bean is made: with
  `app.environment=production` and any test number, the API does not start, and the start-up report
  names the setting, not the numbers. Each entry must be an Indian mobile number (the report names
  the position), and more than 10 are refused, so a typo cannot widen the list unnoticed. When the
  list is not empty, one warning at start gives the count (never the numbers).
- **Anyone who knows a test number can log in to its account,** and the numbers are in this
  repository. So the accounts of test numbers hold test data only: no real name, address, payment or
  booking of a real customer. The limits of the OTP service still apply, so nobody can use the
  numbers to flood real phones: nothing is ever sent to them.
- **Nothing reaches a real phone.** A test number may belong to a real person, but nothing is ever
  sent to it, so its owner gets no message.

## The database today

Built in part 2.0: the tables that login will use, but no login yet. Tests against a real
PostgreSQL cover everything below. See [Data](architecture.md#data).

- **Only a hash of a refresh token is stored,** and the database refuses anything that is not
  32 bytes long. A copy of the database cannot be used to log in.
- **Passwords:** `users.password_hash` accepts only a value that starts like an Argon2id or
  BCrypt hash, with or without the `{id}` of Spring Security. A password that was not hashed
  cannot be stored by mistake. `PasswordHasher` makes such hashes since part 2.1.
- **OTP codes are not in PostgreSQL.** Only their hashes are in Redis, with an expiry (part 2.2).
- **Random IDs:** users and sessions have random UUIDs, so IDs cannot be guessed or counted.
- **Errors leave data out.** PostgreSQL puts the values of a refused row into its error; the
  driver is set to drop them (`logServerErrorDetail=false`), so phone numbers and hashes do not
  reach the log. `toString()` of an account or session shows only IDs.
- **The audit log** (`audit_events`) cannot be changed once written; a trigger refuses it. Only
  `user_id` is cleared when a user is deleted. `AuditLog` refuses detail keys that sound like a
  password, OTP, token or key, long texts and values other than text, numbers, booleans and
  UUIDs.
- **The connection:** the address and password come from environment variables only. The API
  does not start when the database is on another computer and the address lacks
  `sslmode=require`, `verify-ca` or `verify-full` (`DatabaseUrlCheck`, checked before the first
  connection). Only `localhost`, `127.0.0.1` and `::1` may do without. The error names the host,
  never the rest of the address.
- **Transactions:** open session in view is off, so a connection is held only inside a transaction.
  Hibernate never changes the tables; Flyway does, and the API does not start if a migration was
  edited after it ran.
- **The tests** delete rows only in a database whose name ends with `_test`.

### Bookings and payments in the database (part 3.0)

Only the tables and their Java classes exist; no address lets anyone use them yet. Tests against a
real PostgreSQL cover everything below.

- **Reads for a student take the owner.** `BookingRepository`, `AddressRepository`,
  `PaymentRepository` and the repositories of items, price lines and visits have no `findById` or
  `findAll`. A student's read always includes the user ID (`findByIdAndUserId`,
  `findByReferenceAndUserId`, `...ForOwner(bookingId, userId)`), so another student's booking is
  never found and looks like one that does not exist. Reads without an owner are named
  `...ForSystem...` and must never get an ID from a student's request. Since part 3.3 the booking
  and address addresses use only the owner-scoped ones; see
  [Bookings and addresses today](#bookings-and-addresses-today-part-33).
- **Booking IDs cannot be guessed.** Internal IDs are random UUIDs; the public Booking ID is
  `ECR-` and 8 characters from `SecureRandom` (40 bits), not a counting number, so it reveals
  neither other bookings nor how many exist.
- **No card data.** `payments` holds Razorpay ids, amounts, the status and the kind of method
  (`UPI`, `CARD`, ...) only. There is no column for a card number, a UPI id, a name or a raw
  Razorpay answer, and `failure_reason` refuses any run of 9 or more digits, so a card or phone
  number cannot be stored there by mistake.
- **Webhooks are handled once.** `payment_webhook_events` has a unique event id per provider, and
  `PaymentWebhookEventRepository.recordIfNew` stores an event in one statement and says whether it
  is new. Only the SHA-256 of the body is kept. A webhook with a wrong signature is not stored there
  but as the audit event `WEBHOOK_REJECTED`. The signature check itself comes with part 3.4.
- **The database checks the money.** Amounts are whole paise; a booking's total must be its
  subtotal minus its discount, nothing is negative, only discount lines take money off, and a line
  is always its unit price times its quantity. A booking that was paid has `confirmed_at`, and the
  status list is the Java enum. `BookingStatus` refuses every change not in its table; CONFIRMED is
  reachable only from AWAITING_PAYMENT. The totals are worked out in part 3.1 (below).
- **Financial records stay.** A user with bookings and a booking with a payment cannot be deleted
  (`ON DELETE RESTRICT`). Addresses used by bookings are archived, and visits keep a copy of the
  address text.
- **Slot capacity cannot be oversold.** `visit_slot_counters` is changed only by single statements
  (`... WHERE reserved < :capacity`), tested with 12 students trying for 3 places at once.
- **Texts are checked:** address fields, labels, notes and reasons must be trimmed, short and free
  of control characters; ids of settings must have the format of an id.
- **The audit log** accepts booking, payment and address events since `V3`; its rows still cannot be
  changed.

### The dashboard database (part 4.0)

Tables and services only; no address uses them yet (parts 4.1–4.4). Tests against a real
PostgreSQL cover everything below. Nothing in the checklist is ticked by this part.

- **Handover codes are never stored in plain text.** `visit_handover_codes` has an HMAC-SHA256 of
  the code (key derived from `APP_PEPPER`) and an AES-256-GCM copy under a key derived for that
  visit alone, with the visit id as associated data; a test reads every column and the audit log
  and finds no code. 5 wrong tries lock a code for 15 minutes and 10 end it, counted under a row
  lock (parallel guesses tested). Only the owner's read decrypts; staff checks compare HMACs.
  `toString()` of a code shows no digits. If `APP_PEPPER` leaks, the codes of open visits must be
  replaced (they are on the next opening once the pepper is changed).
- **Owner-scoped reads for every new table.** Timeline events, charges and their lines, payments
  of a charge, handover codes, support issues and receipts are read for a student only through the
  owner's user ID (`...ForOwner`, `findByIdAndUserId`); there is no `findById` or `findAll`.
  Tests check that another student gets nothing.
- **The database ties rows to the right owner.** A payment can only pay a charge of its own
  booking (foreign key on `(charge_id, booking_id)`), and a support issue can only name a booking
  of its own user (foreign key on `(booking_id, user_id)`).
- **No status change without its timeline event** (deferred constraint trigger), no event for a
  change that `BookingStatus` does not allow (`CHECK`), and events cannot be changed (trigger).
  Notes are short, one line, and cannot hold a run of 9 digits.
- **Receipts cannot be changed or deleted** (trigger), keep no phone, email, address, card or UPI
  id, and their numbers have no gaps or duplicates (20 parallel issues tested). A payment with a
  receipt and a charge with a payment cannot be deleted.
- **Support messages** allow line breaks but no other control characters, at most 2000
  characters; photos are not accepted yet.
- **The audit log** accepts the dashboard events since `V4` (handover codes, charges, issues,
  receipts, preferences, phone change, account deletion); it still refuses keys that sound like a
  code, and no handover code is written to it.

### Prices worked out by the server (part 3.1)

- **The browser sends choices, never prices.** `PricingEngine` is the only code that works out an
  amount: from the plan, the add-ons and their quantities, packing, extra weeks, the pick-up date
  and the location, with the prices of settings.json. Part 3.3 must accept exactly these choices
  and no amount, total or discount from a request.
- **Every choice is checked:** only the Basic plan, only items that can be added (1 to 20 each),
  known and live locations, extra weeks within `storage.maxExtraWeeks`, no date in the past and no
  date too soon for a fee that allows it, and nothing a switch in `features` keeps off (packing,
  same day, early bird, referral). A refused choice changes nothing.
- **Whole paise, no overflow:** amounts are `long` paise, never `double`; sums and products use
  `Math.addExact`/`multiplyExact`, and the only rounding (the early-bird percentage) is documented.
  A discount never exceeds the subtotal.
- **One transaction:** `QuoteService` locks the student's own booking, replaces its lines and items,
  stores the totals with the SHA-256 of the settings used and an expiry (30 minutes), and audits
  `BOOKING_QUOTED` with the booking ID and total only. A failure at any step rolls all of it back.
- **The website agrees:** the estimate of the pricing page runs the same test vectors as the server
  (`packages/config/pricing-cases.json`); a case it cannot show says why.

Open, for Phase 6 (deployment): a database user with fewer rights for the API. For now the
same user runs the migrations and uses the tables.

### Dates and slots (part 3.2)

- **The calendar needs a login.** `GET /api/v1/availability` is for logged-in users only (named in
  `SecurityConfiguration`), so nobody can watch how busy the business is without an account.
- **No business volume leaks.** Places left are shown only as `AVAILABLE`, `FEW_LEFT` (3 or fewer)
  or `FULL`, and only for a slot that can be booked; the capacity, the count taken and the count
  left never leave the server. Someone who books and cancels can still notice when a slot turns
  full, which the "Full" chip of the design shows anyway.
- **Rate limit:** 120 calls per user per minute (`app.booking.availability-per-user-per-minute`),
  invalid calls included, in the sliding window of `RateLimiter`; 429 `too-many-attempts` with
  `Retry-After`. Redis down: 503, as everywhere.
- **Bounded work:** at most 62 days per call, dates within 730 days of today (no overflowing date
  arithmetic), one database query per call. A wrong parameter answers 400 `invalid` with the field
  name, never the value.
- **Slots cannot be oversold,** also through the new service: `SlotReservations` checks the calendar,
  then uses the single-statement counter; tested with 20 students racing for the last 3 places and
  20 moves racing for the last 2. A move takes the new place before giving back the old one.
- **Dates are Indian dates,** worked out from the server clock in Asia/Kolkata; tested around
  midnight in India (18:30 UTC).

### Bookings and addresses today (part 3.3)

`BookingController` / `BookingService` and `AddressController` / `AddressService`. Tests over real
HTTP with PostgreSQL and Redis cover everything below (`BookingEndpointsTest`,
`AddressEndpointsTest`, `BookingExpiryTest`, and `BookingPaymentFlowTest` with the fake Razorpay).
The addresses: [backend/README.md](../backend/README.md#bookings-api-part-33).

- **Logged-in users only.** Every address under `/api/v1/bookings` and `/api/v1/addresses` needs a
  valid access token (named in `SecurityConfiguration`); none is open.
- **Ownership on every request.** Each read and change takes the caller's user ID and uses only the
  owner-scoped repository methods (`findByIdAndUserId`, `findByIdAndUserIdForUpdate`,
  `...ForOwner`). Another student's booking or address answers 404 with exactly the body of a
  missing one, for reading, changing, pricing and cancelling; the list and its `before` cursor never
  show or accept another student's bookings. A pick-up or return at another student's saved address
  (or an archived one) answers 404 `address-not-found`, the same for a missing id, and nothing of
  that address is copied. Tested for every address.
- **Choices only, never amounts.** A change accepts add-ons, packing, the note, WhatsApp, the step
  and the visits; an extra `totalPaise`, `status`, `priceLines` or `discountPaise` is ignored, and
  the total is always what `PricingEngine` worked out (tested). A draft shows no price at all.
- **Only the quote reaches AWAITING_PAYMENT**, in one transaction with the price and the slot
  reservations; a full slot or a refused date rolls everything back. A change of a booking that
  waits for payment moves it back to DRAFT and releases its places in the same transaction, so a
  payment is always for the price the student saw. CONFIRMED stays reachable only from the webhook.
- **No lost updates.** Change, quote and cancel need the `version` the client last read (409
  `booking-changed` otherwise) and lock the row; 6 changes with the same version at once change it
  once. Nothing can be changed, priced again or cancelled while a payment is authorised or captured
  (409 `payment-in-progress`).
- **Limits that cannot be raced:** 3 open bookings and 10 saved addresses per student, checked under
  a lock of the student's `users` row (tested with 8 and 6 requests at once); at most one default
  address, also with 5 switches at once.
- **Rate limits per user:** 60 changes and 120 reads per minute, bookings and addresses together,
  refused requests included (`StudentRateLimits`); 429 `too-many-attempts` with `Retry-After`.
- **Input checked like the database:** dates as `YYYY-MM-DD` within 730 days, then the calendar
  (past, window, closed, too soon, each with its reason and the visit it is about); texts trimmed,
  with their lengths and without control characters; a 6-digit PIN code; known ids of items, slots
  and locations. Errors name the field, never the value.
- **Expiry cannot cross a payment.** The job claims each booking with `for update skip locked` and
  locks it with `findForSystemByIdForUpdate` before moving it back to DRAFT and releasing its places;
  the webhook takes the same lock. A capture after that is refunded in full. A booking with a payment
  authorised or captured is never expired. Tested with 4 jobs at once and with the job and the webhook
  at the same moment.
- **Nothing personal in logs or the audit log.** Logs have ids only; requests and answers that hold
  an address or a note print as `[hidden]`. The audit events (`BOOKING_CREATED`, `BOOKING_UPDATED`,
  `BOOKING_QUOTED`, `BOOKING_STATUS_CHANGED`, `BOOKING_CANCELLED`, `BOOKING_EXPIRED`,
  `ADDRESS_CREATED`, `ADDRESS_UPDATED`, `ADDRESS_ARCHIVED`) hold ids, statuses and totals only.
  Tested by capturing the log.
- **Answers show nothing internal:** no Razorpay ids, signatures or keys in a booking, only the
  status, the kind of method and the amounts of its newest payment.

Known limits: a payment captured for an old price (refunded by the webhook as `total-changed`) stays
CAPTURED until Razorpay's `refund.processed` arrives, and until then blocks changes, a new payment
and the expiry of that booking, as part 3.4 already does for a new payment. Part 3.8 attacked the
whole flow end to end; see
[Booking and payment attack scenarios](#booking-and-payment-attack-scenarios).

## Payments today

Part 3.4, Razorpay in **test mode only**. Tests against a fake Razorpay server (`FakeRazorpay`), a
real PostgreSQL and Redis cover everything below (`PaymentEndpointsTest`, `RazorpayWebhookTest`,
`RazorpayCredentialsTest`, `RazorpayClientTest`, `RazorpaySignaturesTest`). Setup:
[payments](payments.md).

- **Only the signed webhook confirms a booking.** `RazorpayWebhookService` is the one place that
  moves a booking to CONFIRMED. The checkout's answer (`.../payments/verify`) checks its signature
  and records the payment id, but never changes a status, so a forged or replayed browser request
  confirms nothing.
- **The webhook is a server-to-server call, not a browser call.** It has no access token (one that
  is sent is ignored), no `Origin` check (it is not under `/api/v1/auth`) and no CORS: its CORS rule
  allows no website, so a browser request with `Origin` gets 403. What protects it is the
  signature.
- **Signature first.** `X-Razorpay-Signature` must be the HMAC-SHA256 (hex) of the raw body bytes
  with `RAZORPAY_WEBHOOK_SECRET`, compared in constant time (`MessageDigest.isEqual`), before the
  body is parsed as JSON. Missing, repeated, badly formed or wrong: 400 with no detail, the audit
  event `WEBHOOK_REJECTED` (reason and client address only), nothing stored. The body is limited to
  64 KB like every request, and webhooks to 600 per minute per address.
- **Idempotent.** `recordIfNew(X-Razorpay-Event-Id, type, sha256(body))` runs first in the
  transaction; a repeat answers 200 and does nothing. Then the payment row is locked by its order
  id and the booking row after it, so copies of one event, or `payment.captured` and `order.paid`
  together, confirm once (tested with 8 threads).
- **Amounts from the server only.** An order is made for exactly the booking's `total_paise`; the
  request has no amount. The webhook confirms only when the captured amount equals the order and
  the booking total, in INR. A mismatch, an expired, cancelled or re-priced booking, or a second
  payment is refunded in full (idempotency key `X-Refund-Idempotency`) and never confirmed.
- **Ownership.** Both student addresses read the booking with the owner's user ID; another
  student's booking answers 404 like a missing one. A checkout answer for an order of another
  booking is refused. Starting is limited to 20 and checking to 30 per user per 15 minutes.
- **Secrets.** The three Razorpay values come only from the environment. With
  `features.onlinePayment` on, the API does not start without them; it never starts with a live key
  (`rzp_live_...`) unless `app.payments.allow-live-keys=true`; the messages name variables, never
  values. Tests make their keys at run time. Nothing logs or stores a key, a signature, a Razorpay
  answer or a webhook body: only its SHA-256, our ids, the kind of method (`UPI`, `CARD`, ...) and a
  failure reason of letters only. Calls to Razorpay have timeouts (5 s to connect, 10 s to answer)
  and follow no redirects; a `POST` is never repeated by itself.
- **A bad checkout answer** is audited as `WEBHOOK_REJECTED` with `source: checkout` (no new audit
  type, which would need a migration).

Part 3.8 attacked the whole flow end to end and ticked "Bookings confirmed only by Razorpay's signed
webhook". Still open: a reconciliation job (`RazorpayClient.fetchPayment`) for webhooks that never
arrive; see [Known limits after Phase 3](#known-limits-after-phase-3).

## OTP codes and rate limits today

Built in part 2.2: the services, not yet the addresses that use them. Sign-up, login and the
account parts (2.3 to 2.5) call them. Tests against a real Redis cover everything below.

- **Codes:** 6 digits from `SecureRandom`, each of the million values equally likely, leading zeros
  included. A code is bound to its phone and purpose (`SIGN_UP`, `LOGIN`, `RESET_PASSWORD`,
  `CHANGE_PHONE`): a sign-up code does not log in.
- **Only a hash is stored.** Redis keeps HMAC-SHA256 of the code with the server secret
  (`APP_PEPPER`), never the code. The key names hold an HMAC of the phone, never the number. A copy
  of Redis without the secret reveals no code and no phone number, and without the secret nobody
  can try all million codes against a hash.
- **5 minutes:** Redis deletes a code after 5 minutes. A new code for the same phone and purpose
  replaces the old one at once.
- **5 tries:** each try is counted before the comparison, in the same step of Redis, so 40 guesses
  sent at the same moment still get at most 5 comparisons. After the fifth wrong try the code is
  deleted and a new one is needed. The comparison takes the same time wherever the codes differ
  (`MessageDigest.isEqual`).
- **Used once:** a right code is deleted in the same step that accepts it. Of two checks at the same
  moment, one succeeds.
- **Sending is limited:** one code per phone and purpose every 30 seconds, 5 per phone per hour and
  10 per day (all purposes together), 20 requests per client address per hour. The answer gives the
  seconds to wait, for a timer. The numbers are in `app.otp` in `application.yaml`.
- **Checking is limited per address:** 30 checks per client address per hour, for all phones and
  purposes together, so one address cannot guess the codes of many phones. The limit is checked
  before anything about the code is read: a refused check (`LIMITED`, answer 429) counts no try and
  says nothing about whether a code exists.
- **The audit row comes first:** `OTP_SENT` is written before the code is stored and sent. If the
  audit log fails, the request fails and no code exists or is sent, so a client that tries again
  cannot cause messages the log does not show. If sending fails afterwards, the code is deleted and
  the answer is 503; the row stays as a record of the attempt.
- **No account is revealed:** the service does not know about accounts. The sign-up, login and
  password addresses must answer the same whether the phone has an account or not.
- **Nothing secret in the log or the audit log:** `OTP_SENT` and `OTP_FAILED` have the purpose, the
  reason and the tries left, never the code or the phone. A `PhoneNumber` prints as
  `+91********10`.
- **No SMS provider yet.** The default sender refuses every code with 503, so a server without a
  provider fails loudly. The `dev` profile writes codes to the log instead; that needs two settings
  (`app.otp.sender=log` and `app.otp.allow-log-sender=true`) and logs a warning at start. See
  [decisions](decisions.md).
- **Rate limits** (`RateLimiter`) use a sliding window in one Lua script: two requests at the same
  moment cannot both take the last place, and there is no burst of twice the limit when an hour
  starts. A refused request is not counted. Phone numbers and IP addresses are stored only as an
  HMAC. An IPv6 address counts by its first 64 bits, because one home usually gets all of them.
- **The client address** comes from `ClientIp`, the one place that decides it: the address of the
  connection, never `X-Forwarded-For`. It must change when the proxy is set up (see below).
- **If Redis is down or slow,** every request that needs it fails with 503 within a second; a limit
  is never skipped. Lettuce refuses commands at once while the connection is down, and reconnects
  by itself. The health address does not mention Redis.
- **The connection:** the server and its password come from environment variables only, never an
  address with the password in it (`SPRING_DATA_REDIS_URL` is refused; a platform's `REDIS_URL` is
  split into those settings when the API starts, [contract](deployment-contract.md#redis_url)). The API does not start
  without a Redis password, or when Redis is on another computer without TLS
  (`SPRING_DATA_REDIS_SSL_ENABLED=true`). The error names the host, never the password.
- **The server secret** `APP_PEPPER` is required outside the `dev` profile, at least 32 characters.
  It is used for nothing else, and each use gets its own key derived from it. Changing it makes the
  codes that were sent stop working and starts every rate limit again; nothing else is lost.

## Login today

Built in part 2.1: everything that login needs except the login and sign-up addresses
themselves (parts 2.3 and 2.4). OTP codes and rate limits are in part 2.2, above. Tests cover
all of it.

- **Passwords** are hashed with Argon2id (`PasswordHasher`): 19 MiB of memory, 2 iterations,
  1 thread, a 16-byte salt, the minimum that OWASP recommends. More would not fit a small
  server with several logins at once; at most 4 hashes run at the same time, the rest wait up
  to 10 seconds and then get 503. Stronger parameters can come later: `needsRehash` tells which
  stored hashes to replace at the next login. Passwords are normalized to Unicode NFKC first.
  Comparing a password with no account takes as long as with one.
- **Password rules** (`PasswordPolicy`, design D17): 8 to 128 characters, at least one number
  and one symbol, not the phone number of the account (with or without +91, spaces or dashes),
  and, when it is changed, not the current password. 128 limits the cost of a hash.
- **Access tokens** are JWTs signed with HS256, valid for 15 minutes (`ACCESS_TOKEN_LIFETIME`
  may shorten it, never lengthen it). Claims: `iss`, `aud`, `sub` (user), `sid` (session),
  `role`, `jti`, `iat`, `nbf`, `exp`; header `typ: at+jwt` and `kid`. Spring Security's
  resource server and Nimbus check them: only HS256 with our key (`alg: none` and other
  algorithms are refused), our issuer and audience, every claim present, the times right
  within 30 seconds. Why HS256: [decisions](decisions.md).
- **The signing key** comes only from `JWT_SECRET`: base64 of at least 32 random bytes. The API
  does not start without it, and the error never shows the key. Only the `dev` profile makes a
  random key when it is missing. `JWT_SECRET_PREVIOUS` keeps the old key valid after a change,
  until its tokens run out. See [backend/README.md](../backend/README.md#change-the-signing-key).
- **Refresh tokens** are 256 random bits; only their SHA-256 hash is stored. Each refresh
  replaces the token (rotation) and keeps the end of the login: a login lasts 30 days
  (`REFRESH_TOKEN_LIFETIME`), however often it is refreshed. A token that was already replaced
  and comes back ends the whole login on every device that holds it (reuse detection) and writes
  `REFRESH_TOKEN_REUSED` to the audit log. The row is locked while it is replaced, so of two
  requests with the same token exactly one wins; the other arrives within 5 seconds of the
  rotation and is refused without ending the login, so two tabs that refresh at once do not log
  the user out. Unknown, expired and ended tokens get the same 401.
- **Accounts:** a refresh is refused when the account is not `ACTIVE`; `LOCKED` and `DISABLED`
  also end the login. `locked_until`, the cool-down after wrong passwords, does not stop a
  refresh: it only stops new password logins (part 2.4). Otherwise anyone could type wrong
  passwords for a phone number and log its owner out of every device.
- **The cookie** and CSRF: see [CSRF](#csrf). The refresh token is never in a response body, an
  error or the log; tests capture the log to check it.
- **Logout** ends the login of the cookie and deletes the cookie. It answers 204 every time.
- **The audit log** gets `LOGIN_SUCCEEDED`, `LOGOUT`, `REFRESH_TOKEN_REUSED` and
  `SESSION_REVOKED`, with session IDs and reasons only.

Known limits:

- An access token stays valid until it runs out, at most 15 minutes after logout or a password
  change. Checking the session on every request would cost a database query each time.
- Phone apps cannot use the cookie. They will need their own way to send the refresh token
  (from the Keychain or Keystore), with its own protection, when they are built.

## Sign-up today

Built in part 2.3: `POST /api/v1/auth/sign-up/start`, `/resend`, `/verify` and `/complete`
(design D-B1, steps 1 to 3). The addresses are described in
[backend/README.md](../backend/README.md#sign-up). `SignUpEndpointsTest` covers everything below
over real HTTP, with PostgreSQL and Redis.

- **No account is revealed.** Step 1 (`start`) and "Resend" answer `202` with the same body
  whether or not the number has an account. A number with an account gets no code, nothing is
  stored and nothing is written to the audit log; but the same limits and the same 30-second
  cooldown run (`OtpService.requestWithoutSending`), so asking twice gives the same `429` in both
  cases. Step 2 (`verify`) gives one answer for a wrong code, a badly formed code and no code at all
  ("That code didn't work. Check it or request a new one."), without the tries left. The test
  compares the answers byte for byte. Only someone who has just verified the number learns, in
  step 3, that it already has an account (`409`).
- **Nothing is stored before the phone is verified.** The details of step 1 are only checked there;
  they come again with step 3, together with the password (which the design asks for in step 3).
  So someone who starts a sign-up for another person's number cannot put their own password or
  email address into that person's account: they never get the code.
- **The ticket.** A right code in step 2 gives a ticket: 256 random bits, valid for 15 minutes,
  used once, bound to the phone and to sign-up (`VerifiedPhoneTickets`). Redis keeps only its
  SHA-256 (the key) and an HMAC of the phone (the value), followed since part 2.5 by the phone
  encrypted with a key derived from the ticket, which only the client has. Step 3 checks every field, the ticket
  and whether the email address is free first, and uses the ticket up (`GETDEL`) right before the
  account is made; so a typing mistake does not cost a new code, and of two requests with the same
  ticket exactly one succeeds. A ticket never works for another phone.
- **The account:** the phone is marked verified, the password is checked by `PasswordPolicy` and
  stored as an Argon2id hash, the role is `STUDENT`, and `terms_accepted_at` records the agreement
  to the terms. Two sign-ups for the same number at the same moment end in the unique constraint:
  one account, `409` for the other. The audit log gets `SIGN_UP`, `PHONE_VERIFIED` and
  `LOGIN_SUCCEEDED`. The new account is logged in at once, with the refresh cookie and an access
  token, exactly like a refresh.
- **Limits** (`app.sign-up` in `application.yaml`), on top of those of the OTP service: 10 code
  requests per client address and 5 per phone in any hour (start and resend together); 30 code
  checks per address per hour (the OTP service); 20 attempts to finish per address per hour. A
  refused request gets `429` with `Retry-After` and `retryAfter` in the body.
- **Nothing secret in answers or the log:** errors list the fields that are wrong with a fixed
  message, never the value (a phone number that is not valid gets `400` with a fixed text from
  every address, never `500`); a password is never repeated. The test checks the log, every key and
  value in Redis and the audit log for the code, the ticket, the password, both tokens and the
  phone number.

Known limits:

- **Timing.** A new number costs one audit row and the call to the SMS provider more than a
  registered one. So every answer of step 1 and "Resend", including a `429` or a `400`, takes at
  least 400 ms (`app.sign-up.minimum-answer-time`, `MinimumAnswerTime`): only the rest of the
  time is slept. The floor covers the log sender and a quick provider, not one that takes longer:
  when a real SMS provider is added, it must send in the background (a queue), so the request never
  waits for it. The same holds for a provider that fails: with a queue, a new number no longer gets
  `503` where a registered one gets `202`.
- **The owner of a registered number** gets no code and no message in step 2. The screen of step 2
  should say "Already have an account? Log in" (part 2.7); an SMS "you already have an account"
  would need a second message template under the DLT rules.
- The design's state "An account with this mobile number already exists" on step 1 (D-B5, 4)
  would reveal accounts to anyone, so the API never answers it there. See
  [decisions](decisions.md).

## Changing and resetting a password today

Built in part 2.5. `ChangePasswordTest` and `ForgotPasswordTest` cover everything below, over real
HTTP, against a real PostgreSQL and Redis.

**Change (D17),** `POST /api/v1/account/password`, with the access token:

- At most 5 attempts per user in 15 minutes, right or wrong, counted before anything is checked:
  a stolen access token cannot be used to guess the current password.
- The login of the access token must still be open: a token that outlived its logout (at most
  15 minutes) may not change the password.
- The current password is checked with `PasswordHasher`. An account without a password (OTP login
  only) gets 409 and is sent to "Forgot password".
- The rules of `PasswordPolicy`, including "not the current password" and "not the phone number".
  A 422 lists each broken rule with its code and the D17 rule it belongs to.
- In one transaction: the new hash and `password_changed_at`, the wrong tries and the cool-down
  forgotten, every other login ended (`PASSWORD_CHANGED`), `PASSWORD_CHANGED` audited. The login
  that asked stays, with its whole family, because its session may have been rotated since the
  access token was issued. If the stored hash changed in between, nothing is stored (409).

**Reset (B4),** three public addresses under `/api/v1/auth/password/forgot/`:

- **Nobody learns whether a number or email has an account.** The limits are checked first, the
  same for every identifier, with the numbers of the OTP service: one request per identifier per
  30 seconds, 5 per hour, 10 per day, 20 per client address per hour. Only then is the account
  looked up, and a code is sent only to an `ACTIVE` account. Every request gets the same 202 with
  the same body (`codeSentTo` is the number that was typed, masked, or `null` for an email
  address, so the number of an account is never shown). When the OTP service refuses (its limits
  count other purposes too) or the SMS provider fails, that is logged and the answer is still
  202: a 429 or 503 that only known numbers can get would reveal them. Asking and checking take
  at least 400 ms (`app.account.minimum-answer-time`), so the extra work for a known number does
  not show in the time.
- **The shared limits count alike** (since part 2.9). The limits of the OTP service are shared
  with login and sign-up, so a request or check that counted only for accounts would show in the
  next login from the same address, or for the same number. A number without an account takes the
  same limits and cooldown without a code (`OtpService.requestWithoutSending`), and an email
  address without one counts in the limits per client address (`countRequestWithoutPhone`,
  `verifyWithoutPhone`).
- **An email address** leads to the phone of its account; the code goes to the phone. An email
  is never a way to receive a code.
- **Checking:** 30 per client address and 10 per identifier per hour, before anything else, plus
  the 30 checks per address of the OTP service. A wrong code, an expired code, no code and no
  account get the same 400 (`code-not-accepted`), without tries left. A number is always checked
  with the OTP service, with or without an account, so its limit applies to both alike.
- **The ticket:** a right code gives a ticket of the shared `VerifiedPhoneTickets` (see
  [Sign-up today](#sign-up-today)), valid for 10 minutes, for one use and one purpose. The reset
  sends only the ticket, so the value in Redis also holds the phone, encrypted (AES-256-GCM) with a
  key derived from the ticket: a copy of Redis reveals neither the ticket nor the number. The
  phone is read without using the ticket up, the rules are checked (a broken rule keeps the ticket,
  so the user can try another password), and only then is it used up with `GETDEL`, one step: of
  parallel resets with one ticket, exactly one succeeds. A ticket of another purpose is refused and
  used up. 20 resets per client address per hour.
- **The reset** stores the new hash, forgets the wrong tries and ends the cool-down
  (`locked_until`: the way out of a lock), ends **every** login, and audits `PASSWORD_CHANGED`
  with `method: reset`. It does not log in; the user logs in with the new password. An account
  that is not `ACTIVE` cannot reset.
- **Alerts:** both call `SecurityAlerts` after the change is stored. It sends nothing until
  Phase 5 adds the WhatsApp and email alert that D17 promises.
- **Nothing secret** in the log, the audit log or an error: no password, code, ticket, token or
  hash, and no phone number. The tests capture the log to check it.

Known limits:

- Access tokens of the ended logins keep working until they run out (at most 15 minutes), as
  after a logout.
- An SMS provider that takes longer than 400 ms to answer would show in the time again. It must
  then send in the background, or the minimum time must grow.
- The OTP service limits codes per phone for all purposes together. A phone that just got login
  codes may get no reset code for a while, and its owner sees the same 202 as everyone else.
- A wrong current password on D17 is not in the audit log: the list of event types has no entry
  for it, and adding one needs a migration. It is logged with the user ID.

## The login addresses today

Built in part 2.4. `LoginEndpointsTest` covers all of it over real HTTP, with PostgreSQL and
Redis. The numbers are in `app.login` and `app.otp` in `application.yaml`.

- **Password login** (`POST /api/v1/auth/login/password`, phone or email and password):
  - **One answer for every failure.** An unknown phone or email, an account without a password,
    a wrong password and an account that is `LOCKED` or `DISABLED` all get the same 401 with the
    same body: "The phone/email or password is wrong." The password is always compared with an
    Argon2id hash, a dummy one when there is no account or no password, so the time of the answer
    does not tell them apart either.
  - **Limits first:** 20 per client address and 10 per phone or email in 15 minutes, right or
    wrong, with or without an account. Then 429 with `Retry-After`, and nothing is looked up.
  - **Cool-down:** the fifth wrong password in a row pauses password login for the account for
    15 minutes: 429 with `Retry-After` and a text that suggests logging in with a code, and
    `ACCOUNT_LOCKED` in the audit log. While it runs, the password is not checked and nothing is
    counted. After it, the next wrong password counts as the first. A right password sets the
    count back. Wrong passwords sent at the same moment are counted one after the other (the row
    is locked while it is counted), so 8 parallel guesses count 5 and lock once.
  - **The cool-down does not reveal accounts:** a phone or email without an account gets the same
    cool-down, from a count in Redis (which forgets after 7 days). The answers are the same, byte
    for byte apart from the request ID.
  - **Not a lockout of the owner:** the cool-down stops only password logins. OTP login still
    works (and sets the count back), refreshes and existing sessions go on, so someone who types
    wrong passwords for a phone number cannot lock its owner out.
  - A weaker stored hash is replaced by a stronger one after a right password.
- **OTP login** (`POST /api/v1/auth/login/otp/request` and `/verify`):
  - A code is sent only to the phone of an `ACTIVE` account. Any other phone gets the same 202
    with the same body, the same cooldown and the same limits (`OtpService.requestWithoutSending`),
    but no message, and every answer takes at least 400 ms. While no SMS provider is set up, both
    answer 503.
  - Every check goes through `OtpService.verify`, also for a phone without an account, so the
    limit per address and the audit row are the same. A wrong, expired or used-up code and a
    phone without an active account get one 401: "The code is wrong or has expired." The tries
    left are never shown on the login page, because the person may not own the phone.
- **Log out on all devices** (`POST /api/v1/auth/logout-all`) needs an access token and the
  `Origin` of the website. It ends every session of the user and deletes the cookie.
- **Who am I** (`GET /api/v1/me`) shows the name, the phone with all but the last two digits
  hidden, the email, the role, whether there is a password and the creation date. Never a hash, a
  counter or the whole number. It answers 401 when the account is locked or disabled.
- **No redirect.** The login addresses answer tokens only. "Continue booking after login" is a
  path that the website keeps itself, so the API has no redirect address that could be misused.
- **Nothing secret in the log, the audit log or an error:** the tests send passwords, codes and
  tokens and check the log and every error body for them, and for the phone number and email.
  The audit log has the method (`PASSWORD` or `OTP`), the reason and the count of failures.

Known limits, accepted for now:

- **The lock shows for real accounts only through its answer,** which unknown identifiers copy.
  It is kept per account, the copy per typed identifier: someone who locks a phone number with
  wrong passwords and then sees the email address locked too learns that the two belong
  together. They must already have guessed both.
- **Timing of the failure paths:** a wrong password for an account writes to PostgreSQL (the
  count), one for an unknown identifier writes to Redis; both write one audit row. The difference
  is a millisecond or two, small next to the Argon2id comparison and the network.
- **Timing of the OTP request:** a real code also writes `OTP_SENT` and calls the SMS provider, so
  every answer of the code request, a `429` or a `400` included, takes at least 400 ms
  (`app.login.minimum-answer-time`, `MinimumAnswerTime`), as in sign-up. The floor covers the log
  sender and a quick provider; a real provider must send in the background (see
  [Sign-up today](#sign-up-today)). Until then, a provider that fails for a real account answers
  503, which an unknown phone never gets; the person must know that no code is coming.
- **A campus network behind one address** shares the limit of 20 password logins per 15 minutes.
  Raise `app.login.password-per-ip` if students on the same Wi-Fi hit it.

## The website today

Built in part 1.9. `web/src/proxy.ts` sends a Content Security Policy with every page, with a new
random nonce each time. Next.js puts the nonce on its own scripts, so a script that someone manages
to put into a page does not run. In production the policy is:

```text
default-src 'self'; script-src 'self' 'nonce-…' 'strict-dynamic' https://checkout.razorpay.com;
style-src 'self' 'nonce-…'; style-src-attr 'unsafe-inline'; img-src 'self' data:; font-src 'self';
connect-src 'self' https://<the API>; frame-src 'self' https://api.razorpay.com
https://checkout.razorpay.com; object-src 'none'; base-uri 'self'; form-action 'self';
frame-ancestors 'none'; upgrade-insecure-requests
```

- Only two outside services. Since part 2.6 the pages may `fetch` the API, and only its exact origin
  (`NEXT_PUBLIC_API_URL`), in `connect-src` alone. Since part 3.7, Razorpay's Standard Checkout:
  its script host in `script-src` and its payment window in `frame-src`, exact `https` origins
  without wildcards. Nothing was added to `connect-src`, `img-src` or `form-action`: Razorpay's
  calls, images and bank pages run inside its iframe, under Razorpay's own policy. Any other new
  service must be added in `web/src/lib/content-security-policy.ts`, with a test.
- **How the checkout script is allowed.** With `'strict-dynamic'`, browsers that know it ignore host
  names in `script-src`: a script runs because a trusted (nonce'd) script added it. Step 5 adds
  `checkout.js` with `document.createElement("script")` from the website's own code (loaded by
  Next.js under the nonce) and gives it the page's nonce too; older browsers without
  `'strict-dynamic'` use the host in the list instead. The script is loaded only on step 5 when Pay
  is pressed. The Razorpay entries are on every page because a policy belongs to the document: a
  student who opens the booking flow from the home page keeps the home page's policy. Tested in
  `content-security-policy.test.ts` and `proxy.test.ts`, and tried in Chrome in a production build
  (the script served at its real address in the test, through the real policy) without a violation.
- **The checkout confirms nothing.** What it answers goes to `…/payments/verify`, which only
  answers "processing"; the page shows the confirmation only once the booking, read from the API,
  is CONFIRMED, which only the signed webhook sets. Razorpay's own error text is never shown, and
  the checkout's options carry the key id and the server's order and amount only (no secret).
- `style-src-attr 'unsafe-inline'` is there because `next/image` writes a `style` attribute on every
  image. A style attribute cannot run code.
- `next dev` also allows `eval`, inline styles and its websocket; production never does.
- Because the nonce is new for every response, every page is rendered when it is requested. The
  pages are small and read no database, so this costs little. Do not cache the HTML at Cloudflare:
  every visitor would get the same nonce.
- `next.config.ts` adds `nosniff`, the referrer policy, `X-Frame-Options: DENY` and the permissions
  policy to every address.
- Tests check the policy and the headers. Every public page was also opened in Chrome, in a
  production build, without a single violation; the booking flow's step 5 and confirmation too
  (part 3.7).

## Login on the website today

Built in part 2.6: the plumbing that the login, sign-up and "Forgot password" screens (parts 2.7 and
2.8) use. The code is in `web/src/lib/api`, `web/src/components/auth` and
`web/src/lib/safe-next-path.ts`; how it fits together is in
[web/README.md](../web/README.md#login-and-the-api). Tests cover everything below, and it was tried
in Chrome against a real backend (sign-up, reload, a second tab, logout) without a CSP violation.

- **The access token lives only in memory,** in one module of the website (`lib/api/client.ts`).
  It is never written to `localStorage`, `sessionStorage`, a cookie that scripts can read, the
  address bar, a log or a message between tabs. A test spies on all of them. A script that gets into
  a page could still use the token while the page is open, but cannot carry it away to use later,
  and the strict Content Security Policy makes such a script unlikely.
- **The refresh token is never seen by the website.** It is only in the `HttpOnly` cookie of the
  API (see [CSRF](#csrf)). After a reload the website asks `/api/v1/auth/refresh` once, with the
  cookie, for a new access token. The website sends cookies (`credentials: "include"`) only to the
  addresses that read, set or delete it: refresh, logout, log out on all devices, password and OTP
  login and the last step of sign-up. Every other call omits them.
- **Refresh once, for every waiting call.** A call that gets 401 without a `reason` starts one
  refresh that all parallel calls share, and is retried once. A refused refresh signs out. A 401
  with a `reason`, and every 401 of the login, sign-up and "Forgot password" addresses, is an answer
  and is never refreshed or retried. Across tabs, a Web Lock lets only one tab at a time use the
  cookie, because a rotated cookie sent twice would look like a stolen one.
- **Tabs:** a logout in one tab signs out all of them (BroadcastChannel, without the token); a
  login lets the other tabs refresh. A new access token is fetched a minute before the old one runs
  out, only while the tab is visible.
- **No open redirect.** "Continue booking after login" is `/login?next=/book`. `safeNextPath`
  accepts only a path on this site that starts with exactly one `/`: no `//`, no backslash, no
  scheme, no spaces, control characters or non-ASCII letters, nothing that becomes one of those
  when percent-decoded (up to three layers), at most 512 characters, and no login page. Anything
  else goes to the home page (the dashboard once it exists, Phase 4). The API has no redirect
  address at all.
- **Protected pages** (`RequireAuth`) show nothing of the page to a visitor and send them to the
  login. This is for the visitor's comfort only: the API checks the access token on every call.
- **Error messages** come from the `reason` of the API (`web/src/content/auth-errors.ts`), never from
  its `detail`, and never tell whether an account exists. A test fails when the backend has a reason
  without a message.
- **Sign-up screens** (part 2.7): the three steps are state of one page, so the name, the number,
  the email address and the code never go into the address bar, and the fields have no `name`, so
  a form sent before JavaScript has loaded sends nothing. The ticket of the verified phone is kept
  only in React state and the password is sent only to `sign-up/complete`; neither is stored or
  logged. The design's step-1 message "an account with this number already exists" is not built,
  and `phone-not-available` says only that the number can't be used to sign up. `/sign-up` and
  `/welcome` are `noindex` and not in the sitemap.
- **Login screens** (part 2.8): password and code login, "Forgot password" and the D17 and D18
  pop-ups keep everything typed in React state only; the fields have no `name`, and the password
  is cleared from the page after every login attempt, right or wrong. A wrong password, an unknown
  account and an account without a password get the same message, and "Forgot password" says "if
  an account exists" for every number and email, never "no account found". The reset ticket is
  kept only in React state; a broken rule keeps it, an expired one starts again. After a reset
  the browser that was logged in forgets its login, because the reset ended all of them. The D18
  pop-up ends this login or, when "Log out from all devices" is ticked, all of them; if that fails
  it says so and nothing changes. `/login`, `/forgot-password` and `/account/password` are
  `noindex` and not in the sitemap.
- **Booking flow** (part 3.5): `/book` and below are behind `RequireAuth` and `noindex`. The
  address holds only the booking's id (a UUID, checked before it is sent) and the step; the API
  checks the owner on every call and answers 404 for another student's booking, which the page
  shows like a missing one. The browser sends choices only: no request type of
  `lib/api/booking-api.ts` has a field for an amount, and a test checks every PATCH body. The summary
  shows an estimate, labelled as one, until the API has priced the booking, then the API's lines
  only. Every change sends the version last read; a `booking-changed` answer loads the booking
  again and says so. No new address is in the Content Security Policy.
- **The API address** (`NEXT_PUBLIC_API_URL`) is checked at build time: an `https` origin without a
  path (or `http` on the same computer), or the build stops.

Known limits:

- Every visit starts with one refresh call, also for visitors who never logged in; they get a 401,
  which the browser console shows. A hint in storage ("maybe logged in") could save the call, but
  is not worth a second source of truth yet.
- If the API cannot be reached when the student logs out, the access token is forgotten but the
  cookie may keep the login until the next logout or its end (30 days).
- A page that is open when the access token is stolen by a script keeps working for the attacker
  for at most 15 minutes, like every bearer token.

## Attack scenarios

Part 2.9 attacked the whole login system like a tester would. The attacks are kept as tests, so
they run on every pull request:

- **Backend:** [`AttackScenariosTest`](../backend/src/test/java/com/elitecloakroom/api/security/AttackScenariosTest.java),
  over real HTTP against PostgreSQL and Redis with the settings of production (the 400 ms floors
  included). One test per attack, named after it:
  - **OTP guessing** (sign-up, login, "Forgot password"): 5 wrong codes kill the code and the right
    code afterwards fails; every answer is the same, word for word, with no tries left; 30 checks
    per client address stop guessing across many phones and all three flows.
  - **Account enumeration:** a registered and an unregistered number (and email) get the same
    status, body, headers and `Retry-After` from sign-up start and resend, password login, the code
    request and check of login, and "Forgot password" request and check; the floored answers take
    at least 400 ms for both. Also through the limits that are shared between flows (see the finding
    below).
  - **Password guessing:** the fifth wrong password pauses password login, for unknown numbers
    alike; nothing is counted during the pause; OTP login still works and an existing login still
    refreshes.
  - **Stolen refresh token:** a rotated token used after the 5-second grace ends the whole login
    (`REFRESH_TOKEN_REUSED`), so neither the thief nor the victim can refresh; "log out on all
    devices", a password change (all other logins) and a reset (all logins) end stolen sessions.
  - **CSRF:** every address under `/api/v1/auth` refuses a missing, foreign, `null` or look-alike
    `Origin` (other scheme, port, subdomain, suffix, case, trailing slash, two headers) with 403,
    sets no cookie and changes nothing; a preflight from another website gets no permission.
  - **Token tampering:** `alg: none`, another key, expired, not yet valid, another audience,
    issuer or type, a changed payload, a cut signature, the refresh token as an access token and
    the other way round all get 401.
  - **Secrets hygiene:** a whole sign-up, logins, a password change and a reset, with mistakes on
    the way; no password, code, ticket, token, whole phone number or email address is in the log,
    an error body, a Redis key or value, or the audit log.
  - **Mass assignment:** `role`, `status`, `id`, `phoneVerifiedAt`, `passwordHash` and other extra
    fields on sign-up, login and the account addresses are ignored; the account is a `STUDENT`.
- **Website:** `web/src/test/auth-secrets.test.tsx` (no token, password, code or ticket written to
  storage, a cookie, the history, the console or a message between tabs in any flow; no password
  left in a field after it was sent), `next-path-pages.test.tsx` (the pages that read `?next=`
  refuse open redirects) and `content-security.test.ts` (every login page gets the policy with a
  nonce; the code has no inline script or event handler).
- **By hand, once:** sign-up, log out, password login with `next` (and a hostile `next`), 5 wrong
  passwords, OTP login, change and reset of the password, and "log out on all devices" with a second
  browser, in Chrome against a production build and the real backend: all as expected, the cookie
  `HttpOnly`, `Secure`, `SameSite=Strict`, nothing secret readable by scripts, no CSP violation.

**Finding (fixed in part 2.9):** "Forgot password" counted in the limits of the OTP service only for
a number or email with an account. Those limits are shared with login and sign-up, so after about
20 requests from one address the next login code request answered 429 only if the identifier had an
account. Now both count alike; see
[Changing and resetting a password today](#changing-and-resetting-a-password-today).

## Known limits after Phase 2

Accepted for now, each with the reason in its section above:

- **Access tokens are not checked against the session.** After a logout, "log out on all devices",
  a password change or a reset, an access token works until it runs out, at most 15 minutes.
- **One refresh call per page view,** also for visitors who never logged in (a 401 in the console).
- **The 400 ms floor covers the log sender only.** A real SMS provider must send through a queue,
  so the request never waits for it and a failing provider never answers differently for real
  accounts.
- **A campus network behind one address** shares the per-address limits (20 password logins per
  15 minutes, 20 code requests and 30 code checks per hour). Raise them if students on the same
  Wi-Fi hit them, and pass the real address through the proxy (`ClientIp`, Phase 6).
- **Accounts without a password** (OTP only, not made by sign-up, which needs one) log in with a
  code; changing the password answers 409 and sends them to "Forgot password".
- **The code check of login and sign-up has no floor.** A phone with a waiting code costs one more
  Redis call than one without, a difference of well under a millisecond next to the network.
- **Pairs can be tested, single accounts cannot.** Someone who already knows a number and an email
  address can learn whether they belong together: from the pause after wrong passwords, or from the
  per-phone code limits that a reset by email takes for the phone of its account.
- **An email address in use** is told (409) at sign-up step 3, only to someone who has just verified
  a phone, at most 20 times per address per hour.
- **The per-phone code limits are shared by all purposes,** so login codes can delay a reset code;
  the owner sees the same 202 as everyone else.

## Booking and payment attack scenarios

Part 3.8 attacked the booking and payment system of Phase 3 like a tester would. The attacks are kept
as tests, so they run on every pull request:

- **Backend:** [`BookingAttackScenariosTest`](../backend/src/test/java/com/elitecloakroom/api/security/BookingAttackScenariosTest.java),
  over real HTTP against PostgreSQL, Redis and the fake Razorpay of the payment tests
  (`FakeRazorpay`), with the limits of production. One test per attack, named after it:
  - **IDOR:** a second student sends the first one's booking, address and order ids to every
    address: read, change, price, cancel, start a payment, check the checkout's answer (with a
    signature that is right for that order), the list's `before` cursor, change and remove an
    address, and the first one's address as their own pick-up or return. Each answer is the same,
    byte for byte apart from the request ID, as for a random id; nothing of the first booking is in
    it, nothing changes and no order is made. A checkout answer for another student's order on one's
    own booking is refused like an unknown order.
  - **Price tampering and mass assignment:** `totalPaise`, `subtotalPaise`, `discountPaise`,
    `priceLines`, `status`, `userId`, `reference`, `confirmedAt`, `storageDays`, `unitPrice`,
    `currency`, `quoteExpiresAt`, `settingsVersion`, `items` and `id` in the bodies of create,
    change, price and start-payment are ignored; the order at Razorpay is for the server's total in
    INR. Quantities of −1, 21, beyond `int`, `1.5`, `1e3`, `"2"`, `true`, `null` or a list, unknown
    items, items that are not add-ons and extra weeks outside 0 to 16 are refused and change nothing
    (the finding below).
  - **Payment forgery:** a missing, empty, wrong, cut or doubled signature, one made with the key
    secret, one for other bytes or a tampered body: 400, audited as `WEBHOOK_REJECTED`, nothing
    stored. A replayed event (same id, or the same signed body under new ids, since the id is a
    header the signature does not cover) and a replayed `payment.failed` change nothing. A genuine
    event for another booking's order confirms only that booking. A wrong amount or currency, a
    capture for a cancelled, changed (DRAFT) or expired booking and a second capture are refunded in
    full, never confirmed, with one idempotency key per payment however often the event comes
    (`payment.captured` and `order.paid`). A forged checkout answer (wrong signature, another
    payment id, the webhook secret, a bad id, missing fields) confirms nothing and is audited.
  - **Confirmation only by the webhook:** after a valid checkout answer (also sent twice) the booking
    is still AWAITING_PAYMENT and the answer says `processing`; only the signed `payment.captured`
    confirms it.
  - **Races:** two quotes for the last place (one wins, the other is rolled back with no price
    lines); 6 clicks on Pay at once (one order); 12 copies of the capture at once, with the same and
    with new event ids and `order.paid` (one confirmation, no refund); the expiry job and the webhook
    at the same moment, 6 rounds (confirmed with the places, or back to DRAFT with one refund, never
    both or neither); a change while a payment is authorised (409 `payment-in-progress` for change,
    price, cancel and a new payment) and a change at the same moment as the capture, 5 rounds
    (confirmed and unchanged, or changed and refunded).
  - **Slot capacity:** 240 random steps of 8 students (new drafts, moved pick-ups, quotes, cancels,
    payments with their webhook, the expiry job, bursts of parallel quotes) with a fixed seed: after
    every step each counter equals the number of bookings that hold a place there, never above 10,
    and the capacity was reached more than once.
  - **Input hygiene:** HTML and script in the note, the address fields and the label are stored
    exactly as typed and answered only as JSON (`application/json`, `nosniff`, `default-src 'none'`,
    quotes escaped); control characters (C0 with the tab, DEL, C1, a lone surrogate; a line break only in the note) and
    over-long values are refused, naming the field, never the value; SQL in texts, ids, the plan, the
    location, the slot, the cursor, the limit and the calendar's dates is only text or a 400.
  - **Parameterised queries:** a scan of all of `src/main/java` finds every `@Query`, `.sql(`,
    `createQuery`, `createNativeQuery` and statement call and checks that its text is string
    literals and `String` constants only.
  - **Secrets hygiene:** a whole booking and payment with mistakes on the way (a bad note, an unknown
    add-on, a forged checkout answer, a badly signed webhook, a second payment refunded): no key,
    signature, webhook body, payer's email, phone, VPA or card, student's phone, email, address or
    note in the log, an answer, the audit log, the payment tables or Redis; no Razorpay payment id
    in an answer, the log or the audit log.
  - **Rate limits:** booking and address writes (60 a minute), reads (120), the calendar (120),
    starting a payment (20 in 15 minutes), checking the checkout's answer (30) and the webhook (600
    per client address a minute) answer 429 `too-many-attempts` with `Retry-After` and `retryAfter`.
- **Website:** [`booking-security.test.tsx`](../web/src/test/booking-security.test.tsx): a whole
  booking from step 1 to the confirmation against a fake API that keeps the booking sends no price,
  total, price lines, status, owner or reference in any request; HTML in the note and the address is
  shown as text on steps 3 and 5 and on C6; the checkout's options are the key id, the server's
  order and amount and nothing secret; a `confirmed` answer of verify shows nothing until the booking
  is read as CONFIRMED. No file of `web/src`, tests included, injects HTML; the policy keeps the
  nonce and `'strict-dynamic'` with exactly Razorpay's two origins.
- **In Chrome, once:** a production build against the real backend (dev profile), a fake Razorpay
  API and a stand-in `checkout.js` served at Razorpay's real address: sign-up, Book Now, steps 1–5
  (an add-on, a note and a new hostel address with HTML in them, a pick-up date and slot, decide
  later with 2 extra weeks), a cancelled payment and Try again with the same order, Pay, the
  checkout's signed answer (the booking still waiting), the signed `payment.captured` webhook and
  C6; a second student opening the first one's booking sees "We couldn't find this booking" and
  nothing of it; an expired price is priced again by "Update price". No CSP violation, and nothing
  personal or secret in the backend's log.

**Finding (fixed in part 3.8, low):** the API read `1.5`, `1e1` and `"2"` as whole numbers and
`"true"` or `1` as booleans (Jackson's default coercion), so an add-on quantity of 1.5 was booked
as 1 and a `version` of `"3"` was accepted. The amount was still the server's, for the quantity it
stored, so no price could be tampered with. Now such a body answers 400 (`StrictJsonInput`); tested
in `BookingEndpointsTest` and the attack tests.

**Observed, not changed:**

- A duplicate or wrong-amount payment gets `payment.captured` and `order.paid` from Razorpay, so the
  refund is asked for twice, with the same idempotency key (Razorpay refunds once), and the audit log
  has two `PAYMENT_REFUNDED` rows with `stage: requested` for it.
- Texts refuse control characters, but not Unicode format characters such as the right-to-left
  override (U+202E), which can make a note or an address read differently in the staff tools. The
  staff tools of the admin panel should show them visibly (or the check should refuse them).

## Known limits after Phase 3

Accepted for now:

- **Razorpay's CSP origins are not checked with a real key.** The policy allows
  `https://checkout.razorpay.com` (script and frame) and `https://api.razorpay.com` (frame) only.
  The real checkout may also load from `https://cdn.razorpay.com` or send to
  `https://lumberjack.razorpay.com`; check with a test key in a browser once deployed, and add only
  what is needed, with a test.
- **A real test-mode payment** needs a deployed API with a public webhook address; every payment so
  far used the fake Razorpay. The staging server ([deploying staging](deploy-staging.md)) is that
  address; the payment itself is still to be made there.
- **CAPTURED before the refund:** a payment that was captured and refunded (late, re-priced, wrong
  amount) stays CAPTURED until `refund.processed` arrives, and until then the booking cannot be
  changed, cancelled, paid again or expired.
- **No reconciliation job yet** for webhooks that never arrive: such a booking waits, with its
  places, until the price expires; a payment that Razorpay took meanwhile would be confirmed or
  refunded only when the webhook comes.
- **Cancelling after payment** and its refund rules wait for Phase 4 and the client's
  cancellation rules.
- **Part 4.0:** a leaked `APP_PEPPER` would open the handover codes of open visits as well as
  reveal hashed OTP codes; changing it replaces those codes when they are next opened. Rotating a
  handover code is not rate-limited yet: the API of part 4.1 must limit it per user.
- **Settings the client has not confirmed** (`unconfirmed` in `packages/config/settings.json`):
  prices, the 60 days and the extra week, the time slots, 10 places per slot, same-day and short
  notice, early bird and referral, cancellation fees and refund days, taxes and damage cover.
- **One database user** runs the migrations and uses the tables (Phase 6).
- **Rate limits per client address** still see the proxy's address once the API runs behind one
  (`ClientIp`, Phase 6), as on the staging server behind Caddy ([Staging today](#staging-today)); the
  webhook's limit of 600 a minute assumes Razorpay's few addresses.

## Man-in-the-middle

- [ ] HTTPS everywhere, TLS 1.2 or newer, with HSTS
  (the API sends HSTS; HTTPS comes with the server)
- [ ] Certificate pinning in the Android and iOS apps

## DDoS and DoS floods

- [ ] Cloudflare in front of every public address
- [ ] Rate limits per IP and per user (the limiter is built in part 2.2, with OTP requests limited
  per phone and per IP; sign-up has its limits since part 2.3; password login per IP and per
  phone or email since part 2.4; since part 2.5, changing the password is limited per user and
  "Forgot password" per client address and per number or email. Every login address of Phase 2
  is limited; since part 3.3 the booking and address addresses are limited per user (60 changes
  and 120 reads a minute), and since part 3.4 payments (per user) and the webhook (per address);
part 3.8 tests every one of them. Open until the API behind the proxy sees the real client address)
- [ ] Request timeouts (the API closes silent connections; slow uploads are open)

## OTP and password guessing

- [x] Cool-down after 5 attempts (OTP codes since part 2.2: a code is deleted after 5 wrong tries,
  and a new one needs the 30-second cooldown and the limits per phone. Passwords since part 2.4:
  5 wrong passwords pause password login for 15 minutes, see
  [The login addresses today](#the-login-addresses-today); a reset or change of the password ends
  the pause since part 2.5)
- [x] OTP expires in 5 minutes (part 2.2, see
  [OTP codes and rate limits today](#otp-codes-and-rate-limits-today))
- [x] Passwords hashed with Argon2 or BCrypt (Argon2id since part 2.1, see
  [Login today](#login-today); the database refuses any other value)

## Stolen sessions

- [x] Access tokens last 15 minutes (since part 2.1)
- [x] Refresh tokens rotate on use, and a reused token ends the whole login (since part 2.1)
- [x] Secure cookies on web (since part 2.1: `HttpOnly`, `Secure`, `SameSite=Strict`, one path;
  since part 2.6 the website keeps the access token in memory only and sends cookies only to the
  login addresses, see [Login on the website today](#login-on-the-website-today))
- [x] No cross-site requests with the refresh cookie (CSRF, issue #3; added to the board's list in
  part 2.9): `SameSite=Strict`, the exact `Origin` on every address under `/api/v1/auth` and CORS
  with credentials only there (since parts 2.1 and 2.4, see [CSRF](#csrf); attacked in
  [Attack scenarios](#attack-scenarios))
- [ ] Keychain or Keystore on phones

## Viewing other people's bookings

- [x] Every request checks ownership (attacked for every booking, address and payment address in
  part 3.8, `BookingAttackScenariosTest`; since part 3.0 every read of a booking, address, item, price
  line, visit or payment for a student takes the owner's user ID, see
  [Bookings and payments in the database](#bookings-and-payments-in-the-database-part-30); since
  part 3.3 every student address that touches a booking, address or payment uses only those reads,
  and another student's booking or address answers like a missing one, tested for each, see
  [Bookings and addresses today](#bookings-and-addresses-today-part-33). The dashboard of Phase 4
  and the staff tools must keep this rule)
- [x] Random internal IDs instead of counting numbers (users and sessions since part 2.0;
  bookings, addresses, visits and payments since part 3.0, with a random public Booking ID; since
  part 3.3 the booking and address addresses show only these. The only counting ids, of the audit
  log and the webhook log, never leave the server)

## Price or payment tampering

- [x] Totals calculated only on the server (since part 3.0 the database stores the server's price
  as a snapshot and checks that it adds up; since part 3.1 `PricingEngine` works out every amount
  from the student's choices and settings.json, and `QuoteService` stores it, see
  [Prices worked out by the server](#prices-worked-out-by-the-server-part-31); since part 3.3 the
  booking addresses accept choices only and ignore any amount sent; ticked in part 3.8: the order at
  Razorpay is always the server's total and no request can set an amount, tested in
  `BookingAttackScenariosTest` (price tampering) and the website's `booking-security.test.tsx`)
- [x] Bookings confirmed only by Razorpay's signed webhook (since part 3.0 `BookingStatus` allows
  CONFIRMED only after AWAITING_PAYMENT, and `payment_webhook_events` makes webhooks idempotent;
  since part 3.4 only the webhook with a valid signature confirms, the checkout's answer never does,
  and wrong amounts or late payments are refunded, see [Payments today](#payments-today); ticked in
  part 3.8 after forged, replayed and racing payments end to end, in `BookingAttackScenariosTest`
  and in Chrome)

## SQL injection and XSS

- [x] Parameterised queries (Spring Data, `JdbcClient` with named parameters, and Lua scripts in
  Redis with keys and arguments, for all code; since part 3.8 a test scans all of
  `src/main/java` and fails on any statement built from something other than string literals and
  constants, and SQL sent in every booking field is only text, see
  `BookingAttackScenariosTest`. New code must keep it: the test runs on every pull request)
- [ ] Input validation and output escaping (the API has the error format for it; every address of
  Phase 2 checks its fields and never repeats a value, and extra fields are ignored; React escapes
  the pages. The booking and address addresses of part 3.3 check every field like the database
  and never repeat a value; since part 3.8 numbers and booleans must be sent as such, and the
booking screens show the student's text as text, tested in `booking-security.test.tsx`. The admin
panel remains)
- [x] Content Security Policy (the API since part 0.8; the website since part 1.9, see
  [The website today](#the-website-today). The admin panel must use the same policy when it is
  built)

## Admin account takeover

- [ ] Two-factor login
- [ ] Role-based access
- [ ] Admin panel restricted by IP or VPN

## Vulnerable libraries and leaked keys

- [x] Code, library and secret scans on every pull request
  (built in part 0.10, see [Pipeline](pipeline.md))
- [ ] Secrets kept outside the code (the secret scan checks every commit, and
  GitHub refuses a push with a key it recognises; the staging server gets its secrets from the
  GitHub Environment `staging` only, see [Staging today](#staging-today); production does not exist
  yet)
- [ ] Only framework versions that still receive security patches (Dependabot
  proposes updates every week, but does not warn when support ends)

## Data loss

- [ ] Encrypted daily backups
- [ ] Restore tested
- [ ] Audit log of every change (`audit_events` and `AuditLog` exist since part 2.0, for
  accounts and sessions only; since part 2.1 sessions write logins, logouts, reused tokens and
  ended sessions; since part 3.0 the log accepts booking, payment and address events, which the
  booking and address addresses write since part 3.3, and payments since part 3.4)
