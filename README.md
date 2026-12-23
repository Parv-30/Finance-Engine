# Finance Engine

A personal research tool for Indian stocks, mutual funds and SIPs, run by a workflow
engine built in this repository. It is for one user on one machine, and is also a
backend portfolio project.

**This is not investment advice.** It is a personal research tool.

> **Starting the application downloads from the publisher.** The automatic daily
> NAV download is on by default. Read [Daily NAV download](#daily-nav-download)
> before the first run.

## Status

Phases 1 and 2 are built: a workflow engine on PostgreSQL that collects mutual fund
NAVs, SIP and transaction tracking, and a website with graphs. There are no AI calls.

What exists today:

- A workflow engine with retries, step timeouts, leases, recovery after a crash,
  a daily scheduler, run history with retry, and event delivery with its own retries
- A workflow that downloads the latest NAVs and a range of NAV history, checks
  them and stores them; doubtful rows are held for you to accept or reject
- Jobs that load stored files again (reload) and load past NAVs of your funds
  (backfill)
- SIPs and transactions, with units, invested amount, value, gain and XIRR
- A website: overview, fund price graph, investments and held prices
- A REST API, PowerShell scripts and a database backup script
- A single-user login (HTTP Basic), CSRF protection, and a server that listens on
  `127.0.0.1` only

What has been checked, and what has not:

- The first real daily run against the publisher succeeded on 2026-12-23. Stored
  NAVs were compared with the publisher's site the same day and matched.
- Value and XIRR match a hand-worked example in the tests, using made-up prices.
- **The first real backfill has not been run**, because no SIP has been entered yet.
- **Computed units have not been compared with a real account statement**, for the
  same reason. The stamp duty rate and the number of unit decimals are therefore
  unconfirmed. Do not rely on computed units until you have checked them.
- The owner's check of the portfolio and review pages in a browser is still pending.

| Phase | Result | State |
|---|---|---|
| 0 | Project skeleton | Built |
| 1 | Workflow engine collecting mutual fund NAVs | Built |
| 2 | SIP tracking and first graphs | Built; real backfill and statement check not done |
| 3 | Stock data, scoring and shortlists | Planned |
| 4 | AI reading of company filings | Planned |
| 5 | AI-assisted repair of failed steps, questions and answers, alerts | Planned |

## Prerequisites

- JDK 21
- PostgreSQL 17, installed and running on `localhost:5432`
- Node.js 24 or later, only to build the website
- Internet access for the first build (Maven, npm and the dependencies) and for the
  NAV downloads
- Windows PowerShell 5.1, only for the scripts in `scripts/`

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

Build the website first, then start the application:

```powershell
npm --prefix web-ui ci
npm --prefix web-ui run build
.\mvnw.cmd spring-boot:run
```

The build writes to `src/main/resources/static/`, which Git ignores. Maven does not
run Node.js: it packages whatever is in that folder. Without a site build the API
works and `/` answers 404 to a signed-in user. Build again, and restart, after
changing anything under `web-ui/`.

| Command | What it does | Needs PostgreSQL |
|---|---|---|
| `.\mvnw.cmd test` | Unit and module boundary tests | No |
| `.\mvnw.cmd verify` | All of the above, the database tests, and the build of the jar | Yes, and `DB_PASSWORD` |
| `.\mvnw.cmd spring-boot:run` | Starts the application on `finance_engine` | Yes, and both passwords |
| `npm --prefix web-ui ci` | Installs the site's locked dependencies | No |
| `npm --prefix web-ui test` | The site's tests (after `ci`) | No |
| `npm --prefix web-ui run build` | Type check and site build (after `ci`) | No |

No test contacts the publisher. The tests of the PowerShell scripts run on Windows
only. Only one database test run can use `finance_engine_test` at a time; a second
one fails with a message saying so.

### Changing the port

The default port is 8090. If something else is using it, set `SERVER_PORT` before
starting, and pass the same port to the scripts with `-Port`:

```powershell
$env:SERVER_PORT = "8091"
.\mvnw.cmd spring-boot:run
```

On Linux or macOS: `SERVER_PORT=8091 ./mvnw spring-boot:run`.

## Using the website

Open <http://127.0.0.1:8090/> and sign in as `owner` with `APP_PASSWORD`. There are
light and dark modes.

| Page | What it does |
|---|---|
| Overview | Current value, amount invested, gain, XIRR, the value against invested graph, a row per fund, and purchases still waiting for a price |
| Funds | Search by name, code or ISIN; the stored NAV history of one fund as a graph. A price more than 5 days old is marked out of date |
| Investments | Add a SIP or a one-time entry; change a SIP's amount or end date; enter units from a statement, correct, skip or restore entries; delete one-time entries |
| Review | Held prices: accept or reject each one |

### Recording SIPs

A fund can be chosen only after its name has been stored, so let one NAV download
succeed first. A SIP creates one purchase for each month that has fallen due.

**Units from your statement win.** Entered units are never recalculated. Otherwise
units are worked out from the NAV, after stamp duty. A purchase whose price is not
stored, or is not certain, stays "waiting for a price" and counts in neither the
amount invested nor the value.

A SIP cannot be deleted, and its fund, day and start date cannot be changed. It can
be given a new amount or end date, and each of its purchases can be skipped. Check
those three before saving.

### Held prices

A price that differs from a stored one, or a file that gives two prices for one
day, is held instead of saved. Accepting replaces or adds that one price and records
the old value; units that were worked out from it are worked out again. Unreadable
lines and zero prices can only be rejected.

## Past prices: backfill and reload

The daily download collects recent prices only. Before the first backfill:

1. Take a [backup](#backup).
2. Make sure at least one NAV download has loaded history.
3. Enter your SIPs, on the site or with the script.
4. Start the backfill:

```powershell
.\scripts\portfolio.ps1 add-sip -SchemeCode 100000 -Amount 1000 -DayOfMonth 5 -StartDate 2024-01-05
.\scripts\portfolio.ps1 backfill
```

The scheme code and figures above are made up. `-EndDate` and `-Port` are optional.
The script asks for the login password and works in Windows PowerShell 5.1.

A backfill goes back to the start date of your earliest SIP and no further. It asks
the publisher for at most 31 days at a time, at least 2 minutes apart, and stores
only the funds you hold. When it ends it starts a reload, which loads the stored
files again so that zero prices are judged with all prices present. It has to run
while the application runs, and it continues after a restart. If you later add an
earlier SIP, run it again.

**No permission for this has been obtained**
([ADR 0021](docs/adr/0021-past-navs-downloaded-at-the-owners-risk.md)). If the
publisher refuses a request (any 3xx or 4xx status, or 503), the job is cancelled.
`finance.marketdata.nav.backfill-enabled=false` switches backfill off.

Starting a reload on its own, listing jobs and cancelling one have no script and no
page; use the [API](docs/api.md#nav-jobs). Only one job can be unfinished at a time.
A job whose run failed stays unfinished until the run is retried or the job is
cancelled.

## Backup

SIPs and entered units cannot be downloaded again. This writes a dated `pg_dump` of
`finance_engine` to `data\backup\`, asking for the database password:

```powershell
.\scripts\backup.ps1
```

The file holds private data and **is not encrypted**. It does not include the raw
downloads in `data/nav/`, which a reload needs. `-Database`, `-User`, `-Port`,
`-OutDir` and `-PgBin` change the defaults.

To restore, create an empty database and load the file into it:

```powershell
createdb -h 127.0.0.1 -U postgres -W -O finance <empty database>
pg_restore -h 127.0.0.1 -U finance -W --no-owner --exit-on-error -d <empty database> <file>
```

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
[RFC 0002](docs/rfcs/0002-engine-and-nav-collection.md), and read again on
2026-12-24 with no change recorded
([RFC 0003](docs/rfcs/0003-sip-tracking-and-first-graphs.md)):

- The [terms of use](https://www.amfiindia.com/terms-of-use) permit access for
  personal and non-commercial use, but also say that site users shall not store
  electronically any significant portion of the site, and may not publish or
  redistribute content. They say nothing explicit about automated clients.
- `robots.txt` disallows only `/admin/`, `/login/` and `/search/`.
- Permission for an automated job that stores NAVs is therefore **not clear**, and
  none has been obtained.

The owner of this project decided to switch the automatic run on, and to load past
NAVs of held funds, and accepts that risk. Anyone else running this code has to make
those decisions for themselves.

### Switching it off

Before starting the application, add this line to `.env`:

```
finance.marketdata.nav.schedule-enabled=false
```

This stops the automatic run. Runs can still be started by hand, and they download
from the publisher. It does not cancel a run that already exists: an unfinished one
continues at the next start.

To skip only the history report, set `finance.marketdata.nav.history-enabled=false`.

## API and engine script

Health endpoints need no login:

| URL | Meaning |
|---|---|
| <http://127.0.0.1:8090/actuator/health> | Overall status |
| <http://127.0.0.1:8090/actuator/health/liveness> | The process is running |
| <http://127.0.0.1:8090/actuator/health/readiness> | Ready for requests, including the database |

Everything else needs a login. Reading works in a browser or with curl:

```powershell
curl.exe -u owner http://127.0.0.1:8090/api/v1/runs
curl.exe -u owner http://127.0.0.1:8090/api/v1/portfolio/summary
curl.exe -u owner http://127.0.0.1:8090/api/v1/events/dead
```

`scripts/engine.ps1` lists, starts and retries runs. **It works in Windows
PowerShell 5.1 only**, not in PowerShell 7. It asks for the password each time and
does not read `.env`.

```powershell
.\scripts\engine.ps1 list
.\scripts\engine.ps1 list -Status FAILED
.\scripts\engine.ps1 start -Workflow marketdata.nav-collection
.\scripts\engine.ps1 retry -RunId <run id>
```

If the execution policy blocks a script, run it as
`powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\engine.ps1 list`.

An event that keeps failing to reach its consumer is marked dead after 5 attempts.
It is listed and retried through the [API](docs/api.md#dead-event-deliveries).

## Documentation

- [API reference](docs/api.md): every endpoint
- [Architecture](docs/architecture.md): what is built, with diagrams
- [Design](docs/design.md): the goal of the whole project
- [Plan](docs/plan.md): phases and acceptance criteria
- [RFC 0001](docs/rfcs/0001-skeleton-and-engine-contracts.md),
  [RFC 0002](docs/rfcs/0002-engine-and-nav-collection.md) and
  [RFC 0003](docs/rfcs/0003-sip-tracking-and-first-graphs.md)
- [Decision records](docs/adr/)
- [Changelog](CHANGELOG.md)
