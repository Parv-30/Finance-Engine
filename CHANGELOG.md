# Changelog

## 0.1.0-SNAPSHOT (unreleased)

### Checks on prices, returns and entries

#### Added

- A fund price that moves more than 25 percent (50 percent when 8 to 30 days apart)
  is held for review; settings `finance.marketdata.nav.max-jump-percent` and
  `jump-max-gap-days`
- Overview shows the money in unconfirmed SIP payments, with "Confirm all";
  `POST /api/v1/portfolio/transactions/confirm` and `unconfirmed` in the summary
- An optional `Idempotency-Key` header on the SIP and transaction create requests, so
  a repeated request adds nothing (migration `portfolio/V3`)
- A change history of SIPs and transactions, with a History link and
  `GET /api/v1/portfolio/entries/{id}/changes`. Nothing earlier is filled in

#### Changed

- The combined XIRR values every fund on one shared date, and is withheld when there
  is none or money moved after it
- A fund is ranked only with at least 220 prices in each of five years and no break
  over 14 days

#### Fixed

- Fund rankings are worked out again when stored prices or fund details change
  (migration `marketdata/V10`)

### Suggestions that match your interests (RFC 0008)

Measured only on made-up data with simulated users
([evaluation](docs/research/interest-evaluation.md)). Neo4j is slower than the Java paths
at 5,000 items.

#### Added

- Module `interests` with its schema (migration `interests/V1`): topics, company topics,
  activity, learned strengths and suggestions
- For you page, Save on the company page and fund card, and editable company topics
- Requests under `/api/v1/interests`, `GET /api/v1/suggestions` and company topics
- Optional Neo4j 5.26 projection, rewritten from PostgreSQL, with a Java fallback; the
  settings `finance.interests.*` and `NEO4J_PASSWORD`
- Events `interests.changed` and `research.shortlist-saved`
- `scripts/start.ps1`, which starts Neo4j and the application, and
  `scripts/evaluate-interests.ps1`
- A CI job that tests the graph code against Neo4j

#### Changed

- The website is titled Parv Finance Gallery, with more room in the header, pages and
  tables
- Top funds no longer shows explanatory text blocks, the funds left out or the limits
- A dismissal scales a topic's strength down instead of being subtracted from it
- A model request can ask for its reply not to be kept

#### Fixed

- The CSRF token is no longer replaced on every request, which could get a change refused

### Repair, Ask and alerts (RFC 0007)

The repair score with the real model has not been run, and approving a repair has not
been tried in a browser.

#### Added

- Repair of the daily NAV collection: an automatic retry of a failed download once,
  and a proposed reading profile for a changed file layout, checked against stored
  prices and applied only when the owner approves (migrations `engine/V3`,
  `marketdata/V8` and `V9`; event `engine.step-dead`; workflow `engine.repair`)
- `GET /api/v1/repairs` and requests to approve or reject one
- `POST /api/v1/ask`: answers from stored data with sources, by code only
- `GET /api/v1/alerts`: alerts worked out on request and not stored, with the settings
  `finance.alerts.*`
- Website: Engine and Ask pages, and alerts on Overview
- `scripts/score-repair.ps1`, a score of 20 made-up faults with the real model

#### Changed

- `marketdata` now uses `ai`. With AI on, repair sends the header and three rows of
  the public NAV file without a preview

### Correctness fixes and two-column pages

#### Added

- A SIP payment can be recorded as confirmed or failed; a failed one is not counted
  (migration `portfolio/V2`)
- Volatility, lowest and middle one-year returns and recovery time on the fund
  rankings; the score is unchanged
- `scripts/restore-check.ps1` to restore a backup into a separate database. Not yet
  run against a database
- Reading a statement printed as two columns side by side (reader version 7). Its
  accuracy is not measured

#### Fixed

- Values and totals warn when a price is old or the prices are from different days
- A missing XIRR says why, including when more than one rate fits
- A sell of more units than were held, for example after a corrected price, is flagged
- A held fund's history is marked complete only as far back as its prices run without a
  break; breaks of 7 days or less are not detected
- A test now fails if a scoring rule changes without a new scorecard version
- The accuracy report counts a file that was not read as missing

### Stocks and shortlists (RFC 0005)

Scores have not been checked with real companies.

#### Added

- Website pages for a company's score, figures and sources, share price, documents
  and share changes, a Shortlist page, and held company results and share prices on
  the Review page
- A bank whose group statement gives no net bad-loan ratio is scored with the ratio
  from its own statement for the same period end, and this is shown
- XBRL files in the older layout that name no ISIN are read; the statement is held if
  the file's exchange symbol is not the company's
- Requests to import share prices, decide held ones, read a company's prices and
  record corporate actions
- Requests for company scores, screening, rule sets and shortlists, worked out from
  accepted statements and stored prices
- Storage of company statements (migration `filings/V3`), with checks, revisions, and
  accepting or rejecting held ones
- Storage of company documents and permitted sites (migration `filings/V2`), and a
  workflow to collect a site's documents
- Requests for sites and collection, documents, the inbox scan, sheet import, reading
  an XBRL file and reviewing held statements
- Reading XBRL result files of general companies, banks and NBFCs, in the current and
  the older taxonomy (not insurers)
- Scoring a bank or NBFC without capital adequacy when it is unknown, and saying so
- A list of companies to study (migration `filings/V1`), the requests under
  `/api/v1/companies` and a Companies page
- Reading and checking a typed sheet of a company's figures; nothing is saved
- Company scoring (scorecard version 1) with warning signs
- A website downloader that follows `robots.txt`, off by default
  (`finance.filings.scrape-enabled`)
- Screening rules and saved shortlists (migration `research/V1`)
- Share price storage (migration `marketdata/V7`): import of a simple CSV layout,
  held lines that can be accepted or rejected, and adjustment for splits, bonuses and
  other recorded actions

#### Decided

- Result files may be collected from NSE at the owner's risk, although its terms
  forbid automated collection
  ([ADR 0023](docs/adr/0023-nse-result-files-at-the-owners-risk.md)). The application
  does not collect them, and the collection script is not in the repository

#### Fixed

- The price to earnings measure no longer adjusts earnings per share a second time
  for a split or bonus that the published report already reflects
- Tests that sometimes failed were made more stable
- A fund price row held as unreadable is cleared once its line can be read and the
  price it states is the stored one
- Reading XBRL files: a share count is taken only when the face value is a usual one
  and earnings per share does not contradict it; profit in the older general layout is
  split correctly or left unknown; total equity that includes other owners' share is
  not taken as the owners' equity

### Filing reader and AI analysis (RFC 0006)

Accuracy has not been measured. AI is off by default and has not been tried against the
real service from the application.

#### Added

- Reading figures from a saved PDF report without AI: page finding, two readings,
  checks, held statements, a sheet of a reading and page images (migrations
  `filings/V4`), with requests and website pages
- Automatic acceptance on independent evidence, **off** until a reader version is named
  (migration `filings/V5`)
- An accuracy report against XBRL and its page
- AI risk notes from chosen report pages (migration `filings/V6`) and plain-words
  explanations of a score (migration `research/V2`), with a preview of what is sent,
  checks on the reply, requests and pages
- A client for the language model, with limits, a pause after failures, reuse of stored
  replies and a record of each call (migrations `ai/V1` to `V3`)

#### Changed

- The scorecard is version 2: it records that lenders are scored without capital data
  when it is unknown and that a bank's own bad-loan ratio may be used. The numbers are
  those of version 1

#### Fixed

- Reading of layouts found in a real report
- Pages not shown to be the company's own statements are refused
- A bank's totals are no longer taken from the wrong lines of its report

#### Not done

- Measuring accuracy and switching automatic acceptance on
- Reading scanned reports: set aside by the owner; an OCR trial read no page
- Bank annual reports (nothing was read at the last check) and protected files

#### Decided

- Figures are read by code, never by AI
  ([ADR 0024](docs/adr/0024-figures-read-by-code-never-by-ai.md) to
  [ADR 0029](docs/adr/0029-research-may-use-ai.md))
- The NVIDIA terms allow trial and evaluation use only
  ([notes](docs/research/ai-terms-and-models.md))

### Fund history and top funds (RFC 0004)

#### Added

- A backfill of five years of NAVs for every Direct Growth fund, started with
  `scripts/portfolio.ps1 download-funds` or `"scope":"DIRECT_GROWTH"` on the NAV job
  request. No SIP is needed. **No permission has been obtained**
  ([ADR 0022](docs/adr/0022-past-navs-for-all-direct-growth-funds.md));
  `finance.marketdata.nav.backfill-enabled=false` switches it off
- Fund categories read from the publisher's files (migration `marketdata/V6`)
- Fund ranking by category in four groups, with the funds left out counted by reason,
  and `GET /api/v1/research/fund-rankings`
- Top funds page on the website

#### Verified

- First real five-year download on 2026-12-24; the owner checked the pages with real
  funds, and one fund matched the fund house
- Not recorded: the download's time, memory use and database growth

### Continuous integration

#### Added

- GitHub Actions workflow: `mvnw verify` against a PostgreSQL 17 service, and the
  website's tests and build, on every push and pull request. Not yet confirmed to
  pass

### Phase 2: SIP tracking and first graphs

#### Added

- Event relay: outbox events reach each consumer with its own retries; dead
  deliveries can be listed and retried
- SIPs and transactions: monthly purchases, units from the NAV or as entered, held
  units, invested, value, gain, XIRR and a value history
- Accepting and rejecting held NAV rows, with every replaced price recorded
- NAV reload and backfill jobs. **No permission for loading past NAVs has been
  obtained**; `finance.marketdata.nav.backfill-enabled=false` switches it off
- Fund search and NAV history requests, and the portfolio, job and dead-delivery API
- Website: overview, fund price graph with a stale-price warning, investments and
  held prices, in light and dark modes. Built with
  `npm --prefix web-ui ci` and `npm --prefix web-ui run build`
- `scripts/portfolio.ps1` to add a SIP or start a backfill (Windows PowerShell 5.1)
- `scripts/backup.ps1` to dump the database to `data/backup/` (not encrypted)
- Tests comparing XIRR with saved Excel answers, and a kill test of event delivery

#### Fixed

- NAV files that write a price as `16.` or `.1701` are read
- XIRR counts a purchase on the date of the price that gave its units, not the date it
  was ordered

#### Changed

- Outbox events are now delivered instead of accumulating
- The held-rows list gives `id`, `resolution` and `acceptable`, undecided rows first
- Responses carry `Content-Security-Policy: default-src 'self'`

#### Not done

- The first real backfill, and comparing computed units with an account statement
- The owner's browser check of the held prices page

### Phase 1: workflow engine and fund NAV collection

#### Added

- Workflow engine on PostgreSQL: versioned definitions, a step queue with leases and
  heartbeats, retries with backoff, step timeouts, deferral, lease recovery,
  graceful shutdown, and an outbox table
- Daily scheduling: one run per day, started when the application is first running
  and online
- `engine` and `marketdata` database tables
- Workflow `marketdata.nav-collection`: downloads the latest AMFI NAV file and a
  history range, keeps the raw files, checks them, stores NAVs and holds doubtful
  rows. **The daily run is on by default**, although the publisher's terms do not
  clearly allow it; this is an accepted risk, not a permission (see the README).
  `finance.marketdata.nav.schedule-enabled=false` switches it off
- REST API for workflows, runs, retries, the NAV summary and held rows
  ([docs/api.md](docs/api.md))
- `scripts/engine.ps1` to list, start and retry runs (Windows PowerShell 5.1 only)
- Tests that kill the process during a run and check the recovery
- Database timeouts and a connection pool of 5

#### Changed

- The default port is 8090
- The schema boundary scan covers more SQL forms, and test code is held more tightly
  to the test database

#### Not included

- Outbox relay and event consumers, accepting held rows, loading past years of
  NAVs, the website, AI calls
- A verified real scheduled run against the publisher

### Phase 0: project skeleton

#### Added

- Spring Boot 4.2.1 application on Java 21, built with the Maven wrapper
  (Maven 3.9.16)
- UTC `Clock` bean
- Packages for the `engine`, `marketdata`, `filings`, `research`, `portfolio`, `ai`
  and `web` modules, and tests that enforce their boundaries (ArchUnit 1.5.1 and a
  scan for references to another module's schema)
- Six database schemas, each migrated by Flyway with its own history table
- `.env` configuration; startup stops with a message if `DB_PASSWORD` or
  `APP_PASSWORD` is blank
- Single-user HTTP Basic login, CSRF protection, server bound to `127.0.0.1`
- Health, liveness and readiness endpoints without login; `info` and `metrics` with
  login
- `X-Trace-Id` on every response, the same ID in the logs, and one log line per
  request
- Graceful shutdown with a 30 second limit
- Database test support that only allows `finance_engine_test`

#### Not included

- Workflow engine, data collection, AI calls and web site (later phases)
- Application container and Testcontainers
  ([ADR 0009](docs/adr/0009-installed-postgres-no-docker.md))
