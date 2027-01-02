# PostgreSQL and Redis on your own computer

[`compose.yaml`](../compose.yaml) runs both in Docker, for development only. The
backend uses PostgreSQL since part 2.0, and Redis since part 2.2. To set them up
the first time, see [Getting started](../README.md#postgresql-and-redis).

| | PostgreSQL | Redis |
| --- | --- | --- |
| Image | `postgres:19.0-trixie` | `redis:8.12.2-trixie` |
| Address | `127.0.0.1:5432` (`POSTGRES_PORT`) | `127.0.0.1:6379` (`REDIS_PORT`) |
| User | `elite_cloak_room` (`POSTGRES_USER`) | none, only a password |
| Memory limit | 512 MB | 256 MB, of which 128 MB for data |

Other computers cannot reach them. The PostgreSQL user is an administrator of
this database server. That is fine here, but a server needs a user with fewer
rights for the API.

## Commands

Run them in the root of the repository. They are the same on every system.

| Command | What it does |
| --- | --- |
| `npm run services:start` | Starts both and waits until they answer |
| `npm run services:check` | Checks the versions, and that wrong and missing passwords are refused |
| `npm run services:stop` | Stops both. The data stays |
| `docker compose ps` | Shows whether they run |
| `docker compose logs postgres` | Shows the log (or `redis`) |
| `docker compose exec redis redis-cli` | Opens Redis (the password comes from the container) |
| `docker compose exec postgres sh -c 'PGPASSWORD=$POSTGRES_PASSWORD psql -U $POSTGRES_USER $POSTGRES_DB'` | Opens the database |

They do not start by themselves when the computer starts.

The [pipeline](pipeline.md) runs the same start and check. It sets
`POSTGRES_PASSWORD` and `REDIS_PASSWORD` as environment variables instead of making
a `.env` file.

## The backend and PostgreSQL

The backend reads the address and the login of the database from environment variables
only. It does not open `.env`.

| Variable | Example | Meaning |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://127.0.0.1:5432/elite_cloak_room` | Address, as a JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `elite_cloak_room` | User |
| `SPRING_DATASOURCE_PASSWORD` | | Password |

With the `dev` profile you need none of them: the backend then uses `127.0.0.1`,
`POSTGRES_PORT`, `POSTGRES_DB`, `POSTGRES_USER` and `POSTGRES_PASSWORD`, the same values as
compose. Only the password has no default, so export it before you start:

Linux and macOS:

```bash
set -a; . ./.env; set +a          # in the root of the repository
cd backend
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```

Windows (PowerShell):

```powershell
$env:POSTGRES_PASSWORD = "the password from .env"
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

A `SPRING_DATASOURCE_*` variable wins over the `dev` values if it is set.

## The backend and Redis

Redis holds the OTP codes (as hashes) and the rate limits. The backend reads its settings from
environment variables only.

| Variable | Example | Meaning |
| --- | --- | --- |
| `SPRING_DATA_REDIS_HOST` | `127.0.0.1` | Server |
| `SPRING_DATA_REDIS_PORT` | `6379` | Port |
| `SPRING_DATA_REDIS_PASSWORD` | | Password. Required |
| `SPRING_DATA_REDIS_SSL_ENABLED` | `true` | TLS. Required when Redis is on another computer |
| `APP_PEPPER` | | Server secret for the hashes, at least 32 characters: `openssl rand -hex 32` |

With the `dev` profile you need none of them: the backend then uses `127.0.0.1`, `REDIS_PORT` and
`REDIS_PASSWORD`, the same values as compose, and a fixed secret for development. Export
`REDIS_PASSWORD` too before you start; `set -a; . ./.env; set +a` above does it. A
`SPRING_DATA_REDIS_*` variable wins if it is set.

- **The `dev` profile writes OTP codes to the log** instead of sending an SMS, with a warning when
  the backend starts. Look for `Development OTP for +91********10`.
- `SPRING_DATA_REDIS_URL` is refused, so the password is never part of an address. A platform's
  `REDIS_URL` is split by the backend itself ([deployment contract](deployment-contract.md#redis_url)).
- A Redis on another computer needs TLS. The one exception must be named: a Redis service on a
  private Docker network of the same server, such as `redis` on the staging server, with
  `APP_REDIS_PLAINTEXT_HOSTS=redis` (one word, never a host name with a dot or an IP address). The
  API then logs a warning at start.
- The backend waits 2 seconds for a connection and 1 second for an answer. It starts without Redis;
  an address that needs Redis then answers 503 until Redis is back.
- Every key starts with `ecr:`. To see them: `docker compose exec redis redis-cli --scan --pattern 'ecr:*'`.

### Migrations

[Flyway](https://documentation.red-gate.com/fd) runs the files in
`backend/src/main/resources/db/migration` when the backend starts, in the order of their
numbers, and writes down each one in the table `flyway_schema_history`. There is no separate
command. Hibernate then checks that the tables match the Java classes, and the backend does
not start if they do not.

- A new change of the tables is a new file: `V2__what_it_does.sql`, then `V3__…`.
- **Never edit a file that is on `develop`.** Flyway compares a checksum of every file it has
  run, and the backend does not start when one has changed. For a file that is only on your
  own branch, delete the local data (below) and start again.
- Write SQL that works on PostgreSQL 16 and newer.
- Flyway 12.4 logs "Using PostgreSQL 19.0 which is newer than the version Flyway has been
  verified with". It is harmless; look again when a Flyway release verifies PostgreSQL 19.

### On a server

- Set the three `SPRING_DATASOURCE_*` variables. Neon shows an address like
  `postgresql://user:password@host/db?sslmode=require`; for the backend, write it as
  `jdbc:postgresql://host/db?sslmode=require` and put the user and the password in their own
  variables.
- The address must have `sslmode=require` or stronger, so the connection is encrypted. The
  API refuses to start without it, unless the database is on the same computer.
  `verify-full`, with the certificate of Neon's authority, also checks the server; decide it
  when staging is set up.
- The pool has at most 5 connections and keeps none open while nobody uses the API, so the
  free plans of Neon can sleep. It waits 10 seconds for a connection and 30 seconds for an
  answer. The settings are in `backend/src/main/resources/application.yaml`.
- For now the same database user creates the tables and uses them. A server should have a
  user for migrations and one with fewer rights for the API; that is planned for Phase 6
  (deployment).

## Database tests

`./mvnw verify` runs tests against a real PostgreSQL. They start the image of
`compose.yaml` with [Testcontainers](https://java.testcontainers.org/), which needs Docker;
the pipeline does the same. The tests never use the database of `.env` or
`SPRING_DATASOURCE_*`.

**Without Docker,** give the tests a PostgreSQL 16 or newer of your own, with an empty
database whose name ends with `_test`:

```bash
psql -h 127.0.0.1 -U your_user -d postgres -c "create database elite_cloak_room_test"
export TEST_DATABASE_URL=jdbc:postgresql://127.0.0.1:5432/elite_cloak_room_test
export TEST_DATABASE_USERNAME=your_user
export TEST_DATABASE_PASSWORD=...
./mvnw verify
```

On Windows (PowerShell), set them with `$env:TEST_DATABASE_URL = "..."` and so on.

> **Warning:** the tests delete every row in that database. They refuse to run when its name
> does not end with `_test`. Never point it at a database that matters.

When a migration on your branch changes, drop and create that database again.

## Redis tests

The tests also start the Redis image of `compose.yaml` with Testcontainers, with a random
password. They never use the Redis of `.env` or `SPRING_DATA_REDIS_*`.

**Without Docker,** give the tests a Redis 7 or newer of your own, with a password:

```bash
redis-server --port 56379 --bind 127.0.0.1 --requirepass a-local-password --save "" --daemonize yes
export TEST_REDIS_URL=redis://127.0.0.1:56379/0
export TEST_REDIS_PASSWORD=a-local-password
./mvnw verify
redis-cli -p 56379 -a a-local-password shutdown nosave
```

The password goes in `TEST_REDIS_PASSWORD`, not in the address. The tests use only keys that
start with `ecr-test:` and delete only those, so they may share a Redis with your own data. One
test pauses the server for 2 seconds (`CLIENT PAUSE`) to check what happens when Redis is slow.

## Delete all local data

> **Warning:** this deletes the local database and everything in Redis. It cannot
> be undone.

```
docker compose down --volumes
```

The next start creates an empty database.

## If something goes wrong

- **"required variable POSTGRES_PASSWORD is missing a value"**: there is no `.env`
  in the root of the repository, or the value is empty.
- **"port is already allocated" or "address already in use"**: another program uses
  the port. Choose another in `.env`, for example `POSTGRES_PORT=5433`.
- **"password authentication failed"**: `.env` has another password than the
  database. PostgreSQL uses the one in `.env` only when it creates the database. To
  change it, open the database, type `\password`, then put the new one in `.env` and
  start again. The Redis password only needs the change in `.env` and a start.

## Update the versions

**Redis, or a small PostgreSQL update** (19.0 to 19.1): read the release notes,
change the image in `compose.yaml` and the table above, then start and check.

**A new PostgreSQL major version** (19 to 20) cannot read the old files. Neon must
support the new version first, because both should have the same major. If you do
not need the local data, delete it as above and change the image. To keep it:

1. Save the database to a file. Git ignores `*.dump`.

   ```
   docker compose exec postgres sh -c 'PGPASSWORD=$POSTGRES_PASSWORD pg_dump -U $POSTGRES_USER -Fc -f /tmp/local.dump $POSTGRES_DB'
   docker compose cp postgres:/tmp/local.dump local.dump
   ```

2. Check that `local.dump` exists and is not empty. Then delete the old data; this
   also empties Redis:

   ```
   docker compose down --volumes
   ```

3. Change the image in `compose.yaml`, and run `npm run services:start`.
4. Load the file:

   ```
   docker compose cp local.dump postgres:/tmp/local.dump
   docker compose exec postgres sh -c 'PGPASSWORD=$POSTGRES_PASSWORD pg_restore -U $POSTGRES_USER --exit-on-error -d $POSTGRES_DB /tmp/local.dump'
   ```

5. Run `npm run services:check`, look at your data, then delete `local.dump`.

On Neon, a new major version means a new project, and moving the data to it.

## Choices

- **The volume is `/var/lib/postgresql`**, not `/var/lib/postgresql/data` as in
  older examples. The image changed this in version 18, and the old path would lose
  the data.
- **Redis writes every change to disk** and refuses new data when it is full, so a
  session never disappears without an error.
- **No root and no Linux capabilities.** Both images start as their own user.
- **Exact versions, without a digest.** A tag can be rebuilt with newer system
  packages. That is useful here; a server should also pin the digest.
