# Security checklist

Taken from the "04 · Tech & Security" design board. An item is ticked only
when it is built and tested. Nothing is implemented yet.

## Man-in-the-middle

- [ ] HTTPS everywhere, TLS 1.2 or newer, with HSTS
- [ ] Certificate pinning in the Android and iOS apps

## DDoS and DoS floods

- [ ] Cloudflare in front of every public address
- [ ] Rate limits per IP and per user
- [ ] Request timeouts

## OTP and password guessing

- [ ] Cool-down after 5 attempts
- [ ] OTP expires in 5 minutes
- [ ] Passwords hashed with Argon2 or BCrypt

## Stolen sessions

- [ ] Access tokens last 15 minutes
- [ ] Refresh tokens rotate on use
- [ ] Secure cookies on web; Keychain or Keystore on phones

## Viewing other people's bookings

- [ ] Every request checks ownership
- [ ] Random internal IDs instead of counting numbers

## Price or payment tampering

- [ ] Totals calculated only on the server
- [ ] Bookings confirmed only by Razorpay's signed webhook

## SQL injection and XSS

- [ ] Parameterised queries
- [ ] Input validation and output escaping
- [ ] Content Security Policy

## Admin account takeover

- [ ] Two-factor login
- [ ] Role-based access
- [ ] Admin panel restricted by IP or VPN

## Vulnerable libraries and leaked keys

- [ ] Code, library and secret scans on every pull request
- [ ] Secrets kept outside the code
- [ ] Only framework versions that still receive security patches

## Data loss

- [ ] Encrypted daily backups
- [ ] Restore tested
- [ ] Audit log of every change
