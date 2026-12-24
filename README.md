# Finance Engine

A personal research tool for Indian mutual funds and SIPs, with stocks partly built,
run by a workflow engine built in this repository. It is for one user on one machine,
and is also a backend portfolio project.

Java 21, Spring Boot, PostgreSQL and React. No workflow or messaging library: the
engine, its step queue and its event delivery are built here.

**This is not investment advice.** It is a personal research tool.

> **Starting the application downloads from the publisher.** The automatic daily
> NAV download is on by default. Read [Daily NAV download](#daily-nav-download)
> before the first run.

## Engineering highlights

- **A workflow engine on PostgreSQL**: a step queue with leases and heartbeats,
  retries with backoff, step timeouts and lease recovery. Steps run at least once,
  and a stale worker cannot complete a step
  ([ADR 0008](docs/adr/0008-at-least-once-steps-fenced-completion.md)). Tests kill
  the process during a run and check the recovery
- **An outbox with per-consumer delivery**, retries and dead deliveries
- **One application, separate modules**: each module owns a database schema, and
  tests enforce the boundaries (ArchUnit and a scan of the SQL)
- **Care with data**: a price that differs from a stored one is held for a decision,
  not overwritten, and replaced values are recorded
- **Numbers from code**: money, XIRR and fund scores are calculated with
  `BigDecimal`

## Status

Built: the workflow engine, daily mutual fund NAV collection, SIP and transaction
tracking, a website with graphs, fund rankings and a list of companies. There are no
AI calls. **Stock research is not usable yet**: you can keep a list of companies and
import share prices, but you cannot get figures, scores or shortlists for them; see
[Companies and stock research](#companies-and-stock-research).

What exists today:

- A workflow engine with retries, step timeouts, leases, recovery after a crash,
  a daily scheduler, run history with retry, and event delivery with its own retries
- A workflow that downloads the latest NAVs and a range of NAV history, checks
  them and stores them; doubtful rows are held for you to accept or reject
- Jobs that load stored files again (reload) and load past NAVs of your funds
  (backfill)
- SIPs and transactions, with units, invested amount, value, gain and XIRR
- A job that loads five years of prices for every Direct Growth fund, and a ranking
  of them in four groups ([Top funds](#top-funds))
- A website: overview, fund price graph, top funds, investments, companies and held
  prices
- A list of companies to study, with API requests and a page
- Share price import and review, as API requests with no page
- Other parts of stock research that are not connected to each other yet
  ([listed below](#companies-and-stock-research))
- A GitHub Actions workflow that builds and tests on every push and pull request
- A REST API, PowerShell scripts and a database backup script
- A single-user login (HTTP Basic), CSRF protection, and a server that listens on
  `127.0.0.1` only

What has been checked, and what has not (as of 2026-12-24):

- **The first real five-year download for the rankings is still running.** Its
  duration, memory use and database growth have not been measured.
- **No ranking of real funds has been checked against the publisher.** The
  calculation is tested on made-up data only, and the Top funds page has not yet
  been reviewed with real funds.
- **The CI workflow has not yet been confirmed to pass on GitHub.**
- The first real daily run against the publisher succeeded on 2026-12-23. Stored
  NAVs were compared with the publisher's site the same day and matched.
- Value and XIRR match a hand-worked example in the tests, using made-up prices.
- **The backfill for held funds has not been run for real**, because no SIP has been
  entered yet.
- **Computed units have not been compared with a real account statement**, for the
  same reason. The stamp duty rate and the number of unit decimals are therefore
  unconfirmed. Do not rely on computed units until you have checked them.
- The owner's check of the portfolio and review pages in a browser is still pending.
- **The stock and report-reading work has had only a first trial on real data.**
  Result files of general companies read correctly; banks and finance companies are
  not supported yet. The report reader has been tried on one company only, and how
  accurate it is in general is **unknown**.

| Phase | Result | State |
|---|---|---|
| 0 | Project skeleton | Built |
| 1 | Workflow engine collecting mutual fund NAVs | Built |
| 2 | SIP tracking and first graphs | Built; real backfill and statement check not done |
| Added after 2 | Five-year fund history and Top funds ([RFC 0004](docs/rfcs/0004-fund-history-and-top-funds.md)) | Built; first real run in progress |
| 3 | Stock data, scoring and shortlists ([RFC 0005](docs/rfcs/0005-stocks-and-shortlists.md)) | Partly built; only the company list and share prices are usable; **no scores or shortlists** |
| 4 | Reading company filings, with AI for notes and explanations ([RFC 0006](docs/rfcs/0006-ai-filing-reader.md)) | Partly built (PDF and table reading only); **not usable**; no AI calls |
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

### Continuous integration

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs on every push and pull
request, on Ubuntu, in two jobs:

- **backend**: Java 21 and a throwaway PostgreSQL 17 service container, the `finance`
  role and test database as in the setup above, then `./mvnw -B verify`
- **web-ui**: Node.js 24, `npm ci`, `npm test` and `npm run build`

The PowerShell script tests are skipped there. The workflow has not yet been
confirmed to pass.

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
| Top funds | Up to 20 funds in each of four groups, ranked on past prices; see [Top funds](#top-funds) |
| Investments | Add a SIP or a one-time entry; change a SIP's amount or end date; enter units from a statement, correct, skip or restore entries; delete one-time entries |
| Companies | Add a company and change its details; see [Companies and stock research](#companies-and-stock-research) |
| Review | Held fund prices: accept or reject each one |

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

## Top funds

The Top funds page compares open-ended **Direct Growth** funds on the past five
years of prices, to help with research before investing. **It is not investment
advice, a forecast or a recommendation.**

### Loading the history

The page needs five years of prices, which the daily download does not collect.

1. Let at least one daily NAV download succeed.
2. Take a [backup](#backup).
3. With the application running, start the job:

```powershell
.\scripts\portfolio.ps1 download-funds
```

No SIP is needed. The job goes back five years and 14 days and stores Direct Growth
funds and any funds you hold. It makes about 60 requests, at least 2 minutes apart,
so it waits about two hours in total, plus loading time. Keep the computer awake. It
continues after a restart, and a failed run can be retried. It ends with a reload of
the stored files. Until then the page says the history is not loaded and shows no
ranking.

This stores much more of the publisher's data than a backfill of held funds, **with
no permission**, and is closer to what the publisher's terms forbid
([ADR 0022](docs/adr/0022-past-navs-for-all-direct-growth-funds.md)); read
[Publisher terms](#publisher-terms-an-accepted-risk-not-a-permission) first. The
`backfill-enabled=false` setting below switches this job off too.

### How the score works

Funds are compared only with others of their own category (large cap, liquid and so
on). Categories are collected into four groups: equity, hybrid, debt, and index and
other.

| Part of the score | Weight | Meaning |
|---|---|---|
| 5-year return | 40% | Average growth per year over five years |
| 3-year return | 30% | The same over three years |
| Worst fall | 30% | The largest drop from a high to a later low in five years; smaller is better |

Each part is the fund's percentile among the ranked funds of its category, so the
score runs from 0 to 100. Each group lists its 20 highest scores; ties go to the
higher 5-year return. A higher place therefore means "stronger among its own kind",
not a higher return than the fund below.

A fund is left out, and counted by reason on the page, if it:

- is an ETF, has no plan or option in the price file, or holds unclaimed money
- has less than five years of history, or no price in the last 7 days
- has fewer than 95% of the expected price dates
- changed by more than 25% between two consecutive prices
- is in a category with fewer than 5 funds left, or in a category not recognised

Regular plans, dividend (IDCW) options and closed-ended funds are not covered at all.

### What it cannot tell

- Past returns do not predict future returns.
- Merged and closed funds have dropped out, so the remaining funds look better than
  the whole field did.
- A five-year window starting in late 2021 does not include the 2020 crash.
- Categories carry very different risk. A high score does not mean a fund is safe.
  "Index and other" mixes unlike things.
- Costs beyond those in the NAV, tax, exit load and your own goals are not
  considered. Categories are today's, not those of five years ago.
- The weights and limits above are a judgement, not a proven method.

A result is kept in memory until the loaded date range changes, so a corrected price
shows after a new day of history or a restart. The same figures are available from
`GET /api/v1/research/fund-rankings?group=EQUITY&category=&limit=20`. `group` is
`EQUITY`, `HYBRID`, `DEBT` or `INDEX_AND_OTHER`, `limit` is 1 to 100, and a login is
needed.

## Companies and stock research

**Only the company list and share prices can be used.** Scores and shortlists cannot:
company figures are not stored, so those requests are refused.

### The company list

The Companies page, or the [API](docs/api.md#companies), records for each company its
name, kind of business (general, bank, NBFC or insurer), status (listed, suspended,
delisted or merged), one to 20 share codes (ISINs), and optionally an exchange symbol
and a note. An ISIN belongs to one company only. A company cannot be deleted.

### Share prices

There is no page; use the [API](docs/api.md#share-prices). Put `.csv` files with the
header `isin,trade_date,close,source` in `data/prices/inbox/` and ask for an import.
Bad lines and prices that differ from stored ones are held for you to decide. Splits,
bonuses and similar actions have to be recorded by hand, and prices are then shown
both as imported and adjusted. Exchange price files are not read.

### Built but not usable yet

| Part | What the code does | What is missing |
|---|---|---|
| Typed figure sheet | Reads a CSV of a company's annual figures, each with its page and source document, and checks it: missing items, balance sheet and profit sums, and a change of more than 50 times from the year before | Nothing is saved, and there is no way to submit a sheet |
| Company scoring | Scores quality, growth, risk and valuation, with banks and NBFCs measured differently and insurers not scored, and raises warnings. An overall score needs all four | No real figures or prices reach it |
| Screening, shortlists and score requests | [API requests](docs/api.md#scores-and-shortlists). Rule sets can be saved and listed | Not connected to figures: screening, saving a shortlist and asking for a score answer **409**. No page |
| XBRL reader | Reads annual figures from a company's XBRL result file, for general companies | Nothing calls it and nothing is saved. Banks and insurers are not read. Tested on made-up files |
| Document and site storage | Keeps company documents, and a register of sites you permit, with a workflow that collects documents from such a site | No requests and no page, so no document or site can be entered and nothing is collected |
| Website downloader | Fetches a company's pages and documents under `robots.txt`, one request at a time, at least 10 seconds apart. Off by default (`finance.filings.scrape-enabled`). It refuses the NSE and BSE sites | Used only by the site collection above, which cannot be set up yet |
| PDF reader | Reads the words and positions of saved reports, finds likely statement pages and draws a page as an image. Scanned pages give no words | Nothing calls it. Page finding is not checked on real reports |
| Table and label reading | Reads figures from statement pages twice, by position and in file order, and checks sums, the unit and earnings per share | Nothing is saved or shown. Tested on made-up pages only; the layout distances are guesses; **accuracy on real reports is unknown** |

A score or a shortlist orders companies by fixed rules. It is not a probability of
profit and not investment advice.

The owner has decided to allow collecting result files from NSE, whose terms forbid
automated collection, at the owner's risk
([ADR 0023](docs/adr/0023-nse-result-files-at-the-owners-risk.md)). The application
does not do this, and the collection script is not in this repository.

The AI parts of the report reader are not built. The NVIDIA terms that were checked
allow trial and evaluation use only
([notes](docs/research/ai-terms-and-models.md)), and no request has been made to
NVIDIA.

## Past prices: backfill and reload

The daily download collects recent prices only. This section is about the backfill
for funds you hold; for all Direct Growth funds see [Top funds](#top-funds). Before
the first backfill:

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
NAVs of held funds and of all Direct Growth funds, and accepts that risk. Anyone else
running this code has to make those decisions for themselves.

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

- [API reference](docs/api.md) and [Architecture](docs/architecture.md) (with
  diagrams). The architecture covers phases 0 to 2 only: not fund rankings, and not
  the stock or report-reading work
- [Design](docs/design.md): the goal of the whole project
- [Plan](docs/plan.md): phases and acceptance criteria
- [RFC 0001](docs/rfcs/0001-skeleton-and-engine-contracts.md),
  [RFC 0002](docs/rfcs/0002-engine-and-nav-collection.md),
  [RFC 0003](docs/rfcs/0003-sip-tracking-and-first-graphs.md),
  [RFC 0004](docs/rfcs/0004-fund-history-and-top-funds.md),
  [RFC 0005](docs/rfcs/0005-stocks-and-shortlists.md) (partly built) and
  [RFC 0006](docs/rfcs/0006-ai-filing-reader.md) (partly built)
- [Decision records](docs/adr/)
- [Changelog](CHANGELOG.md)
