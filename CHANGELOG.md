# Changelog

## 0.1.0-SNAPSHOT (unreleased)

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
