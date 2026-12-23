# Changelog

## 0.1.0-SNAPSHOT (unreleased)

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
