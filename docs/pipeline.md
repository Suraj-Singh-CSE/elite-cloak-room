# Pipeline

GitHub Actions checks every pull request, and `main` and `develop` after every
change. These checks only check; nothing is published or deployed. Deploying to the staging server
is a separate workflow that runs only when started by hand.

| File | Contents |
| --- | --- |
| [`ci.yml`](../.github/workflows/ci.yml) | Build, lint and tests; the staging files and both container images |
| [`deploy-staging.yml`](../.github/workflows/deploy-staging.yml) | By hand only: builds the images for arm64 and deploys a commit of `develop` or `main` to the staging server ([deploying staging](deploy-staging.md)) |
| [`security.yml`](../.github/workflows/security.yml) | Code, library and secret scans, also every Monday |
| [`dependabot.yml`](../.github/dependabot.yml) | Weekly pull requests with new versions |

## What each check does

| Check | Fails when |
| --- | --- |
| `Website` | A setting is not valid, lint or types have a problem, a test fails, or the website does not build |
| `Backend` | The Java code gives a warning, a test fails, or the format is wrong |
| `Local services` | PostgreSQL or Redis does not start, or `npm run services:check` finds a problem |
| `Staging files` | A script of `deploy/staging` or `backend/docker` has a shellcheck warning, the compose file or the Caddyfile is not valid with the settings the deploy workflow writes, a port other than Caddy's 80 and 443 is published, or Docker's signing key has another fingerprint than `bootstrap.sh` expects |
| `Image (api)`, `Image (web)` | An image does not build (amd64 here; the deploy workflow builds arm64), runs as root, the API starts without `APP_ENVIRONMENT`, the API's JVM settings for 512 MB or 1.5 GB change ([contract](deployment-contract.md#memory)), the website does not answer read-only with `noindex`, or it does not forward `/api/` exactly when `API_UPSTREAM_URL` is set (and refuses an `http://` one) |
| `Render Blueprint` | [`deploy/render/render.yaml`](../deploy/render/render.yaml) does not match Render's published JSON schema (names, types and allowed values; not whether a referenced resource exists, which Render checks when the Blueprint is applied) |
| `Code scan (javascript-typescript)` | CodeQL could not scan the website and the settings package |
| `Code scan (java-kotlin)` | CodeQL could not scan the backend |
| `Code scan (actions)` | CodeQL could not scan the pipeline itself |
| `CodeQL` | A code scan found a **new** problem of high severity, or an error, in a pull request |
| `Library scan` | A library has a known vulnerability, also a library of a library, or one used only for tests |
| `Secret scan` | A commit of any branch, or a file, contains something that looks like a password or key |

`Staging files`, the two `Image` checks and `Render Blueprint` are not required: they guard the
staging deployments, and a red one is fixed before the next deployment. `Render Blueprint` downloads
Render's schema in each run, so a failure can also be a change on Render's side: read its log first.

The `Code scan` checks are green when they have run, even if they found
something. GitHub adds the `CodeQL` check with the findings by itself.

The weekly run covers only `main`, the default branch. In a public repository,
GitHub stops it after 60 days without activity; switch it on again under
**Actions → Security**.

## When a check fails

Open the check in the pull request; the red step has the reason.

- **Website or Backend:** run the same command on your computer (see below). For
  the Java format, `./mvnw spotless:apply` repairs it. The backend tests start PostgreSQL
  in Docker with Testcontainers; without Docker, see
  [database tests](local-services.md#database-tests).
- **Local services:** the step "Show what went wrong" has the logs. The most
  common reason is a new image version in `compose.yaml`.
- **Code scan:** the findings are under **Security → Code scanning**. Fix the
  code. Dismiss an alert only if it is wrong or accepted on purpose, and write the
  reason in the comment.
- **Library scan:** the table names the library, its version and the version that
  fixes it. Update it. For a library of a library, update the one that brings it
  in: `npm explain <name>`, or `./mvnw dependency:tree` in `backend`. If there is no
  fix yet, see below.
- **Secret scan:** see below.

A check can fail without a change of yours, because a vulnerability became known
today. That is on purpose.

### A leaked password or key

1. **Make a new key at the service and switch the old one off.** This comes first.
   The repository is public, so treat the key as stolen.
2. Remove it from the files, and read it from an environment variable instead.
3. The check stays red, because the key is still in the history. After step 1 it is
   harmless: put the fingerprint from the log in a file named `.gitleaksignore` in
   the root, with the reason in a `#` line above it.

If it was never a real key, only step 3 is needed. There are no exceptions now.

GitHub also looks for keys by itself, and refuses a push that contains one it
recognises. Do not choose "allow" there, unless you know that the key is not real.

### A vulnerable library without a fix

If it cannot harm us, add an exception to a new file `osv-scanner.toml` in the root:

```toml
[[IgnoredVulns]]
id = "GHSA-xxxx-xxxx-xxxx"
effectiveUntil = 2027-01-31
reason = "Why it cannot harm us"
```

Then add `--config=osv-scanner.toml` under `scan-args` in `security.yml`. After
the date the check fails again.

### The CSRF alert

The scan of the backend reports "Disabled Spring CSRF protection"
(`java/spring-disabled-csrf-protection`). Spring's CSRF tokens are off on purpose:
since part 2.1 the one cookie that logs in, the refresh cookie, is protected in
another way, described in the [security checklist](security.md#csrf).

1. Check that the alert points to `SecurityConfiguration.java`, and that it is the
   only one of this kind.
2. Choose **Dismiss alert → Won't fix**, with the comment "CSRF tokens are not
   needed: the access token is sent in the Authorization header, and every address
   under /api/v1/auth, the only path the refresh cookie is sent to or set from,
   refuses any Origin that is not in WEB_ORIGIN. The cookie is SameSite=Strict.
   AttackScenariosTest checks it. See CSRF in docs/security.md".
3. Open it again if another cookie ever logs a user in, or if an address that reads
   or sets the refresh cookie is added outside `/api/v1/auth`, where the Origin check
   does not reach.

Until part 2.1 the alert was dismissed with the comment "No cookie logs a user in";
that reason no longer holds, so it is dismissed again with the one above.

The rule itself stays on, so it still reports any other place that switches the
protection off.

## Require the checks

Until this is set, a red check does not stop anyone from merging. Do it once, after
the pipeline has run, because GitHub offers only names it has seen:

1. **Settings → Rules → Rulesets → New branch ruleset**. Name it "Checks", set it to
   **Active** and add the branches `main` and `develop`.
2. Switch on **Require a pull request before merging**. With one person on the
   project, leave the number of approvals at 0.
3. Switch on **Require status checks to pass** and add these eight:

   - `Website`
   - `Backend`
   - `Local services`
   - `Code scan (javascript-typescript)`
   - `Code scan (java-kotlin)`
   - `Code scan (actions)`
   - `Library scan`
   - `Secret scan`

4. Switch on **Require code scanning results** and add CodeQL. This blocks new
   findings.
5. Leave **Block force pushes** and **Restrict deletions** on.

The names come from the workflow files. When a name changes there, change it here
and in the ruleset too, or every pull request waits for a check that never comes.

Under **Settings → Advanced Security**, the "default setup" of CodeQL must stay
off. GitHub refuses the results of our own scan while it is on.

## Run the same on your computer

In the root of the repository, with the version of Node.js in `.nvmrc`:

```bash
npm ci
npm run check:config
npm run lint
npm run typecheck
npm test
npm run build
```

In `backend` (Windows: `.\mvnw.cmd`):

```bash
./mvnw clean verify
```

PostgreSQL and Redis, with a `.env` file (see [Local services](local-services.md)):

```bash
npm run services:start
npm run services:check
npm run services:stop
```

The library scan, with [OSV-Scanner](https://google.github.io/osv-scanner/installation/).
Run the first command in `backend` and the second in the root:

```bash
./mvnw cyclonedx:makeBom "-DincludeTestScope=true"
osv-scanner --no-ignore --lockfile=package-lock.json --lockfile=backend/target/bom.json
```

The secret scan, with [Gitleaks](https://github.com/gitleaks/gitleaks#installing):

```bash
gitleaks git --redact --verbose
```

The code scan is easiest on GitHub: open a pull request.

## Updates by Dependabot

Every Monday, Dependabot opens pull requests against `develop`: one for all small
updates of each kind, and one for each major version. Read the release notes and
merge when the checks are green. Three things need attention:

- **An image in `compose.yaml`:** also change the table in
  [`local-services.md`](local-services.md).
- **A version that is held back:** Spring Boot, springdoc, TypeScript, the Node.js
  types and PostgreSQL. The reasons are in `dependabot.yml`. Update them by hand when
  the reason is gone.
- **A security update** goes to `main`, if these are switched on in the settings of
  the repository. Change its base branch to `develop` before merging, or bring the
  same update into `develop`.

Dependabot does not update Node.js (`.nvmrc`), Java or Gitleaks (`security.yml`).

## How it is protected

- The checks can only read the repository. Only the code scan may also write, and
  only its findings.
- They use no secrets, so they also work for pull requests from other people and
  from Dependabot. Only `deploy-staging.yml` uses secrets, those of the Environment `staging`; it
  never runs for pull requests and deploys only commits of `develop` or `main`. Its build job may
  push packages, its deploy job only read them. The passwords of PostgreSQL and Redis are random in each run.
- Every action is pinned to the full ID of a commit, with the version next to it.
  When you add one, take the ID from `git ls-remote --tags`. If there is a line with
  `^{}` for that version, use the ID on that line: the other one is not a commit.
