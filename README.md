# Finance Engine

A personal research tool for Indian stocks, mutual funds and SIPs, to be run by a
workflow engine built in this repository. It is for one user on one machine, and is
also a backend portfolio project.

**This is not investment advice.** It is a personal research tool.

## Status

Only phase 0, the project skeleton, is built. It does not collect, store or show any
financial data yet, and it makes no AI calls.

What exists today:

- A Spring Boot application (Java 21) with packages for seven modules, which are
  still empty apart from their package descriptions
- Tests that enforce the module boundaries
- Six PostgreSQL schemas, each with its own Flyway migration history (there are no
  migrations or tables of our own yet)
- A single-user login (HTTP Basic), CSRF protection, and a server that listens on
  `127.0.0.1` only
- Health endpoints, graceful shutdown and a trace ID on every request
- Checks that keep database tests away from the application's database

What is planned:

| Phase | Result |
|---|---|
| 1 | Workflow engine collecting mutual fund NAVs |
| 2 | SIP tracking and first graphs |
| 3 | Stock data, scoring and shortlists |
| 4 | AI reading of company filings |
| 5 | AI-assisted repair of failed steps, questions and answers, alerts |

The React site, the workflow engine and the NVIDIA API integration are all part of
these later phases. Running in Docker is deferred
([ADR 0009](docs/adr/0009-installed-postgres-no-docker.md)).

## Prerequisites

- JDK 21
- PostgreSQL 17, installed and running on `localhost:5432`
- Internet access for the first build, to download Maven and the dependencies

Maven does not need to be installed: the repository includes the Maven wrapper.

## One-time database setup

Connect as a PostgreSQL superuser:

```
psql -U postgres -h localhost
```

On Windows, if `psql` is not on the `PATH`, it is usually at
`C:\Program Files\PostgreSQL\17\bin\psql.exe`.

Then run:

```sql
CREATE ROLE finance LOGIN;
\password finance
CREATE DATABASE finance_engine OWNER finance;
CREATE DATABASE finance_engine_test OWNER finance;
REVOKE CONNECT ON DATABASE finance_engine, finance_engine_test FROM PUBLIC;
```

`\password` prompts for the password, so it is not written into the command history.

| Database | Used for |
|---|---|
| `finance_engine` | The application's data |
| `finance_engine_test` | Database tests only. **Every test run drops and recreates the module schemas in it** |

The application creates the schemas itself. It never creates roles or databases.

## Configuration

Copy `.env.example` to `.env` in the project root and fill it in. Git ignores `.env`.

| Key | Meaning |
|---|---|
| `DB_PASSWORD` | Password of the `finance` role. Required |
| `APP_PASSWORD` | Login password for the application. Required |
| `NVIDIA_API_KEY` | Not used yet. Leave it empty |

`.env` is read as a Java properties file:

- Letters and digits are recommended for passwords
- No spaces around values and no quotes (quotes become part of the value)
- A backslash is treated as an escape character
- Save it as plain ASCII, without a byte order mark

An environment variable with the same name takes precedence over the file. The
application will not start if either required password is blank.

## Build, test and run

Run all commands from the project root, because `.env` is read from the working
directory. The examples are for PowerShell; on Linux or macOS use `./mvnw` in place
of `.\mvnw.cmd`.

| Command | What it does | Needs PostgreSQL |
|---|---|---|
| `.\mvnw.cmd test` | Unit and module boundary tests | No |
| `.\mvnw.cmd verify` | All of the above, the database tests, and the build of the jar | Yes, and `DB_PASSWORD` |
| `.\mvnw.cmd spring-boot:run` | Starts the application on `finance_engine` | Yes, and both passwords |

Only one database test run can use `finance_engine_test` at a time. A second one
fails with a message saying so.

### Changing the port

The default port is 8090. If something else is using it, set `SERVER_PORT` as an
environment variable before starting:

```powershell
$env:SERVER_PORT = "8081"
.\mvnw.cmd spring-boot:run
```

On Linux or macOS: `SERVER_PORT=8081 ./mvnw spring-boot:run`.

## Using the running application

Health endpoints need no login:

| URL | Meaning |
|---|---|
| <http://127.0.0.1:8090/actuator/health> | Overall status |
| <http://127.0.0.1:8090/actuator/health/liveness> | The process is running |
| <http://127.0.0.1:8090/actuator/health/readiness> | Ready for requests, including the database |

They show the status and no component details. `/actuator/health` also lists the
names of the two groups, `liveness` and `readiness`, for example
`{"groups":["liveness","readiness"],"status":"UP"}`.

Everything else needs a login. The user name is `owner` and the password is
`APP_PASSWORD`:

```powershell
curl.exe -u owner http://127.0.0.1:8090/actuator/metrics
```

There are no application API endpoints yet. See
[HTTP interface](docs/architecture.md#http-interface) for the details.

## Documentation

- [Architecture](docs/architecture.md): what is built, with diagrams
- [Design](docs/design.md): the goal of the whole project
- [Plan](docs/plan.md): phases and acceptance criteria
- [RFC 0001](docs/rfcs/0001-skeleton-and-engine-contracts.md): skeleton and planned engine contracts
- [Decision records](docs/adr/)
- [Changelog](CHANGELOG.md)
