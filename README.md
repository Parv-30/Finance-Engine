# Finance Engine

A personal research tool for Indian stocks, mutual funds and SIPs, run by a workflow
engine built in this repository. It is for one user on one machine, and is also a
backend portfolio project.

**This is not investment advice.** It is a personal research tool.

> **Starting the application downloads from the publisher.** The automatic daily
> NAV download is on by default. Read [Daily NAV download](#daily-nav-download)
> before the first run.

## Status

Phase 1 is built: a workflow engine on PostgreSQL that collects mutual fund NAVs.
There is no website and there are no AI calls.

What exists today:

- A workflow engine with retries, step timeouts, leases, recovery after a crash,
  a daily scheduler, and run history with retry
- A workflow that downloads the latest NAVs and a range of NAV history, checks
  them and stores them; doubtful rows are held for review
- A REST API for workflows, runs and the NAV status, and a PowerShell script for it
- A single-user login (HTTP Basic), CSRF protection, and a server that listens on
  `127.0.0.1` only
- Health endpoints, graceful shutdown and trace IDs
- Tests that enforce the module boundaries, and tests that kill the process during
  a run and check the recovery

The first real run against the publisher succeeded on 2026-12-23. Comparing stored
NAVs with the publisher's site has not been done yet (task 1.15 in the [plan](docs/plan.md)).

| Phase | Result | State |
|---|---|---|
| 0 | Project skeleton | Built |
| 1 | Workflow engine collecting mutual fund NAVs | Built |
| 2 | SIP tracking and first graphs | Planned |
| 3 | Stock data, scoring and shortlists | Planned |
| 4 | AI reading of company filings | Planned |
| 5 | AI-assisted repair of failed steps, questions and answers, alerts | Planned |

## Prerequisites

- JDK 21
- PostgreSQL 17, installed and running on `localhost:5432`
- Internet access for the first build (Maven and the dependencies) and for the NAV
  downloads
- Windows PowerShell 5.1, only for `scripts/engine.ps1`

Docker is not needed
([ADR 0009](docs/adr/0009-installed-postgres-no-docker.md)). Maven does not need to
be installed: the repository includes the Maven wrapper.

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

The application creates the schemas and tables itself. It never creates roles or
databases.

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
application will not start if either required password is blank. Other settings,
listed in [docs/architecture.md](docs/architecture.md#settings), can also be put in
`.env`.

## Build, test and run

Run all commands from the project root, because `.env` and the download folder are
found from the working directory. The examples are for PowerShell; on Linux or
macOS use `./mvnw` in place of `.\mvnw.cmd`.

| Command | What it does | Needs PostgreSQL |
|---|---|---|
| `.\mvnw.cmd test` | Unit and module boundary tests | No |
| `.\mvnw.cmd verify` | All of the above, the database tests, and the build of the jar | Yes, and `DB_PASSWORD` |
| `.\mvnw.cmd spring-boot:run` | Starts the application on `finance_engine` | Yes, and both passwords |

No test contacts the publisher. The test of `engine.ps1` runs on Windows only. Only
one database test run can use `finance_engine_test` at a time; a second one fails
with a message saying so.

### Changing the port

The default port is 8090. If something else is using it, set `SERVER_PORT` before
starting, and pass the same port to the script with `-Port`:

```powershell
$env:SERVER_PORT = "8091"
.\mvnw.cmd spring-boot:run
```

On Linux or macOS: `SERVER_PORT=8091 ./mvnw spring-boot:run`.

## Daily NAV download

The workflow `marketdata.nav-collection` runs by itself once per calendar day
(India time), the first time that day that the application is running and can
reach the publisher, the Association of Mutual Funds in India (AMFI). There is no
fixed time. While offline, nothing is created and nothing fails. A day's run that
fails is not started again that day; it can be retried.

It makes at most two requests per run (retries repeat them): the latest-NAV file
and a history report of at most 31 days. Downloaded files are kept, compressed, in
`data/nav/`, which Git ignores.

### Publisher terms: an accepted risk, not a permission

As checked on 2026-12-23 and recorded in
[RFC 0002](docs/rfcs/0002-engine-and-nav-collection.md):

- The [terms of use](https://www.amfiindia.com/terms-of-use) permit access for
  personal and non-commercial use, but also say that site users shall not store
  electronically any significant portion of the site, and may not publish or
  redistribute content. They say nothing explicit about automated clients.
- `robots.txt` disallows only `/admin/`, `/login/` and `/search/`.
- Permission for an automated job that stores NAVs is therefore **not clear**, and
  none has been obtained.

The owner of this project decided to switch the automatic run on and accepts that
risk. Anyone else running this code has to make that decision for themselves.

### Switching it off

Before starting the application, add this line to `.env`:

```
finance.marketdata.nav.schedule-enabled=false
```

This stops the automatic run. Runs can still be started by hand, and they download
from the publisher. It does not cancel a run that already exists: an unfinished one
continues at the next start.

To skip only the history report, set `finance.marketdata.nav.history-enabled=false`.

## Using the running application

Health endpoints need no login:

| URL | Meaning |
|---|---|
| <http://127.0.0.1:8090/actuator/health> | Overall status |
| <http://127.0.0.1:8090/actuator/health/liveness> | The process is running |
| <http://127.0.0.1:8090/actuator/health/readiness> | Ready for requests, including the database |

Everything else needs a login. The user name is `owner` and the password is
`APP_PASSWORD`. Reading works in a browser or with curl:

```powershell
curl.exe -u owner http://127.0.0.1:8090/api/v1/runs
curl.exe -u owner http://127.0.0.1:8090/api/v1/marketdata/navs/summary
```

### The engine script

`scripts/engine.ps1` lists, starts and retries runs. **It works in Windows
PowerShell 5.1 only**, not in PowerShell 7. It asks for the password each time and
does not read `.env`.

```powershell
.\scripts\engine.ps1 list
.\scripts\engine.ps1 list -Status FAILED
.\scripts\engine.ps1 start -Workflow marketdata.nav-collection
.\scripts\engine.ps1 retry -RunId <run id>
```

If the execution policy blocks the script, run it as
`powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\engine.ps1 list`.

The script has no command for one run's details or for the NAV endpoints; see the
[API reference](docs/api.md).

## Documentation

- [API reference](docs/api.md): every endpoint
- [Architecture](docs/architecture.md): what is built, with diagrams
- [Design](docs/design.md): the goal of the whole project
- [Plan](docs/plan.md): phases and acceptance criteria
- [RFC 0001](docs/rfcs/0001-skeleton-and-engine-contracts.md) and
  [RFC 0002](docs/rfcs/0002-engine-and-nav-collection.md)
- [Decision records](docs/adr/)
- [Changelog](CHANGELOG.md)
