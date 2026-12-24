# Changelog

## 0.1.0-SNAPSHOT (unreleased)

### Stocks and shortlists (RFC 0005), partly built

Only the company list and share prices are usable. No score or shortlist can be
produced, because company figures are not connected.

#### Added

- Requests to import share prices, decide held ones, read a company's prices and
  record corporate actions
- Requests for company scores, screening, rule sets and shortlists. Scoring,
  screening and saving a shortlist answer 409
- Reading a company's XBRL result file (general companies; banks not yet). Nothing
  calls it
- Storage of company documents and permitted sites, and a workflow to collect a
  site's documents. No web requests, so it cannot be set up

- A list of companies to study (migration `filings/V1`), the requests under
  `/api/v1/companies` and a Companies page
- Reading and checking a typed sheet of a company's figures; nothing is saved
- Company scoring (scorecard version 1) with warning signs
- A website downloader that follows `robots.txt`, off by default
  (`finance.filings.scrape-enabled`)
- Screening rules and saved shortlists (migration `research/V1`); screening is not
  connected to real figures or prices and there is no page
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

### Report reader (RFC 0006), partly built

Not usable: nothing is saved or shown, and there are no AI calls.

#### Added

- Reading words and positions from saved PDF reports, finding likely statement pages
  and drawing page images, with limits on size, pages and time
- Reading figures from statement tables by their labels, twice, with checks. Tested
  on made-up pages only; accuracy on real reports is unknown

#### Decided

- Approved designs for the stock pages and the report reader pages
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

#### Not verified

- The first real five-year download is still running; its time, memory use and
  database growth are not measured
- Rankings of real funds have not been checked against the publisher, and the page
  has not been reviewed with real funds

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

#### Changed

- Outbox events are now delivered instead of accumulating
- The held-rows list gives `id`, `resolution` and `acceptable`, undecided rows first
- Responses carry `Content-Security-Policy: default-src 'self'`

#### Not done

- The first real backfill, and comparing computed units with an account statement:
  no SIP has been entered yet
- The owner's browser check of the portfolio and held-prices pages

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
