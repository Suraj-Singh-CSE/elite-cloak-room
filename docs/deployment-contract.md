# Deployment contract

What every deployment of Elite Cloak Room gets, on any platform: the Oracle VM
([deploy/staging](../deploy/staging), [deploying staging](deploy-staging.md)), Render
([deploy/render](../deploy/render), [deploying on Render](deploy-render.md)), or another one
([deploy/README.md](../deploy/README.md#adding-a-platform)).

- **The same two images everywhere:** [`backend/Dockerfile`](../backend/Dockerfile) (the API) and
  [`web/Dockerfile`](../web/Dockerfile) (the website), both built from the root of the repository.
- **Only configuration differs:** the environment variables and build arguments below. The code has
  no branch for a platform; everything that belongs to one platform lives in `deploy/<platform>/`
  and in its document.
- A value that is not valid stops the API or the website when it starts, with the reason and what
  to change (never with the secret itself). The platform then keeps the last good version running.

## The single-origin rule

The browser talks to **one origin only: the website's**. The refresh cookie
(`__Secure-ecr_refresh`, `SameSite=Strict`, `Path=/api/v1/auth`) and the Origin check of
`/api/v1/auth/**` depend on it: two addresses of *different sites* would lose the cookie. Two
`*.onrender.com` names are different sites, because `onrender.com` is on the
[Public Suffix List](https://publicsuffix.org/); so are the shared domains of many other platforms
(look yours up there).

So, on every platform, `SITE_URL`, `NEXT_PUBLIC_API_URL` and `WEB_ORIGIN` are the **same origin**,
the website's, such as `https://ecr-staging-web.onrender.com`, and `/api/*` on that origin reaches
the API in one of two ways:

| Way | Used by | How |
| --- | --- | --- |
| A reverse proxy in front of both | Oracle VM (Caddy), any VM with nginx or Caddy | The proxy sends `/api/*` to the API and everything else to the website. `API_UPSTREAM_URL` stays empty. |
| The website forwards | Render, and any platform that gives each service its own address | `API_UPSTREAM_URL` is the API's own https address; the website passes `/api/*` on, on the server ([`web/src/lib/api-upstream.ts`](../web/src/lib/api-upstream.ts)). |

The forwarding passes on the method, path and query, the raw body (the Razorpay webhook's
signature is over the exact bytes), `Origin`, `Cookie`, `Authorization`, `Content-Type`, `Accept`,
`User-Agent`, the Razorpay headers and `X-Request-Id`; it returns the status, every `Set-Cookie`
and the API's headers, and never caches (`Cache-Control: no-store` unless the API set its own). It
does not pass on `X-Forwarded-*`, `Forwarded`, `X-Real-IP` or the headers of a CDN (Cloudflare's
`CF-*`, `CDN-Loop`): the API ignores them anyway ([security](security.md#staging-on-render)).
Bodies over 1 MB are refused (413), as by Caddy; an API that does not answer within 60 seconds
gives 504, one that cannot be reached 502.

Production may instead use two addresses of **one registered domain**, such as `www.example.com`
and `api.example.com`: they are the same site, so the cookie still works
([deploying staging](deploy-staging.md#6-choose-the-address-staging_host)).

## The API image

Built with `docker build --file backend/Dockerfile .`; no build arguments. It runs as user `10001`
with a read-only file system (only `/tmp` is written).

| Variable | Required | Example | Secret | What it is |
| --- | --- | --- | --- | --- |
| `APP_ENVIRONMENT` | yes | `staging` | no | `staging` or `production` (`development` only with the `dev` profile). Some settings are allowed in one of them only (`Deployment`) |
| `APP_STAGING_FEATURE_OVERRIDES` | no | `onlinePayment` | no | Staging only: features of settings.json switched on for this server. Refused elsewhere |
| `SERVER_ADDRESS` | yes in a container | `0.0.0.0` | no | The API's own default is `127.0.0.1`, which nothing outside the container reaches |
| `PORT` or `SERVER_PORT` | no | `8080` | no | The port. `SERVER_PORT` wins over `PORT` (which most platforms set); default `8080` |
| `WEB_ORIGIN` | yes | `https://ecr-staging-web.onrender.com` | no | The website's origin, exactly (the single-origin rule). Several, separated by commas, only for production's own domains |
| `DATABASE_URL` | one of the two | `postgresql://user:password@host:5432/db` | **yes** | The single address that Render, Railway, Heroku and Neon give. Turned into a JDBC address with `sslmode=require` (below) |
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | one of the two | `jdbc:postgresql://host/db?sslmode=require` | the password | The same, as three values (the Oracle VM with Neon). The address holds no user or password |
| `APP_DATABASE_PLAINTEXT_HOSTS` | no | `db` | no | One-word names of database services on a private network that may be reached without TLS (below). Empty on Render and Oracle |
| `REDIS_URL` | one of the two | `rediss://user:password@host:6379` | **yes** | The single address of a platform's Redis or Valkey (Render Key Value, Upstash, Railway). `rediss://` is TLS |
| `SPRING_DATA_REDIS_HOST`, `_PORT`, `_PASSWORD`, `_SSL_ENABLED` (and `_USERNAME`) | one of the two | `redis`, `6379`, …, `true` | the password | The same, as separate values (the Oracle VM). `SPRING_DATA_REDIS_URL` is refused |
| `APP_REDIS_PLAINTEXT_HOSTS` | no | `redis` | no | One-word names of Redis services on a private network that may be reached without TLS (below) |
| `JWT_SECRET` | yes | base64 of 32 random bytes | **yes** | Signs access tokens. A new one ends every login |
| `JWT_SECRET_PREVIOUS` | no | | **yes** | The key before a change, for 15 minutes |
| `APP_PEPPER` | yes | 64 hex characters | **yes** | HMAC key of OTP codes, rate limits and handover codes. It **moves with the database**: the handover codes stored there are encrypted with a key derived from it |
| `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | with `onlinePayment` | `rzp_test_...` | the secret | Razorpay keys; test keys only outside production |
| `RAZORPAY_WEBHOOK_SECRET` | with `onlinePayment` | | **yes** | The secret typed into the webhook in the Razorpay Dashboard |
| `APP_OTP_SENDER`, `APP_OTP_ALLOW_LOG_SENDER` | no | `log`, `true` | no | Staging only, until there is an SMS provider: codes go to the API's log. Refused in production |
| `APP_OTP_TEST_NUMBERS` | no | `+919000000001,+919000000002` | no | Staging and development only: at most 10 Indian mobile numbers, separated by commas, whose OTP code is always `000000` and that get no message. Each entry must be a valid number (`+91` and 10 digits starting with 6 to 9; `9000000001` and `09000000001` are accepted too). Empty by default. **Refused in production:** the API does not start ([security](security.md#test-phone-numbers)) |
| `ACCESS_TOKEN_LIFETIME`, `REFRESH_TOKEN_LIFETIME` | no | `15m`, `30d` | no | Login lifetimes |
| `JVM_MEMORY_LIMIT_MB` | no | `512` | no | The memory the platform gives the API, when the container cannot see its own limit (below) |
| `JAVA_OPTS` | no | `-XX:MaxRAMPercentage=60` | no | Extra JVM flags; they come last, so they win |
| `SERVER_TOMCAT_THREADS_MAX` | no | `40` | no | Request threads; default 200. Fewer on 512 MB |
| `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` | no | `5` | no | Database connections; default 5 |

Never set on a server: `SPRING_PROFILES_ACTIVE=dev` (refused outside `development`).

### `DATABASE_URL`

`postgres://` or `postgresql://`, `user:password@host[:port]/database[?sslmode=...]`. The API
([`ConnectionUrls`](../backend/src/main/java/com/elitecloakroom/api/platform/ConnectionUrls.java))
makes `jdbc:postgresql://host[:port]/database?sslmode=require` of it and gives the user and the
password to the connection pool on their own, so they are never part of an address or the log:

- `sslmode` is kept when it is `require`, `verify-ca` or `verify-full`, added as `require` when it is
  missing, and refused when it is `disable`, `allow` or `prefer`. The exceptions are this computer
  (`localhost`, `127.0.0.1`, `::1`) and the one-word names of `APP_DATABASE_PLAINTEXT_HOSTS`, which
  get no `sslmode` unless the address asks for one.
- Other parameters (such as Neon's `channel_binding`) are not carried over; the log names them
  (never their values).
- One host only. Setting `DATABASE_URL` together with `SPRING_DATASOURCE_URL`, `_USERNAME` or
  `_PASSWORD` is refused, so it is always clear which one is used. A message names at most the
  host, never the user or the password.

Render's internal database connections support TLS (with certificates that cannot be verified, so
`require`), so Render needs no exception. The same check (`DatabaseUrlCheck`) still runs on the
result, as on the JDBC address of the Oracle VM.

### `REDIS_URL`

`redis://` (no TLS) or `rediss://` (TLS), `[user:]password@host[:port][/0-15]`, without parameters.
Split into host, port, user name, password, TLS and database number, then checked by the same rules
as the separate settings (`RedisConnectionCheck`): a password is required, and a host on another
computer needs TLS unless `APP_REDIS_PLAINTEXT_HOSTS` names it. Setting `REDIS_URL` together with
any `SPRING_DATA_REDIS_*` is refused.

### Plaintext on a private network

`APP_REDIS_PLAINTEXT_HOSTS` and `APP_DATABASE_PLAINTEXT_HOSTS` accept **one word** each (a DNS
label such as `redis` or `red-d1abc2`: no dot, no port, no IP address), so a host on the public
internet can never be named. They are for a service that the platform reaches over its own private
network:

- The Oracle VM: `APP_REDIS_PLAINTEXT_HOSTS=redis`, the container on the internal Docker network
  `data`. The traffic never leaves the VM.
- Render: nothing (Redis is at Upstash, over TLS).

### Memory

[`backend/docker/start.sh`](../backend/docker/start.sh) starts the JVM with settings that follow
the memory of the container (its cgroup limit, or `JVM_MEMORY_LIMIT_MB`):

| Memory | Settings |
| --- | --- |
| More than 1 GB (the Oracle VM: `mem_limit: 1536m`) | Heap 65 % of the memory (25 % at the start), the JVM's own choice of collector: as before |
| 1 GB or less (Render free: 512 MB) | Heap 50 %, Serial collector, the quick compiler only (`TieredStopAtLevel=1`), Metaspace at most 160 MB, compiled code 48 MB, direct buffers 32 MB, thread stacks 512 KB |

Always: stop on `OutOfMemoryError` (the platform starts it again), no performance files. Measured
on 2027-01-02 by running `start.sh` with the built jar on OpenJDK 21.0.13.1 (the version of the
image's base, not the image itself), `JVM_MEMORY_LIMIT_MB=512` and `SERVER_TOMCAT_THREADS_MAX=40`,
in a cgroup of 512 MB, against PostgreSQL 16 and Redis with a password, through `DATABASE_URL` and
`REDIS_URL`, as `APP_ENVIRONMENT=staging` with `onlinePayment` on; Flyway created every table:

| CPU | Flyway and start ("Started ApiApplication") | `/api/v1/health` answers `UP` | Memory (RSS) after start | Highest RSS after 12 sign-up requests and 300 health checks |
| --- | --- | --- | --- | --- |
| 0.1 CPU (cgroup quota) | 116 s | 125 s | 350 MiB | 372 MiB |
| 2 CPUs | 8.4 s | 9.3 s | 347 MiB | not measured |

So the API fits in 512 MB with about 140 MiB to spare, and a cold start on a very small share of a
CPU takes about two minutes. Render does not publish the CPU share of its free instances; expect
something between the two rows.

## The website image

Built with `docker build --file web/Dockerfile --build-arg SITE_URL=... --build-arg
NEXT_PUBLIC_API_URL=... --build-arg STAGING=true .`. It runs as user `node` with a read-only file
system (only `/tmp` and `/app/web/.next/cache` are written).

| Name | When | Required | Example | Secret | What it is |
| --- | --- | --- | --- | --- | --- |
| `SITE_URL` | build argument | yes | `https://ecr-staging-web.onrender.com` | no | The website's own origin: canonical links, sitemap, robots.txt |
| `NEXT_PUBLIC_API_URL` | build argument | yes | the same | no | Where the browser sends `/api/v1/...`, and `connect-src` of the Content Security Policy. The website's origin (the single-origin rule); `https://` in a production build |
| `STAGING` | build argument | no | `true` | no | `true` on staging: `noindex` everywhere, robots.txt disallows all. Anything but `true`, `false` or empty stops the build |
| `PORT` | run time | no | `3000` | no | The port; default `3000` |
| `HOSTNAME` | run time | yes in a container | `0.0.0.0` | no | The address to listen on. Docker sets `HOSTNAME` to the container's name, so the platform must set it |
| `API_UPSTREAM_URL` | run time | no | `https://ecr-staging-api.onrender.com` | no | When set, the website forwards `/api/*` to this origin. `https://` only (`http://` in development and for `localhost`), no path, no user or password. A wrong value stops the server at start. Empty: `/api/*` is a 404 on the website |

The three build arguments are written into the build, so each address needs its own image; none of
them is secret. `API_UPSTREAM_URL` is read when the server starts, so the same image works with or
without it.

## Ports and health checks

| Image | Port | Health check | Answer |
| --- | --- | --- | --- |
| API | `8080` (`PORT`, `SERVER_PORT`) | `GET /api/v1/health` | `200` with `{"status":"UP"}` |
| Website | `3000` (`PORT`) | `GET /robots.txt` | `200` (needs no page and no API, so a sleeping API does not fail it) |

Both images have a Docker `HEALTHCHECK` with these paths on their own port; platforms that do not
read it (Render) get the path in their own settings. The API can take up to two minutes to become
healthy on a very small CPU: give the check a start period of at least that.

## What a platform must give

- HTTPS in front of the website (and of the API, if the website forwards to it), HTTP redirected.
- One HTTP port per service; the API needs at least 512 MB.
- PostgreSQL 16 or newer with TLS, or on a private network; Redis 6 or newer (or Valkey) with a
  password, with TLS or on a private network.
- A way to keep secrets out of the repository (the platform's secret variables).
