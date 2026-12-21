# PostgreSQL and Redis on your own computer

[`compose.yaml`](../compose.yaml) runs both in Docker, for development only. The
backend is **not connected to them yet**; a later part does that. To set them up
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
| `docker compose exec redis redis-cli` | Opens Redis |
| `docker compose exec postgres sh -c 'PGPASSWORD=$POSTGRES_PASSWORD psql -U $POSTGRES_USER $POSTGRES_DB'` | Opens the database |

They do not start by themselves when the computer starts.

The [pipeline](pipeline.md) runs the same start and check. It sets
`POSTGRES_PASSWORD` and `REDIS_PASSWORD` as environment variables instead of making
a `.env` file.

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
