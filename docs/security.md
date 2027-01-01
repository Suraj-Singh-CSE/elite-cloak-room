# Security checklist

Taken from the "04 · Tech & Security" design board. An item is ticked only
when it is built and tested for the whole product. A note says what exists so
far.

## The API today

Built in part 0.8. The tests in `backend` cover all of it except the 10 seconds
and `X-Forwarded-*`, which were tried by hand:

- Every address except the health check answers 401 without a login. There is no
  login yet, and no default user.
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

### CSRF

Spring's CSRF protection is off. It protects logins that the browser sends by
itself, and there are none: the access token will be in the `Authorization`
header, which another website cannot make a browser send.

The refresh token will be in a cookie. The part that builds login must therefore:

1. Set the cookie with `HttpOnly`, `Secure`, `SameSite=Strict` and a `Path` that
   covers only the refresh and logout addresses.
2. Refuse refresh and logout requests whose `Origin` is missing or not in
   `WEB_ORIGIN`, or switch CSRF tokens on for these addresses.
3. Allow credentials in the CORS rules, still for exact addresses only.
4. Test that a request from another website is refused.

The code scan reports the switched-off protection as `java/spring-disabled-csrf-protection`.
[Pipeline](pipeline.md#the-csrf-alert) says how to dismiss that alert, and when to
open it again.

### When the server is set up

- Only Cloudflare or our own proxy may reach the port of the API.
- Rate limits and logs need the address of the visitor. Trust forwarded headers
  only from the exact addresses of that proxy; never switch them on for everyone.
- HTTPS ends at the proxy. The proxy must redirect HTTP to HTTPS. HSTS covers
  only the address of the API, not its subdomains; decide that for the whole
  domain at the same time.
- Slow uploads must be limited at the proxy: the 10 seconds start again with
  every byte that arrives.

## The database today

Built in part 2.0: the tables that login will use, but no login yet. Tests against a real
PostgreSQL cover everything below. See [Data](architecture.md#data).

- **Only a hash of a refresh token is stored,** and the database refuses anything that is not
  32 bytes long. A copy of the database cannot be used to log in.
- **Passwords:** `users.password_hash` accepts only a value that starts like an Argon2id or
  BCrypt hash, with or without the `{id}` of Spring Security. A password that was not hashed
  cannot be stored by mistake. The hashing itself comes in part 2.1.
- **OTP codes are not in PostgreSQL.** They will be in Redis, with an expiry (part 2.2).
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

Open, for Phase 6 (deployment): a database user with fewer rights for the API. For now the
same user runs the migrations and uses the tables.

## The website today

Built in part 1.9. `web/src/proxy.ts` sends a Content Security Policy with every page, with a new
random nonce each time. Next.js puts the nonce on its own scripts, so a script that someone manages
to put into a page does not run. In production the policy is:

```text
default-src 'self'; script-src 'self' 'nonce-…' 'strict-dynamic'; style-src 'self' 'nonce-…';
style-src-attr 'unsafe-inline'; img-src 'self' data:; font-src 'self'; connect-src 'self';
object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none';
upgrade-insecure-requests
```

- Nothing is loaded from another website. A new outside service, such as Razorpay's checkout, must
  be added to the policy in `web/src/lib/content-security-policy.ts`, with a test.
- `style-src-attr 'unsafe-inline'` is there because `next/image` writes a `style` attribute on every
  image. A style attribute cannot run code.
- `next dev` also allows `eval`, inline styles and its websocket; production never does.
- Because the nonce is new for every response, every page is rendered when it is requested. The
  pages are small and read no database, so this costs little. Do not cache the HTML at Cloudflare:
  every visitor would get the same nonce.
- `next.config.ts` adds `nosniff`, the referrer policy, `X-Frame-Options: DENY` and the permissions
  policy to every address.
- Tests check the policy and the headers. Every public page was also opened in Chrome, in a
  production build, without a single violation.

## Man-in-the-middle

- [ ] HTTPS everywhere, TLS 1.2 or newer, with HSTS
  (the API sends HSTS; HTTPS comes with the server)
- [ ] Certificate pinning in the Android and iOS apps

## DDoS and DoS floods

- [ ] Cloudflare in front of every public address
- [ ] Rate limits per IP and per user (needs Redis)
- [ ] Request timeouts (the API closes silent connections; slow uploads are open)

## OTP and password guessing

- [ ] Cool-down after 5 attempts (`users` has `failed_login_count` and `locked_until` since
  part 2.0; nothing uses them yet)
- [ ] OTP expires in 5 minutes
- [ ] Passwords hashed with Argon2 or BCrypt (since part 2.0 the database refuses any other
  value; nothing hashes passwords yet)

## Stolen sessions

- [ ] Access tokens last 15 minutes
- [ ] Refresh tokens rotate on use (the `sessions` table is ready for it since part 2.0: token
  hash, family and `replaced_by`)
- [ ] Secure cookies on web; Keychain or Keystore on phones

## Viewing other people's bookings

- [ ] Every request checks ownership
- [ ] Random internal IDs instead of counting numbers (users and sessions since part 2.0;
  bookings do not exist yet)

## Price or payment tampering

- [ ] Totals calculated only on the server
- [ ] Bookings confirmed only by Razorpay's signed webhook

## SQL injection and XSS

- [ ] Parameterised queries (the queries of part 2.0 are; there is no input from users yet)
- [ ] Input validation and output escaping (the API has the error format for it,
  but no input yet)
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
  GitHub refuses a push with a key it recognises; the servers do not exist yet)
- [ ] Only framework versions that still receive security patches (Dependabot
  proposes updates every week, but does not warn when support ends)

## Data loss

- [ ] Encrypted daily backups
- [ ] Restore tested
- [ ] Audit log of every change (`audit_events` and `AuditLog` exist since part 2.0, for
  accounts and sessions only; nothing writes to it yet)
