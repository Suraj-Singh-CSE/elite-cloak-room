# Deploying staging on Render (free)

A second home for the staging copy, while the Oracle VM ([deploying staging](deploy-staging.md))
has no free capacity: everything on Render's free plan, in Singapore. It is for **test data only**:
Razorpay in test mode, made-up students, sign-up codes read from the log.

The same two images as on the Oracle VM, with other settings only
([deployment contract](deployment-contract.md)); moving back and forth is in
[deploy/README.md](../deploy/README.md). What Render does and does not protect:
[security](security.md#staging-on-render).

Everything below is done in a web browser, on Windows or anything else. Nothing needs to be
installed, except for moving data (PostgreSQL's tools, step 11).

## How it fits together

```mermaid
flowchart LR
    Browser -->|"HTTPS, one origin"| Web
    Razorpay -->|"webhook, HTTPS"| Web
    subgraph Render["Render, Singapore (free)"]
        Web["ecr-staging-web<br/>website"] -->|"/api/* forwarded, HTTPS"| API["ecr-staging-api<br/>API"]
        API -->|"internet, TLS + password"| KV[("Upstash Redis<br/>Singapore")]
        API -->|"private network, TLS"| DB[("ecr-staging-db<br/>Postgres")]
    end
    API -->|HTTPS| RazorpayAPI[Razorpay API]
```

- **The browser uses one address only:** `https://ecr-staging-web.onrender.com`. It is `SITE_URL`,
  `NEXT_PUBLIC_API_URL` and the API's `WEB_ORIGIN`. The website passes every `/api/*` request on to
  the API on the server (`API_UPSTREAM_URL`). Two `onrender.com` addresses count as two different
  *sites* for the browser, so the refresh cookie (`SameSite=Strict`) would not be sent if the
  browser called the API's address itself.
- **Why the website uses the API's public https address:** on Render's free plan, a web service can
  *send* requests on the private network (to the database and the Key Value) but cannot *receive*
  them. So the API is reached the way a browser would, over HTTPS; only the API's way to its data
  stays private.
- **The API reaches Postgres and the Key Value over Render's private network,** which needs no
  address from the internet: both have an empty IP allow list, so nothing outside Render can
  connect. Postgres with TLS; the Key Value without TLS (Render does not document TLS for internal
  connections) but with a password, which the API insists on.
- The file: [`deploy/render/render.yaml`](../deploy/render/render.yaml), a Render *Blueprint*. The
  pipeline checks it against Render's JSON schema (`Render Blueprint`). Render's CLI checks more
  (references between the resources) but needs your Render login: after `render login`, run
  `render blueprints validate deploy/render/render.yaml` if you like.

## What the free plan gives (and takes)

From Render's documentation at the time of writing (render.com/docs/free and render.com/pricing):

| | Limit | What it means here |
| --- | --- | --- |
| Web services (website, API) | 512 MB of memory, a small share of a CPU | The API fits (350 to 372 MiB measured, [contract](deployment-contract.md#memory)) |
| Sleeping | Each web service sleeps after 15 minutes without requests; waking takes about a minute | The first visit after a pause is slow: see [cold starts](#cold-starts) |
| Hours | 750 free instance hours a month for the whole account, shared by both services; a sleeping service uses none | Two services awake all the time would use them up in about 15 days. Then every free service is suspended until the next month |
| Postgres | One free database per account, 1 GB, 256 MB of memory, 100 connections, **no backups** | **Expires 30 days after it is created**; 14 more days to upgrade, then Render deletes it with its data: see [step 10](#10-the-30-day-database) |
| Redis (Upstash free) | 256 MB, daily command limit, TLS | Far above staging's needs; Flush forgets the sign-up codes and the rate limits |
| Builds and traffic | Count against the account's monthly included minutes and bandwidth | If they run out: no new builds, or free services suspended, until the next month |
| Files | Ephemeral: lost on every deploy, restart and sleep | The images write nothing that must be kept |

Render may restart free services at any time and says not to use them for production.

## 1. What you need

- Your GitHub account, with access to this repository.
- The Razorpay test keys ([payments](payments.md#set-up-the-razorpay-dashboard-test-mode), steps
  1 to 3: **Test Mode**, **Generate Test Key**, automatic capture). The key id starts with
  `rzp_test_`. A live key is refused by the API.
- About 30 minutes. No card is needed for the free plan at the time of writing; if Render asks for
  one, nothing here costs money as long as every resource shows **Free**.

No secret needs to be made on your computer: Render generates `JWT_SECRET`, `APP_PEPPER` and
`RAZORPAY_WEBHOOK_SECRET` itself (base64 of 32 random bytes each) and shows them in the Dashboard.

## 2. Create the Render account

1. Open <https://render.com/> → **Get Started** → **GitHub**, and sign in with your GitHub account.
2. When GitHub asks which repositories Render may see, choose **Only select repositories** →
   `elite-cloak-room`. Render then reads this repository only; it never needs write access.

## 3. Create everything from the Blueprint

1. In the Render Dashboard: **New** → **Blueprint**.
2. Choose the repository `elite-cloak-room`, **Branch** `develop`.
3. **Blueprint Path:** `deploy/render/render.yaml` (it is not in the root, so type it).
4. **Blueprint Name:** `ecr-staging`.
5. Render lists what it will create. Check that there are exactly three, all **Free**, all in
   **Singapore**: `ecr-staging-web` and `ecr-staging-api` (web services), `ecr-staging-db`
   (Postgres). Redis comes from Upstash (step 5); create it first so its URL is at hand.
6. It asks for the three values marked `sync: false`:

   | Variable | Value |
   | --- | --- |
   | `RAZORPAY_KEY_ID` | the test key id, `rzp_test_...` |
   | `RAZORPAY_KEY_SECRET` | its secret |
   | `REDIS_URL` | the `rediss://` URL of the Upstash database (step 5) |

   Render asks for them only this once; later they are changed on the API's **Environment** page.
7. **Apply** (or **Deploy Blueprint**). Render creates the database, then builds
   both images from `develop`. The first build takes about 10 to 15 minutes.

## 4. Check the two addresses

Open each web service: its address is at the top, under the name.

- They should be `https://ecr-staging-web.onrender.com` and `https://ecr-staging-api.onrender.com`.
- **If Render gave another address** (the name was taken by someone else, so it added letters),
  change these and deploy again: on **ecr-staging-web → Environment**, `SITE_URL` and
  `NEXT_PUBLIC_API_URL` to the website's real address and `API_UPSTREAM_URL` to the API's; on
  **ecr-staging-api → Environment**, `WEB_ORIGIN` to the website's. Then **Manual Deploy → Clear
  build cache & deploy** on the website (its address is written into the build) and **Manual
  Deploy → Deploy latest commit** on the API. Change the same values in
  `deploy/render/render.yaml` in a pull request, so the next Blueprint sync does not undo it. Below,
  replace the addresses with yours.

## 5. Redis at Upstash (free, TLS)

A Render account has **one free Key Value** only, and it may already be used by another project. So
Redis comes from [Upstash](https://upstash.com)'s free plan, reached over the internet **with TLS
and a password** (the API refuses anything else):

1. **upstash.com → Sign up** (GitHub or Google) → **Create Database** (Redis). Name
   `ecr-staging`, type **Regional**, region **ap-southeast-1 (Singapore)**, plan **Free**,
   **Eviction off** (writes fail rather than forget codes). TLS is on by default.
2. On the database page, copy the **`rediss://` connection URL** (it starts with `rediss://default:`
   and contains the password). Never paste it into a chat or a file in the repository.
3. **ecr-staging-api → Environment → REDIS_URL** → paste it → **Save**. (If the Blueprint asked for it
   when you created it, it is already there.)
4. **ecr-staging-api → Manual Deploy → Deploy latest commit.**

The free plan's daily command and storage limits are far above what staging needs. A restart of the
Upstash database is not needed; to forget every code and limit, use **Data Browser → Flush**.

## 6. First deploy: is it up?

The API needs up to two minutes to start on the free CPU; Render waits for its health check
(`/api/v1/health`). Then, in a browser or in PowerShell:

```powershell
curl.exe -sS https://ecr-staging-api.onrender.com/api/v1/health     # {"status":"UP"}  (the API itself)
curl.exe -sS https://ecr-staging-web.onrender.com/api/v1/health     # {"status":"UP"}  (through the website)
curl.exe -sSI https://ecr-staging-web.onrender.com/                 # 200, x-robots-tag: noindex, nofollow
curl.exe -sS https://ecr-staging-web.onrender.com/robots.txt        # Disallow: /
```

(`curl.exe`, not `curl`: in Windows PowerShell `curl` is another command.) The second line is the
important one: it proves the forwarding. Open the website in a browser: a padlock, the home page,
no errors in the console (F12).

In the API's **Logs** you should see `The database settings come from DATABASE_URL.`, `The Redis
settings come from REDIS_URL (without TLS).`, a warning that Redis is reached without TLS because
`app.redis.plaintext-hosts` names it, `Running as staging` and `Started ApiApplication`. Flyway
creates the tables at the first start.

## 7. The Razorpay webhook

1. **ecr-staging-api** → **Environment** → `RAZORPAY_WEBHOOK_SECRET` → reveal and copy it.
2. In the Razorpay Dashboard, in **Test Mode**: **Account & Settings → Webhooks → Add New Webhook**
   ([payments](payments.md#set-up-the-razorpay-dashboard-test-mode), step 4):
   - **Webhook URL:** `https://ecr-staging-web.onrender.com/api/v1/payments/razorpay/webhook`
     (the **website's** address: the website forwards it with the exact bytes, so the signature
     still matches)
   - **Secret:** the value from step 1
   - **Active events:** `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid`,
     `refund.processed`

If the webhook reaches sleeping services, the first attempt may time out; Razorpay tries again
later. Wake both services before a test payment ([cold starts](#cold-starts)).

## 8. Sign up and make a test payment

1. Open the website (wake the API first: open its `/api/v1/health` address and wait for `UP`).
2. **Sign up** with a made-up name and a test phone number. The code is in the API's log:
   **ecr-staging-api → Logs**, search `Development OTP`. The line reads `Development OTP for
   +91********10 (SIGN_UP), valid for 300 s: 123456`. Only people with access to your Render account
   can read it; production refuses this sender.

   **Or use a test number** and skip the log: the Blueprint sets `APP_OTP_TEST_NUMBERS` to
   `+919000000001` to `+919000000005`. For these five numbers the code is always **`000000`**, for
   sign-up, login with a code and "Forgot password" alike, and nothing is written to the log. Type
   the number as `9000000001` (the website adds `+91`). Everything else is as for any number: a code
   works once and for 5 minutes, 5 wrong tries end it, a new code needs 30 seconds, and the hourly
   limits count. A test number must be signed up first before it can log in with a code. **Anyone
   who knows these numbers can log in to their accounts**, so put nothing real on them
   ([security](security.md#test-phone-numbers)). To change the list, edit the variable in the
   Dashboard (at most 10 numbers); production refuses it.
3. Book with the Basic plan and pay with a Razorpay
   [test card](https://razorpay.com/docs/payments/payments/test-card-details/) or UPI
   `success@razorpay`, as in [deploying staging](deploy-staging.md#13-sign-up-and-make-a-test-payment).
   In the API's log: `Razorpay webhook handled. type=payment.captured outcome=PROCESSED` and
   `Booking confirmed by webhook`.

**Rate limits per address:** the API sees every visitor with an address of Render's proxy, so all
testers share the limits per address, such as 10 sign-up codes an hour
([security](security.md#staging-on-render)). If they are used up, wait, or flush the Upstash database
(**Data Browser → Flush**), which forgets every limit and every code.

## 9. Later deployments and rollbacks

Nothing deploys by itself (`autoDeployTrigger: off`), so only what you choose from `develop` runs:

- **Deploy:** after a pull request is merged into `develop`, **Manual Deploy → Deploy latest
  commit**, first on **ecr-staging-api**, then on **ecr-staging-web**.
- **Blueprint changes:** a change of `deploy/render/render.yaml` merged into `develop` is applied
  by Render's Blueprint sync (on by default). Secrets marked `sync: false` are never changed by it.
- **Roll back:** the service's **Deploys** page → **Rollback** next to an earlier deploy →
  **Rollback to this deploy**. Builds of a free service are kept for 7 days. Flyway only moves
  forward: a migration of a newer commit stays in the database ([deploying
  staging](deploy-staging.md#14-roll-back)).

## 10. The 30-day database

A free Render Postgres **expires 30 days after it is created** (Render writes before that). It then
stops answering; after 14 more days Render deletes it with its data. One free database per account.
To keep going with a new one:

1. Before it expires, if the data matters: copy it with `pg_dump` (step 11). Test data usually does
   not matter.
2. **Delete** the old database: **ecr-staging-db → Settings → Delete Database**.
3. **Blueprints → ecr-staging → Manual sync** (or **Sync**): Render creates `ecr-staging-db` again,
   empty, with a new password, and links `DATABASE_URL` to it.
4. **ecr-staging-api → Manual Deploy → Deploy latest commit.** Flyway creates the tables. Restore
   the copy of step 1 now, before anyone signs up (step 11), then deploy once more.

Everyone has to sign up again on an empty database. `APP_PEPPER` stays the same, so a restored copy
keeps working (its handover codes are encrypted with a key made from it).

## 11. Copying the data (pg_dump and pg_restore)

For step 10, or to move to the Oracle VM ([deploy/README.md](../deploy/README.md)).

1. Install PostgreSQL's command-line tools, of the **major version of the database you restore
   into** (19 here): the Windows installer from <https://www.postgresql.org/download/windows/>,
   choosing only **Command Line Tools**. (Or with Docker: `docker run --rm -it -v
   "${PWD}:/work" -w /work postgres:19 bash`.)
2. Let your computer in for a moment: **ecr-staging-db → Info → Networking / Access Control → Add
   source**, your address as `x.x.x.x/32` (search "what is my IP"). Copy the **External Database
   URL** from the same page.
3. Export, in PowerShell (the quotes matter):

   ```powershell
   pg_dump --format=custom --no-owner --no-privileges --schema=public --file=ecr-staging.dump "<External Database URL>"
   ```

4. Restore into an **empty** database (before the API's first start there, or right after a new
   one was created and before anyone uses it):

   ```powershell
   pg_restore --no-owner --no-privileges --clean --if-exists --dbname="<URL of the target>" ecr-staging.dump
   ```

   For Neon, use its *direct* connection string (pooling off), with `?sslmode=require`.
5. Remove your address from the allow list again (the next Blueprint sync also resets it to
   empty), and delete `ecr-staging.dump` when it is not needed: it holds phone numbers and hashes.

## Cold starts

Each web service sleeps after 15 minutes without requests and needs about a minute to wake; the API
then needs up to two more minutes to start on the free CPU (measured: about 2 minutes with 0.1 CPU,
[contract](deployment-contract.md#memory)). The website asks the API with a 60-second limit and
answers `504` after it; the browser gives up after 20 seconds and shows that the server could not
be reached. So, before testing:

1. Open `https://ecr-staging-api.onrender.com/api/v1/health` and wait for `{"status":"UP"}`.
2. Then open the website.

Keeping them awake with an outside "pinger" would use up the 750 hours in about two weeks: don't.

## Stop or remove everything

- **Pause:** each service → **Settings → Suspend**. Suspended services use no hours.
- **A leaked secret:** on **ecr-staging-api → Environment**, give it a new value (`JWT_SECRET` and
  `APP_PEPPER`: base64 or hex of 32 random bytes, for example from PowerShell
  `$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)`;
  Razorpay: a new test key; Redis: **Reset password** in Upstash, paste the new URL into `REDIS_URL`, then deploy the
  API). A new `JWT_SECRET` ends every login; a new `APP_PEPPER` breaks the stored handover codes.
- **Remove it all:** delete the webhook in Razorpay; in Render, delete the three resources (and the Upstash database) (the
  Blueprint's page lists them) and then the Blueprint; in GitHub, **Settings → Applications →
  Render → Configure** to remove its access.

## If something goes wrong

| What you see | Look at |
| --- | --- |
| The Blueprint is refused | The Blueprint Path must be `deploy/render/render.yaml`. One free Postgres per account: delete an old one first. Redis is at Upstash, not Render |
| API log: `Redis has no password` | Step 5 |
| API log: `APPLICATION FAILED TO START` | The reason and what to change follow it. `DATABASE_URL and SPRING_DATASOURCE_URL are both set`: remove the second one |
| API log: `Online payment is switched on (features.onlinePayment), but ...` | `RAZORPAY_KEY_ID` and `RAZORPAY_KEY_SECRET` (a test key) on the API's Environment page, then deploy |
| Website log: `API_UPSTREAM_URL must use https://` and it stops | `API_UPSTREAM_URL` must be `https://<api>.onrender.com`, without a path |
| `/api/v1/health` on the website answers 404 | `API_UPSTREAM_URL` is empty on the website |
| It answers 502 or 504 | The API is asleep, starting, or failed: look at its page and log |
| Sign-up answers 403 | `WEB_ORIGIN` of the API is not exactly the website's address (step 4) |
| 429 `too-many-attempts` | The shared limits per address (step 8) |
| The database answers nothing after a month | Step 10 |
| Every service suspended | The 750 free hours or the bandwidth of the month are used up; it starts again next month |
