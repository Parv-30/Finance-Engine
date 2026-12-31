# Finance Engine

A personal research tool for Indian mutual funds, SIPs and stocks,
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
tracking, a website with graphs, fund rankings, and stock research: company figures
can be loaded and reviewed, and scores and shortlists are worked out from them and
the imported prices; see [Companies and stock research](#companies-and-stock-research).
Saved PDF reports can be read for figures by the application's own code, without AI.
Also built: repair of a changed NAV file, questions and answers from stored data, and
alerts; see [Repair, Ask and alerts](#repair-ask-and-alerts). AI is **off by default**.
The AI risk notes are **not working** with the real model service at present.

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
- A website: overview with alerts, Ask, fund price graph, top funds, investments,
  companies, a page for each company, shortlist, review and engine
- Repair of the daily NAV download when the publisher changes the file's layout, with
  the owner's approval
- Questions answered from stored data with sources, and alerts worked out when asked
- A list of companies to study, with share prices, documents and sites, figures with
  checks and review, scores and shortlists
- Reading figures from a saved PDF report, with a picture of the page behind each
  figure, and an accuracy report against XBRL
- AI risk notes from report pages and plain-words explanations of a score (off by
  default)
- A GitHub Actions workflow that builds and tests on every push and pull request
- A REST API, PowerShell scripts and a database backup script
- A single-user login (HTTP Basic), CSRF protection, and a server that listens on
  `127.0.0.1` only

What has been checked, and what has not (as of 2026-12-31):

- **The repair score with the real model has not been run.** What the tests show uses
  a scripted stand-in for the model; see [Repair](#repair-of-a-changed-nav-file).
- **Approving a repair has not been tried in a browser.**
- **The restore check has not been run against a database.**
- **AI risk notes are not working** with the real service, and no successful use of
  AI explanations is recorded.

- The first real five-year download for the rankings ran on 2026-12-24. The owner
  has checked the fund pages with real funds, and one fund matched the fund house.
  The other rankings have not been compared. The download's duration, memory use and
  database growth are not recorded.
- **The CI workflow has not yet been confirmed to pass on GitHub.**
- The first real daily run against the publisher succeeded on 2026-12-23. Stored
  NAVs were compared with the publisher's site the same day and matched.
- Value and XIRR match a hand-worked example in the tests, using made-up prices.
- **The backfill for held funds has not been run for real.**
- **SIP units have not been compared with a real account statement.** The stamp duty
  rate and the number of unit decimals are therefore unconfirmed. Do not rely on
  computed units until you have checked them.
- The owner's browser check of the held prices page is still pending.
- **Scores have been spot-checked on only a few real companies**, and how often
  result files are read correctly has not been measured.
- **The PDF report reader's accuracy has not been measured.** It was compared with
  XBRL on one company's reports (Reliance, where the figures read matched), and on a
  bank's annual report it read nothing
  ([report layouts](docs/research/report-layouts.md)).
- **Automatic acceptance of PDF readings is off**, and no reader version has been
  measured for it.
- Scanned reports are not read. The owner has set that work aside; an
  [OCR trial](docs/research/ocr-trial.md) read no page.

| Phase | Result | State |
|---|---|---|
| 0 | Project skeleton | Built |
| 1 | Workflow engine collecting mutual fund NAVs | Built |
| 2 | SIP tracking and first graphs | Built; real backfill and statement check not done |
| Added after 2 | Five-year fund history and Top funds ([RFC 0004](docs/rfcs/0004-fund-history-and-top-funds.md)) | Built; first real run done |
| 3 | Stock data, scoring and shortlists ([RFC 0005](docs/rfcs/0005-stocks-and-shortlists.md)) | Built, with pages; not accepted with real data |
| 4 | Reading company filings, with AI for notes and explanations ([RFC 0006](docs/rfcs/0006-ai-filing-reader.md)) | Built and reviewed; accuracy not measured; AI off by default, risk notes not working; scanned reports set aside |
| 5 | AI-assisted repair of failed steps, questions and answers, alerts ([RFC 0007](docs/rfcs/0007-repair-ask-and-alerts.md)) | Built and reviewed; real-model repair score not run; repair approval not tried in a browser |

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
| `NVIDIA_API_KEY` | Only for the optional [AI analysis](#ai-analysis-off-by-default) and the AI part of [repair](#repair-of-a-changed-nav-file). AI is off by default. Leave it empty otherwise |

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
| Overview | [Alerts](#alerts), current value, amount invested, gain, XIRR, the value against invested graph, a row per fund, and purchases still waiting for a price. It warns when the prices behind a total are old or from different days |
| Ask | A question box; answers from stored data with numbered sources; see [Ask](#ask) |
| Engine | Repairs waiting for you, failed jobs with a retry button, "Run now" for the daily download, recent jobs and past repairs |
| Funds | Search by name, code or ISIN; the stored NAV history of one fund as a graph. A price more than 5 days old is marked out of date |
| Top funds | Up to 20 funds in each of four groups, ranked on past prices; see [Top funds](#top-funds) |
| Investments | Add a SIP or a one-time entry; change a SIP's amount or end date; enter units from a statement, correct, skip or restore entries; delete one-time entries |
| Companies | Add a company, bring in files, and see each company's score; see [Companies and stock research](#companies-and-stock-research) |
| Company page | Score and warnings, each measure, figures with their sources, share price, documents and collection, share changes, company details |
| Shortlist | Set rules, see which companies pass, and save the rules or the result |
| Review | Held company results, share prices and fund prices: accept or reject each one. Lists results accepted by the checks |
| Saved reports (from a company) | Read figures from a saved PDF and see each line on a picture of its page |
| Accuracy (under Review) | What the report reader got right and wrong against XBRL |
| Explanation and risk notes (from a company) | The optional AI text, with a check of what will be sent first |

### Recording SIPs

A fund can be chosen only after its name has been stored, so let one NAV download
succeed first. A SIP creates one purchase for each month that has fallen due.

**Units from your statement win.** Entered units are never recalculated. Otherwise
units are worked out from the NAV, after stamp duty. A purchase whose price is not
stored, or is not certain, stays "waiting for a price" and counts in neither the
amount invested nor the value. XIRR counts a purchase on the date of the price that
gave its units; with entered units, on its trade date.

A SIP cannot be deleted, and its fund, day and start date cannot be changed. It can
be given a new amount or end date, and each of its purchases can be skipped. Check
those three before saving.

A SIP purchase can be marked **confirmed** or **failed** after you check your bank
statement. A failed payment is not counted. Until you say either, the purchase counts
as before and the page shows it as not confirmed. When XIRR cannot be shown, the page
says why. If a corrected price leaves a sale larger than the units held on its date,
the figures are flagged for you to check.

### Held prices

A price that differs from a stored one, or a file that gives two prices for one
day, is held instead of saved. Accepting replaces or adds that one price and records
the old value; units that were worked out from it are worked out again. Unreadable
lines and zero prices can only be rejected.

A row held because its price could not be read is cleared without your decision once
the same line can be read and the price it states is the stored one. This happens
during a later load, such as a reload.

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

The page also shows, for each ranked fund, its volatility, its lowest and middle
one-year returns and how long it took to recover from its worst fall. These four are
information only and are not part of the score.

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

This is done on the Companies, company, Shortlist and Review pages. The same work is
available through the [API](docs/api.md#filing-requests).

### The company list

The Companies page, or the [API](docs/api.md#companies), records for each company its
name, kind of business (general, bank, NBFC or insurer), status (listed, suspended,
delisted or merged), one to 20 share codes (ISINs), and optionally an exchange symbol
and a note. An ISIN belongs to one company only. A company cannot be deleted.

### Share prices

Put `.csv` files with the header `isin,trade_date,close,source` in
`data/prices/inbox/` and press "Import share prices" on the Companies page (or use the
[API](docs/api.md#share-prices)). Bad lines and prices that differ from stored ones
are held for you to decide. Splits, bonuses and similar actions have to be recorded by
hand on the company page, and prices are then shown both as imported and adjusted.
Exchange price files are not read.

### Documents and figures

1. Add the company.
2. Put its files in `data/filings/inbox/`: `.pdf`, `.xml`, `.xbrl` or `.zip`, each
   name starting with the company's ISIN. Press "Scan documents folder" on the
   Companies page.
3. Load figures. Either press "Read its figures" beside a stored `.xml` or `.xbrl`
   result file on the company page, or put a typed `.csv` sheet in the same inbox and
   press "Import filled sheet". A sheet names the SHA-256 of a stored
   document and a page for every figure. (An inbox scan lists a sheet as refused;
   that does not affect the sheet import.)
4. A statement that fails a check (a missing item, sums that do not agree, a change of
   more than 50 times from the year before, another company's ISIN) is **held**. It is
   not used until you accept it with a note. A changed statement is stored as a new
   revision; accepted figures are not overwritten.

The application reads downloaded XBRL result files (XML) itself, for general
companies, banks and NBFCs, in the current exchange taxonomy and the older one.
Insurers' figures are not mapped. An older file that names no ISIN is checked by the
company's exchange symbol instead; if the symbol does not match the one recorded for
the company, the statement is held. A value the reader cannot take without guessing is
left unknown or the statement is held. This includes a bank group's equity that
cannot be shown to leave out other owners' share.

Documents can also be collected from a site you have entered and permitted. The
downloader is off by default (`finance.filings.scrape-enabled`), obeys `robots.txt`,
makes one request at a time at least 10 seconds apart, and refuses the NSE and BSE
sites.

### Scores and shortlists

The company and Shortlist pages (and
[these requests](docs/api.md#scores-and-shortlists)) use the accepted statements and
the stored prices. Quality, growth, risk and valuation are
scored; banks and NBFCs are measured differently and insurers are not scored. An
overall score needs all four parts. If capital adequacy is unknown for a bank or
NBFC, its risk part is worked out without it and the answer says so. If a bank's
group statement gives no net bad-loan ratio, the ratio from the bank's own statement
for the same period end is used, and the answer says so.

A score or a shortlist orders companies by fixed rules. It is not a probability of
profit and not investment advice.

### Reading a saved PDF report

On a company's saved reports page (or with the [API](docs/api.md#pdf-reads)), choose a
stored PDF, the year end and whether you want the group or the company alone. The code
finds the balance sheet and profit and loss pages, or takes the pages you give, and
reads them in two ways. No AI is used and nothing leaves the computer.

- The result is a **held** statement for you to accept or reject. Each figure links to
  a picture of its page. A reading can be downloaded as a sheet, corrected and
  imported.
- If an accepted XBRL or sheet statement already covers that year, the reading is only
  compared with it.
- **Not read:** scanned pages; protected (encrypted) files, including ones that open
  without a password but forbid copying; and, at the last check, bank annual reports.
  Layouts the rules do not know are read partly or not at all.
- A page that prints a statement as **two columns side by side** is split into its two
  sides when each side has its own unit caption, the same two column dates and lines of
  figures (reader version 7). Otherwise the page is read whole. No accuracy figure
  exists for this.
- The rules were changed after that bank check, and no new check is recorded
  ([report layouts](docs/research/report-layouts.md)). Compare a reading with its page
  before accepting it.

**Automatic acceptance** is built and **off** (`finance.filings.auto-accept-reader-version`
is empty). When switched on for a reader version, a statement is accepted only if
independent evidence agrees
([ADR 0025](docs/adr/0025-automatic-acceptance-needs-independent-evidence.md)). Set it
only after the accuracy page shows measured results for that version. Measuring needs
XBRL files and reports of the same years, and has not been done.

### Result files from NSE

The owner has decided to allow collecting result files from NSE, whose terms forbid
automated collection, at the owner's risk
([ADR 0023](docs/adr/0023-nse-result-files-at-the-owners-risk.md)). The application
does not do this, and the collection script is not in this repository.

### AI analysis: off by default

With `finance.ai.enabled=true` and a key, two things can be asked for, one at a time:

- **Risk notes**: from up to 20 pages you pick of one annual report or results file.
  A note is kept only if its quote is on the page.
- **An explanation** of one company's figures and scores in plain words. A reply with
  a number that was not sent is refused. The code cannot tell whether the words are
  right, so check them against the figures.

You see the text before it is sent. It goes to NVIDIA, which learns which company you
are looking into. Portfolio data, shortlists and file names are never sent. The
checked NVIDIA terms allow trial and evaluation use only, and treat what is sent as
possibly kept and used for training; read the
[notes](docs/research/ai-terms-and-models.md) before switching it on.

**Risk notes are not working with the real service at present**, and no successful
real use of explanations is recorded. The tests use a local imitation. With AI off,
everything else works and text already stored stays visible.

Switching AI on also lets [repair](#repair-of-a-changed-nav-file) ask the model, and
that call is made **without showing you the text first**.

## Repair, Ask and alerts

### Repair of a changed NAV file

When a step of the daily NAV collection gives up, the application examines it:

- A **download failure** is retried once by itself, an hour later.
- A **changed file layout** (renamed or reordered columns, another separator or date
  format) leads to a proposed *reading profile*: which column is which, the separator
  and the date format. Code proposes it when the publisher's column names are still
  there. Otherwise the model is asked, if AI is on. The proposal is tested against the
  prices already stored.
- Anything else is reported as not repairable. No other workflow is repaired.

**Nothing changes until you approve** on the Engine page, where you see sample prices
and the checks. Approving stores the profile and retries the failed run. The AI never
changes code, checks, addresses or stored figures. A profile cannot be removed from
the application once approved.

The model is sent a fixed description of eight fields, the file's header line and its
first three data rows (public data, each line cut to 500 characters), at most two
calls for one header.

**How well it works with the real model is not known.** The build's tests run 20
made-up faults (12 that should be fixed, 8 that must not be). They expect code alone to
fix 8 of the 12 and, with a scripted stand-in for the model, all 12, with no harmful
fix. To score the real model:

```powershell
.\scripts\score-repair.ps1
```

It needs `NVIDIA_API_KEY` and the database password in `.env`, **empties
`finance_engine_test`**, makes about 25 model calls (never more than 30) from your
quota, and writes `docs/research/repair-score.md`. It has not been run.

### Ask

The Ask page answers from stored data: a company's score, figures, share price or
report notes, a fund's price and rank, the top funds of a type, your investments as a
whole, a few glossary terms and whether the data is current. It is code only. It
recognises a list of words and followed names, does not guess, and offers choices when
it is unsure. Every line has a source. It calls no model, and the question is not
stored or logged. Text that AI wrote earlier is labelled "written by AI". It
understands a limited set of questions, and gives no totals for a period or for one
fund of yours.

### Alerts

Overview shows what needs you (a repair waiting, a failed job or update, old prices,
rows to review, a SIP purchase stuck over 10 days) and what is worth knowing (a held
fund 10% or a shortlisted share 20% below its highest of 90 days). Where a fall cannot
be checked, for example because prices are missing, it says so. Alerts are worked out
when the page asks and are never stored, so there is no history, and nothing is sent
by email or phone. The limits are
[settings](docs/architecture.md#settings). A fall is a reason to look, not a signal to
sell.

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

On the site, the **Load past prices** button under your SIPs on the Investments page
starts the same backfill, after asking you to confirm.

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

To check that a backup can be restored, `.\scripts\restore-check.ps1` loads the newest
one into `finance_engine_restore` and compares the row counts of its tables with those
in the file. Set it up once, as the PostgreSQL superuser:

```powershell
createuser -h 127.0.0.1 -U postgres -W --pwprompt finance_restore
createdb -h 127.0.0.1 -U postgres -W -O finance_restore finance_engine_restore
psql -h 127.0.0.1 -U postgres -W -c "REVOKE CONNECT ON DATABASE finance_engine FROM PUBLIC"
```

The script refuses a role that can reach `finance_engine`. The restored copy holds
private data: drop `finance_engine_restore` afterwards, and create it again before the
next run. `Get-Help .\scripts\restore-check.ps1` has the details. **The script has not
yet been run against a database.**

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
  diagrams)
- [Design](docs/design.md): the goal of the whole project
- [Plan](docs/plan.md): phases and acceptance criteria
- [RFC 0001](docs/rfcs/0001-skeleton-and-engine-contracts.md),
  [RFC 0002](docs/rfcs/0002-engine-and-nav-collection.md),
  [RFC 0003](docs/rfcs/0003-sip-tracking-and-first-graphs.md),
  [RFC 0004](docs/rfcs/0004-fund-history-and-top-funds.md),
  [RFC 0005](docs/rfcs/0005-stocks-and-shortlists.md),
  [RFC 0006](docs/rfcs/0006-ai-filing-reader.md) (parts A and B built) and
  [RFC 0007](docs/rfcs/0007-repair-ask-and-alerts.md)
- [Decision records](docs/adr/)
- [Changelog](CHANGELOG.md)
