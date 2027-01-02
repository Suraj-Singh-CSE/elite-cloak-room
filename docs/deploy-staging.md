# Deploying the staging server

The staging server is a copy of the service on the internet, for testing only: a real HTTPS
address, a real Razorpay **test-mode** payment confirmed by Razorpay's webhook, and sign-up with OTP
codes that are read from the server's log. It costs nothing: an Oracle Cloud Always Free VM, a Neon
free database, a free `sslip.io` address and GitHub's free runners.

**Only test data.** No real student, phone number or payment belongs on staging. What it protects
and what it does not: [security](security.md#staging-today).

Nothing here is automatic. The first time takes about an hour; every later deployment is one click
(step 10).

The same images and settings also run on Render's free plan ([deploying on Render](deploy-render.md)),
and every setting is listed in the [deployment contract](deployment-contract.md); how to move
between the two is in [deploy/README.md](../deploy/README.md).

## How it fits together

```mermaid
flowchart LR
    Browser -->|"HTTPS 443 (80 redirects)"| Caddy
    Razorpay -->|"webhook, HTTPS"| Caddy
    subgraph VM["Oracle Cloud VM (Ubuntu 24.04, arm64)"]
        Caddy -->|"/api/*"| API["api :8080"]
        Caddy -->|"everything else"| Web["web :3000"]
        API --> Redis["redis :6379"]
    end
    API -->|"TLS, sslmode=require"| Neon[(Neon PostgreSQL)]
    API -->|HTTPS| RazorpayAPI[Razorpay API]
    GitHub[GitHub Actions] -->|"SSH 22, pinned host key"| VM
```

- **One address for everything:** `https://<STAGING_HOST>/` is the website and
  `https://<STAGING_HOST>/api/` the API. So `WEB_ORIGIN`, `NEXT_PUBLIC_API_URL` and `SITE_URL` are all
  `https://<STAGING_HOST>`. A separate `api.` address could count as another *site* on a free
  address like `<ip>.sslip.io`, and the refresh cookie (`SameSite=Strict`) would not be sent.
- **Only Caddy is reachable from the internet** (ports 80 and 443). It gets the certificate from
  Let's Encrypt by itself, redirects HTTP to HTTPS, compresses, limits request bodies to 1 MB and
  slow clients, sends HSTS for one day and `X-Robots-Tag: noindex, nofollow`, and caches nothing.
- The files: [`deploy/staging/compose.staging.yaml`](../deploy/staging/compose.staging.yaml),
  [`deploy/staging/Caddyfile`](../deploy/staging/Caddyfile), the images from
  [`backend/Dockerfile`](../backend/Dockerfile) and [`web/Dockerfile`](../web/Dockerfile), and the
  workflow [`deploy-staging.yml`](../.github/workflows/deploy-staging.yml).

| Container | Image | Listens on | Networks | Reaches the internet |
| --- | --- | --- | --- | --- |
| `caddy` | `caddy:2.11.9-alpine` | 80 and 443, published on the VM | `front`, `egress` | yes (Let's Encrypt) |
| `web` | `ghcr.io/<owner>/elite-cloak-room-web:<commit>` | 3000, not published | `front` | no |
| `api` | `ghcr.io/<owner>/elite-cloak-room-api:<commit>` | 8080, not published | `front`, `egress`, `data` | yes (Neon, Razorpay) |
| `redis` | `redis:8.12.2-trixie` | 6379, not published | `data` | no |

`front` and `data` are internal Docker networks: nothing on them can reach the internet, and only the
containers listed can reach each other. Every container has a read-only file system, no Linux
capabilities (Caddy keeps only the one to open ports 80 and 443), `no-new-privileges`, limits for
memory, CPU and processes, log rotation, and starts again after a crash or a reboot of the VM.

Redis keeps nothing on disk: it holds only OTP codes, rate limits and one-time tickets that expire
within minutes ([Redis](architecture.md#redis)). After a restart a student asks for a new code; no
copy of them is left on the disk. The API reaches it by its name `redis` without TLS, which the
API allows only because `APP_REDIS_PLAINTEXT_HOSTS=redis` names it, and only a one-word name of a
Docker network can be named there.

## 1. What you need

- A GitHub account with admin rights on this repository.
- A computer with `ssh`, `scp` and `openssl` (Linux, macOS, or Windows with WSL or Git Bash).
- A card for Oracle's identity check (Always Free is not charged) and a Razorpay account (test mode
  needs no documents).

## 2. Create the Oracle Cloud account

1. Sign up at <https://www.oracle.com/cloud/free/>.
2. **Home region:** choose **India West (Mumbai)** or **India South (Hyderabad)**. It cannot be
   changed later, and the Always Free VM can only be created in the home region.
3. Oracle checks the card with a small amount that is given back. Stay on the Always Free resources
   below and nothing is charged.

## 3. Create the VM

In the Oracle Cloud console: **Compute → Instances → Create instance**. (The names of the menus are
those at the time of writing; Oracle moves them from time to time.)

1. **Name:** `ecr-staging`.
2. **Image:** **Canonical Ubuntu 24.04** (the full image, not "Minimal"). **Shape:** Ampere,
   **VM.Standard.A1.Flex**, **2 OCPUs and 12 GB** of memory. If Oracle answers "Out of capacity",
   try another availability domain, try again later, or take **1 OCPU and 6 GB**: the memory limits
   in the compose file fit both.
3. **Networking:** create a new virtual cloud network with a **public subnet**, and **assign a public
   IPv4 address**.
4. **SSH keys:** upload the public key you use yourself (for example `~/.ssh/id_ed25519.pub`; make one
   with `ssh-keygen -t ed25519` if you have none). This is for you, as the user `ubuntu`. The key
   for GitHub comes in step 5.
5. **Boot volume:** the default (about 50 GB) is enough and within Always Free.
6. Create it, wait until it is *Running*, and note its **public IP address**, below `203.0.113.10`.

The address stays the same while the VM exists, also after a reboot. If you ever delete and create
the VM again, it changes, and so do `STAGING_HOST`, `STAGING_SSH_HOST` and `STAGING_SSH_KNOWN_HOSTS`.
Oracle may stop an Always Free VM that stays almost idle for a week; start it again in the console
if that happens.

## 4. Open ports 80 and 443 in Oracle's network

**Networking → Virtual cloud networks →** your network **→ Security → Security lists → Default
security list → Add ingress rules.** Add two rules, both with *Source CIDR* `0.0.0.0/0`, *IP
protocol* TCP and *Destination port range* `80` and `443`. Leave the rule for port 22 as it is:
GitHub's runners connect from many addresses, so SSH stays open, with keys only (step 5).

The VM has a firewall of its own as well; step 5 opens the same two ports there.

## 5. Prepare the VM with `bootstrap.sh`

[`deploy/staging/bootstrap.sh`](../deploy/staging/bootstrap.sh) installs Docker, creates the user
`deploy` for GitHub, and closes the VM. It can be run again at any time.

1. On your computer, make a key pair only for the deployment, **without a passphrase** (GitHub must
   use it on its own):

   ```bash
   ssh-keygen -t ed25519 -f ~/.ssh/ecr-staging-deploy -C ecr-staging-deploy -N ""
   ```

   `~/.ssh/ecr-staging-deploy` is the private key (later the secret `STAGING_SSH_KEY`);
   `~/.ssh/ecr-staging-deploy.pub` is the public key for the VM.

2. In the root of this repository, copy the script and the public key to the VM, and run it as
   `ubuntu` (replace the address):

   ```bash
   scp deploy/staging/bootstrap.sh ~/.ssh/ecr-staging-deploy.pub ubuntu@203.0.113.10:
   ssh ubuntu@203.0.113.10 'bash bootstrap.sh "$(cat ecr-staging-deploy.pub)" 203.0.113.10'
   ```

   The first `ssh` asks whether to trust the VM's key: answer `yes`.

What it does:

- Docker Engine and the Compose plugin from Docker's own repository, after checking the
  fingerprint of Docker's signing key; log rotation and `no-new-privileges` for every container.
- The user `deploy`, in the group `docker`, without a password, with only the key of step 1 and the
  option `restrict` (no port forwarding, no terminal). Being in the group `docker` is as powerful
  as root on this VM: keep the private key only in GitHub.
- SSH: keys only, no password login, no root login, only the users `ubuntu` and `deploy`, no
  forwarding. Checked with `sshd -t` before it is used.
- The VM's firewall: TCP 80 and 443 are added next to SSH; everything else stays refused. On Oracle's
  Ubuntu images this is `/etc/iptables/rules.v4` (Oracle warns that UFW can stop these VMs from
  booting); on another Ubuntu, UFW.
- fail2ban: an address with 5 failed SSH logins in 10 minutes waits an hour.
- unattended-upgrades: Ubuntu's security updates every day. A kernel update needs `sudo reboot`; the
  containers start again by themselves.
- `/srv/ecr`, owned by `deploy`, for the compose file and the settings.

At the end it prints the fingerprint of the VM's host key and a line such as
`203.0.113.10 ssh-ed25519 AAAA...`: that line is the secret `STAGING_SSH_KNOWN_HOSTS`. GitHub
connects only to a server with exactly this key.

Check that the deployment key works: `ssh -i ~/.ssh/ecr-staging-deploy deploy@203.0.113.10 docker version`.

## 6. Choose the address: `STAGING_HOST`

[sslip.io](https://sslip.io/) answers every name that contains an IP address with that address, so
the VM gets a name without buying a domain. Write the IP address with dashes:

```text
203-0-113-10.sslip.io
```

Check it: `nslookup 203-0-113-10.sslip.io` must answer `203.0.113.10`. This name is the variable
`STAGING_HOST`, without `https://` and without a `/`.

**A real domain later:** point an `A` record such as `staging.example.com` to the IP address and set
`STAGING_HOST=staging.example.com`. Nothing else changes; the next deployment gets its certificate.

**Production later** may use two addresses, such as `https://www.example.com` (website) and
`https://api.example.com` (API): they are the same *site* because they share the registered domain,
so the cookie still works. Then `SITE_URL=https://www.example.com`,
`NEXT_PUBLIC_API_URL=https://api.example.com` and `WEB_ORIGIN=https://www.example.com`, and Caddy
gets one site block per address. With Cloudflare in front, never cache the HTML (every page has its
own CSP nonce), and the API must trust the forwarded client address from Cloudflare's and Caddy's
addresses only (Phase 6, see [security](security.md#when-the-server-is-set-up)).

## 7. Create the Neon database

1. Sign up at <https://neon.com/> and create a project.
2. **Region:** **AWS Asia Pacific 1 (Singapore)**, `aws-ap-southeast-1`, the nearest to India; Neon
   has no region in India. It cannot be changed later.
3. **PostgreSQL version:** the same major version as [`compose.yaml`](../compose.yaml) if Neon offers
   it, otherwise the newest it offers. The migrations work on PostgreSQL 16 and newer.
4. **Connect → Connection string**, with **connection pooling off**: the *direct* connection. Flyway
   runs the migrations at every start and needs a normal session, which Neon's pooler (PgBouncer in
   transaction mode) does not give. The API opens at most 5 connections and none while it is idle,
   so Neon's free compute can sleep.
5. Neon shows `postgresql://<user>:<password>@<host>/<database>?sslmode=require...`. Split it into
   three secrets:

   | Secret | Value |
   | --- | --- |
   | `SPRING_DATASOURCE_URL` | `jdbc:postgresql://<host>/<database>?sslmode=require` |
   | `SPRING_DATASOURCE_USERNAME` | `<user>` |
   | `SPRING_DATASOURCE_PASSWORD` | `<password>` |

   The address must not contain the user or the password, and must keep `sslmode=require`: the API
   refuses a database on another computer without TLS (`DatabaseUrlCheck`), and so does the
   workflow. The first start creates the tables.

## 8. Razorpay test keys

Follow [payments](payments.md#set-up-the-razorpay-dashboard-test-mode), steps 1 to 3: **Test Mode**,
**Generate Test Key**, automatic capture. The key id (`rzp_test_...`) is `RAZORPAY_KEY_ID`, its
secret `RAZORPAY_KEY_SECRET`. The webhook comes in step 12, once the address answers. A live key
(`rzp_live_...`) is refused by the workflow and by the API: staging never takes real money.

## 9. Fill in the GitHub Environment "staging"

1. Make the server secrets on your computer (nothing is written to a file):

   ```bash
   deploy/staging/make-secrets.sh
   # or, with a password for the whole site:
   deploy/staging/make-secrets.sh --basic-auth staging
   ```

2. In GitHub: **Settings → Environments → New environment**, name it **`staging`**. Under
   **Deployment branches and tags** choose *Selected branches and tags* and add `develop` and
   `main`, so the secrets are only used by the workflow of those branches. *Required reviewers* is
   optional: with it, GitHub asks you to approve the two jobs that use the Environment.
3. Add these under **Environment variables** (not secret):

   | Variable | Value | From |
   | --- | --- | --- |
   | `STAGING_HOST` | `203-0-113-10.sslip.io` | step 6 |
   | `APP_STAGING_FEATURE_OVERRIDES` | `onlinePayment` | switches online payment on for staging only; settings.json keeps it off |
   | `STAGING_BASIC_AUTH_USER` | `staging` | optional, `make-secrets.sh --basic-auth` |

4. And these under **Environment secrets**:

   | Secret | Value | From |
   | --- | --- | --- |
   | `STAGING_SSH_HOST` | `203.0.113.10` | step 3 |
   | `STAGING_SSH_USER` | `deploy` | step 5 |
   | `STAGING_SSH_KEY` | the whole file `~/.ssh/ecr-staging-deploy`, with its `BEGIN` and `END` lines | step 5 |
   | `STAGING_SSH_KNOWN_HOSTS` | the line `203.0.113.10 ssh-ed25519 AAAA...` | end of `bootstrap.sh` |
   | `SPRING_DATASOURCE_URL` | `jdbc:postgresql://<host>/<database>?sslmode=require` | step 7 |
   | `SPRING_DATASOURCE_USERNAME` | Neon's user | step 7 |
   | `SPRING_DATASOURCE_PASSWORD` | Neon's password | step 7 |
   | `JWT_SECRET` | | `make-secrets.sh` |
   | `APP_PEPPER` | | `make-secrets.sh` |
   | `REDIS_PASSWORD` | | `make-secrets.sh` |
   | `RAZORPAY_WEBHOOK_SECRET` | | `make-secrets.sh`; also typed into Razorpay in step 12 |
   | `RAZORPAY_KEY_ID` | `rzp_test_...` | step 8 |
   | `RAZORPAY_KEY_SECRET` | | step 8 |
   | `STAGING_BASIC_AUTH_HASH` | the bcrypt hash | optional, `make-secrets.sh --basic-auth` |

No password for the image registry is needed: the workflow pushes and pulls with its own token,
which ends with the run, and the server forgets it after the pull. Keep the basic-auth *password*
(not the hash) in a password manager; GitHub never needs it.

## 10. Deploy

**Actions → Deploy staging → Run workflow**, *Use workflow from* `develop`, *ref* `develop` (or
a tag or a commit that is on `develop` or `main`). The first run takes about 15 minutes.

| Job | Permissions | What it does |
| --- | --- | --- |
| Resolve the commit | `contents: read` | Finds the commit and refuses one that is not on `develop` or `main` |
| Build the api / web image | `contents: read`, `packages: write` | Builds for `linux/arm64` on GitHub's arm64 runner (no emulation) and pushes `ghcr.io/<owner>/elite-cloak-room-{api,web}:<commit SHA>`. The website is built with `SITE_URL` and `NEXT_PUBLIC_API_URL` = `https://<STAGING_HOST>` and `STAGING=true` |
| Deploy to the staging server | `contents: read`, `packages: read` | SSH with the pinned host key; copies the compose file, the Caddyfile and `remote-deploy.sh` to `/srv/ecr`; writes `/srv/ecr/.env` (mode 600) from the secrets with [`write-env.sh`](../deploy/staging/write-env.sh), which checks every value; pulls, starts, waits until every container is healthy, and until `https://<STAGING_HOST>/api/v1/health` answers `UP` through Caddy |

The log shows only commit SHAs, container states and which security headers are present, never a
secret or a log line of the API. It never runs for pull requests. Two runs at once wait for each
other.

The images are private packages of your GitHub account. If the pull on the server fails with
`denied`, open **your profile → Packages → elite-cloak-room-api → Package settings → Manage Actions
access** and give this repository *Read* (and the same for `-web`).

## 11. Check it

```bash
curl -sS https://203-0-113-10.sslip.io/api/v1/health       # {"status":"UP"}
curl -sSI http://203-0-113-10.sslip.io/ | head -n 3        # 308, Location: https://...
curl -sSI https://203-0-113-10.sslip.io/                   # 200 (or 401 with the site password)
curl -sS https://203-0-113-10.sslip.io/robots.txt          # Disallow: /
```

The HTTPS answer must have `strict-transport-security: max-age=86400`,
`x-robots-tag: noindex, nofollow` and `content-security-policy` (without the site password). Open
the address in a browser: a padlock, the home page, no errors in the console.

On the VM (as `ubuntu`, which needs `sudo` for Docker):

```bash
cd /srv/ecr
sudo docker compose --file compose.staging.yaml ps             # all running, web and api healthy
sudo docker compose --file compose.staging.yaml logs --tail 50 caddy
```

## 12. The Razorpay webhook

In the Razorpay Dashboard, in **Test Mode**: **Account & Settings → Webhooks → Add New Webhook**
([payments](payments.md#set-up-the-razorpay-dashboard-test-mode), step 4):

- **Webhook URL:** `https://203-0-113-10.sslip.io/api/v1/payments/razorpay/webhook`
- **Secret:** the value of `RAZORPAY_WEBHOOK_SECRET`
- **Active events:** `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid`,
  `refund.processed`
- **Automatic capture** on (step 3 there).

The site password, if set, does not cover this address: Razorpay cannot send one. The signature
protects it.

## 13. Sign up and make a test payment

1. Open the site, **Sign up** with a made-up name and a test phone number of yours.
2. There is no SMS provider: the API writes the code to its log. On the VM:

   ```bash
   sudo docker compose --file /srv/ecr/compose.staging.yaml logs --since 10m api | grep 'Development OTP'
   ```

   The line reads `Development OTP for +91********10 (SIGN_UP), valid for 300 s: 123456`. Anyone who
   can read this log could log in as anyone: this is why production refuses the log sender, and why
   the workflow never prints the API's log.
3. Book with the Basic plan up to step 5 and press **Pay**. Pay with a card from Razorpay's
   [test cards](https://razorpay.com/docs/payments/payments/test-card-details/) (any CVV, any date
   in the future, then **Success** on the test bank page) or with UPI and the test id
   `success@razorpay`.
4. The page shows "Confirming your payment…" until the webhook arrives, then the confirmation. In
   the log: `Razorpay webhook handled. type=payment.captured outcome=PROCESSED` and `Booking confirmed
   by webhook`:

   ```bash
   sudo docker compose --file /srv/ecr/compose.staging.yaml logs --since 10m api | grep -E 'webhook|confirmed'
   ```

   Razorpay's **Webhooks** page lists each delivery with the answer `200`.
5. Look at the browser console during the payment. If the real checkout needs an address that the
   Content Security Policy does not allow yet (such as `https://cdn.razorpay.com`), note it: it is
   added in `web/src/lib/content-security-policy.ts` with a test, in a pull request
   ([known limits](security.md#known-limits-after-phase-3)).

**Rate limits per address:** the API sees every visitor with the address of Caddy (see
[security](security.md#staging-today)), so all testers together share the limits per address, such
as 10 sign-up codes an hour. If they are used up, wait, or start Redis again, which forgets every
limit and every code: `sudo docker compose --file /srv/ecr/compose.staging.yaml restart redis`.

## 14. Roll back

Run **Deploy staging** again with the *ref* of an older commit of `develop` (its full or short SHA
from `git log` or the commit list on GitHub). Both images are built for that commit and started.

Flyway only moves forward: a migration that a newer commit ran stays in the database. An older API
starts with it as long as the tables still match its classes; if not, it stops with a Hibernate
error, and the way back is a new commit that fixes the problem.

## 15. Stop or remove everything

- **Stop the containers** (the certificates stay in the volume `caddy-data`):
  `ssh ubuntu@203.0.113.10 'cd /srv/ecr && sudo docker compose --file compose.staging.yaml down'`.
  The next deployment starts them again.
- **A leaked secret:** make a new value (`make-secrets.sh`, a new Razorpay key, Neon's *Reset
  password*, a new deployment key with `bootstrap.sh`), put it in GitHub, deploy again. A new
  `JWT_SECRET` ends every login.
- **Remove it all:** delete the webhook in Razorpay, terminate the VM in Oracle, delete the Neon
  project, delete the Environment `staging` in GitHub and the two packages under your profile.

## If something goes wrong

| What you see | Look at |
| --- | --- |
| The workflow: `Host key verification failed` | `STAGING_SSH_KNOWN_HOSTS` must be the line printed by `bootstrap.sh`, with the same address as `STAGING_SSH_HOST`. A new VM has a new key |
| The workflow: `Permission denied (publickey)` | `STAGING_SSH_KEY` must be the whole private key of step 5, and its `.pub` the one given to `bootstrap.sh` |
| The workflow: `write-env.sh: ... is not set` | The named secret or variable of the Environment `staging` |
| `a container did not become healthy` | `sudo docker compose --file /srv/ecr/compose.staging.yaml logs api`; an API that refuses its settings prints `APPLICATION FAILED TO START` with the reason and what to change |
| No certificate, the browser warns | Ports 80 and 443 in step 4 and on the VM; `... logs caddy`. Let's Encrypt must reach port 80 or 443 |
| `Out of capacity` when creating the VM | Another availability domain, later, or 1 OCPU and 6 GB |
| Payments answer 503 `payments-unavailable` | `APP_STAGING_FEATURE_OVERRIDES=onlinePayment` and the three Razorpay values |
| 429 `too-many-attempts` | The shared limits per address, see step 13 |
