# Deployments

One application, several places to run it. Every place uses the **same two images**
([`backend/Dockerfile`](../backend/Dockerfile), [`web/Dockerfile`](../web/Dockerfile)) and the
**same settings** ([deployment contract](../docs/deployment-contract.md)); only the files of this
folder and their documents differ.

| Folder | Platform | What runs where | Guide |
| --- | --- | --- | --- |
| [`staging/`](staging) | Oracle Cloud Always Free VM (arm64), Docker Compose | Caddy, website, API and Redis on the VM; PostgreSQL on Neon. Caddy sends `/api/*` to the API | [deploy-staging.md](../docs/deploy-staging.md) |
| [`render/`](render) | Render, free plan, Singapore | Website, API and Postgres on Render, Redis at Upstash (TLS). The website forwards `/api/*` to the API (`API_UPSTREAM_URL`) | [deploy-render.md](../docs/deploy-render.md) |

Other platforms (Railway, Fly.io, Koyeb, a VM elsewhere) need only a new folder here, see
[adding a platform](#adding-a-platform). No code changes.

## What moves, and what does not

| Part | Moves? | How |
| --- | --- | --- |
| The code and the images | nothing to move | Each platform builds the same commit of `develop` |
| PostgreSQL data | yes, if it matters | `pg_dump` and `pg_restore` ([below](#the-data)). Test data can also be left behind |
| Redis | no | Only OTP codes, rate limits and tickets of a few minutes. A student asks for a new code |
| `APP_PEPPER` | **yes, with the data** | The handover codes in the database are encrypted with a key made from it. A new database may get a new one |
| `JWT_SECRET` | optional | Copy it to keep everyone logged in; a new one only ends the logins |
| Razorpay keys | copy | The same test keys work everywhere |
| `RAZORPAY_WEBHOOK_SECRET` | copy, or change in Razorpay | It must equal the secret of the webhook in the Razorpay Dashboard |
| The address | changes | `SITE_URL`, `NEXT_PUBLIC_API_URL`, `WEB_ORIGIN` (and `API_UPSTREAM_URL`), the Razorpay webhook URL |

Only one place should be "the" staging at a time: Razorpay sends its webhooks to one URL, and two
databases would split the test data.

## Render → Oracle VM

1. **Prepare the VM** with [deploy-staging.md](../docs/deploy-staging.md), steps 1 to 8: the VM,
   its address (`STAGING_HOST`), the Neon database (or another PostgreSQL with TLS), the Razorpay
   keys. Do not deploy yet.
2. **The GitHub Environment `staging`** (step 9 there), with these values from Render's Dashboard
   (**ecr-staging-api → Environment**):

   | GitHub secret | From Render |
   | --- | --- |
   | `APP_PEPPER` | `APP_PEPPER` (if you move the data; otherwise `make-secrets.sh` makes a new one) |
   | `JWT_SECRET` | `JWT_SECRET` (optional) |
   | `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | the same names |
   | `RAZORPAY_WEBHOOK_SECRET` | the same name, or a new one typed into Razorpay in step 5 |
   | `REDIS_PASSWORD` | a new one from `make-secrets.sh`: the VM has its own Redis |
   | `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | from Neon, not from Render |

   The VM's `write-env.sh` accepts only the three `SPRING_DATASOURCE_*` values, not
   `DATABASE_URL`: that is fine, both are part of the contract.
3. **The data (optional):** copy it from Render into Neon with `pg_dump` and `pg_restore`
   ([below](#the-data)), into the empty Neon database, **before** the first deployment to the VM.
4. **Deploy:** **Actions → Deploy staging → Run workflow** (step 10 there), and check it (step 11).
5. **Razorpay:** change the webhook URL to `https://<STAGING_HOST>/api/v1/payments/razorpay/webhook`
   (same secret, or the new one).
6. **Stop Render:** suspend `ecr-staging-web` and `ecr-staging-api` (**Settings → Suspend**), or
   delete the four resources. Keep them suspended, not deleted, if you may come back soon; the free
   database still expires 30 days after it was created.

## Oracle VM → Render

1. Follow [deploy-render.md](../docs/deploy-render.md) up to step 6. To keep the data, restore it
   into the new Render database right after the Blueprint created it (step 11 there), and replace
   `APP_PEPPER` (and `JWT_SECRET`, if you like) on **ecr-staging-api → Environment** with the values
   of the GitHub Environment `staging` **before** the API's first start with that data. GitHub never
   shows a secret again: take them from your password manager, or from `/srv/ecr/.env` on the VM
   (`sudo cat /srv/ecr/.env`, then clear the terminal).
2. Copy the data from Neon: `pg_dump` with Neon's direct connection string (Neon allows connections
   from anywhere by default), `pg_restore` into Render's External Database URL, as in step 11 there.
3. **Razorpay:** change the webhook URL to
   `https://ecr-staging-web.onrender.com/api/v1/payments/razorpay/webhook`, and its secret to
   Render's `RAZORPAY_WEBHOOK_SECRET` (or set that variable to the old secret).
4. **Stop the VM's containers:**
   `ssh ubuntu@<ip> 'cd /srv/ecr && sudo docker compose --file compose.staging.yaml down'`. The VM
   and Neon may stay; the next **Deploy staging** starts it again.

## The data

Only for test data worth keeping. Use the PostgreSQL tools of the **major version of the target**
(19 for Render's database here, as in [`compose.yaml`](../compose.yaml); Neon's version for Neon).
Restore only into an **empty** database, before the API has started on it, because Flyway would
otherwise create the tables first:

```bash
# From the old database (Render: add your IP to the database's allow list first; see deploy-render.md step 11).
pg_dump --format=custom --no-owner --no-privileges --schema=public --file=ecr-staging.dump "<old URL>"
# Into the new, empty one.
pg_restore --no-owner --no-privileges --clean --if-exists --dbname="<new URL>" ecr-staging.dump
```

Both URLs are `postgresql://user:password@host/database?sslmode=require`. The table of Flyway's
migrations (`flyway_schema_history`) comes along, so the API on the new platform sees every migration
as done and runs only newer ones. Delete `ecr-staging.dump` afterwards: it holds phone numbers and
password hashes.

## The address

- A new address needs a **new website image**: `SITE_URL` and `NEXT_PUBLIC_API_URL` are written
  into the build. Render builds it itself; the VM's workflow builds it from `STAGING_HOST`.
- `WEB_ORIGIN` of the API is the same origin, exactly (no `/` at the end).
- With a domain of our own later, point its DNS (`A` record for the VM, `CNAME` to
  `<service>.onrender.com` after adding a custom domain on Render) and change these values; nothing
  else.

## Adding a platform

A checklist for a new folder `deploy/<platform>/` and its guide `docs/deploy-<platform>.md`:

1. **Images:** build `backend/Dockerfile` and `web/Dockerfile` from the root of the repository, or
   pull those of the Deploy staging workflow (GHCR, linux/arm64 only for now). No other Dockerfile.
2. **One origin:** either a reverse proxy in front (as Caddy on the VM) that sends `/api/*` to the
   API, or `API_UPSTREAM_URL` on the website with the API's **https** address. Check that
   `https://<site>/api/v1/health` answers `UP`.
3. **Variables:** every required one of the [contract](../docs/deployment-contract.md), nothing
   else. The database as `DATABASE_URL` or as the three `SPRING_DATASOURCE_*`; Redis as `REDIS_URL`
   or as the `SPRING_DATA_REDIS_*`. TLS to both, or a one-word private host in
   `APP_*_PLAINTEXT_HOSTS` only if the platform has a real private network.
4. **Secrets** only in the platform's secret store; never in the repository or in a build argument
   (some platforms pass variables to the build: the Dockerfiles use only the three of the website).
5. **Ports and health:** `PORT` (API `8080`, website `3000`), `SERVER_ADDRESS=0.0.0.0` and
   `HOSTNAME=0.0.0.0`; health checks `/api/v1/health` and `/robots.txt`, with a start period of at
   least 2 minutes on a small CPU.
6. **Memory:** at least 512 MB for the API. If the container cannot see its limit, set
   `JVM_MEMORY_LIMIT_MB`; on 512 MB also `SERVER_TOMCAT_THREADS_MAX=40`.
7. **Staging rules:** `APP_ENVIRONMENT=staging`, `STAGING=true` for the website, Razorpay test keys
   only, `APP_OTP_SENDER=log` only on staging.
8. **Client addresses:** find out what the API will see as the visitor's address (it reads only the
   connection, see [security](../docs/security.md#staging-on-render)) and write it in the guide.
9. **Deploy by hand** from `develop` (or `main`), never from a pull request.
10. **CI:** if the platform has a validator for its file, add a job (not required), as
    `Render Blueprint` in [`ci.yml`](../.github/workflows/ci.yml).
11. **Docs:** the guide, a line in the table at the top of this file, [architecture](../docs/architecture.md#hosting-until-launch)
    and [security](../docs/security.md).
