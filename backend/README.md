# Backend API

Java 21 and Spring Boot 4.1. This service owns all business rules, prices,
permissions and data. So far it has a health address, the security rules that
every later part builds on, one error format, and API documentation.

## Run it

You need Java 21, and nothing else: `mvnw` downloads the right Maven version
and checks it. Run the commands in this folder.

| | Linux and macOS | Windows (PowerShell) |
| --- | --- | --- |
| Start | `./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"` | `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"` |
| Check before sharing | `./mvnw clean verify` | `.\mvnw.cmd clean verify` |
| Format the code | `./mvnw spotless:apply` | `.\mvnw.cmd spotless:apply` |

- Health: <http://localhost:8080/api/v1/health>
- API documentation: <http://localhost:8080/api/docs>

`verify` compiles with every warning as an error, runs the tests and checks the
format. The build needs `../packages/config`, so a container image must be built
from the root of the repository.

## Settings of the server

They are in [`application.yaml`](src/main/resources/application.yaml), which is
safe for production. The `dev` profile adds what is only for your own computer:
the documentation, readable log lines, and access for `http://localhost:3000`.

| Environment variable | Default | Meaning |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | none | `dev` on your own computer, never on a server |
| `SERVER_ADDRESS` | `127.0.0.1` | Who can connect. A container needs `0.0.0.0` |
| `SERVER_PORT` | `8080` | Port |
| `WEB_ORIGIN` | none (`dev`: `http://localhost:3000`) | Exact addresses of websites that may call the API from a browser, separated by commas. The API does not start with `*` |

The backend reads real environment variables. It does not open the `.env` file.

It does not use PostgreSQL or Redis yet. Both can already run on your computer: see
[`docs/local-services.md`](../docs/local-services.md).

## Business settings

Prices and rules come from
[`packages/config/settings.json`](../packages/config/README.md). The build copies
the file into the jar, so a change needs a new build. The API does not start if
a value is missing, unknown or of the wrong kind, and says which one. A value
that the client has not confirmed is `null`.

`npm run check:config` checks more: rules between values, and whether a feature
may be switched on. The backend does not repeat those checks.

When the schema changes, `BusinessSettingsSchemaTest` fails until
`BusinessSettings` has the same names, types and limits.

The server and its log use UTC. Work out business dates, such as "2 days ahead",
with `business.timeZone` (Asia/Kolkata), never with the time zone of the server.

## Rules for new code

- **Every address is closed** until `SecurityConfiguration` opens it. Without a
  login, an unknown address therefore answers 401, not 404.
- **Errors** are always RFC 9457 JSON with a request ID. Throw an exception; do
  not build an error body. Messages of exceptions go to the log, never to the
  client. The ID is also in the `X-Request-Id` header and on the log lines of the
  request.
- **Packages** are named after features. `web` has what all of them share.
- **Request bodies** can be 64 KB. Photo uploads will need their own limit.

| Package | Contents |
| --- | --- |
| `health` | Health address |
| `security` | Who may call what, CORS |
| `web` | Error format, request ID, body limit, security headers |
| `docs` | API documentation |
| `settings` | Business settings |

## Choices

- **One health address, without Spring Boot Actuator.** It says that the API
  answers, and nothing else. Actuator would add more addresses to protect and has
  nothing to check until there is a database.
- **Tomcat's own errors**, such as a header above 8 KB, use the same format.
- **springdoc 3.2.0** is the last version made for Spring Boot 4.1. Update both
  together. It uses Jackson 2 for itself; our code uses Jackson 3.
- **google-java-format 1.36.1**: 1.37.0 does not work with Spotless 3.12.0.

See [`docs/security.md`](../docs/security.md) for the security rules, and for what
must happen when login and the server are set up.
