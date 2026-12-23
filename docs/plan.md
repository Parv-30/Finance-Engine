# Plan

Each phase starts with an RFC, which breaks it into tasks, and ends with a report
and the owner's approval.

| Phase | Result | Acceptance criteria | Status |
|---|---|---|---|
| 0 | Skeleton and first RFC | `mvn verify` passes, the app starts healthy on the local PostgreSQL, module boundary test exists, RFC 0001 approved | In progress |
| 1 | Engine collecting fund NAVs | Scheduled NAV workflow runs; killing a worker mid-run loses and duplicates nothing | Not started |
| 2 | SIP tracking and first graphs | Value and XIRR match a hand-worked example; NAV and SIP graphs shown | Not started |
| 3 | Stock data, scoring, shortlists | About 50 companies loaded; scores match hand-worked examples; shortlist saved | Not started |
| 4 | AI filing reader | Accuracy measured against XBRL; every figure links to its page | Not started |
| 5 | AI repair, Ask, alerts | Injected failures scored (fixed out of total); answers cite sources | Not started |

## Current tasks
Phase 0, from RFC 0001, approved. Do them in order:
each depends on the one before, and `pom.xml` and `application.yml` have one owner
at a time. Phase 0 does not use Docker (ADR 0009).

Before 0.3, the owner creates the role and both databases (SQL in the RFC) and
fills `.env` with `DB_PASSWORD` and `APP_PASSWORD`.

Java paths below are under `src/main/java/com/financeengine/` (main) or
`src/test/java/com/financeengine/` (test).

### 0.1 Maven build and entry point. Status: In progress
Owns: `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/**`, `.gitattributes`,
main `FinanceEngineApplication.java`, main `platform/time/**`,
test `platform/time/**`, `src/main/resources/application.yml`.

- `pom.xml` declares all phase 0 dependencies from the RFC, with Java 21 and
  Surefire (`*Test`) and Failsafe (`*IT`)
- versions verified against current releases and listed in the report
- a UTC `Clock` bean exists, with a unit test
- `./mvnw verify` passes with output shown

### 0.2 Module packages and boundary tests. Status: Not started
Owns: main `{engine,marketdata,filings,research,portfolio,ai,web,platform}/**/package-info.java`,
test `architecture/**`, `src/test/java/com/archfixture/**`.

- `api` and `internal` packages exist as the RFC describes
- the six ArchUnit rules and the schema scan are implemented
- each rule and the scan are shown to fail on a deliberately wrong fixture
- `mvn test` passes without a database

### 0.3 Database and migrations. Status: Not started
Owns: main `platform/db/**`, test `platform/db/**`, test `support/**`,
`src/test/resources/**`, `src/main/resources/application.yml`,
`src/main/resources/db/**`, `.env.example`.

- `.env.example` lists `DB_PASSWORD`, `APP_PASSWORD`, `NVIDIA_API_KEY`, all empty
- the app reads `DB_PASSWORD` from `.env`; a blank one stops startup with a message
  naming it
- an `*IT` starts the application on `finance_engine_test` and finds the six
  schemas, each with its own Flyway history table
- test support forces the test database and checks `current_database()` before any
  change, as in the RFC; a test shows the check rejects `finance_engine`
- schemas are dropped once per test run and tables truncated before each database
  test, shown with a scratch table; a second concurrent run fails clearly
- migrating twice against the same database succeeds
- `mvn verify` passes with output shown

### 0.4 Login, health, logging and trace IDs. Status: Not started
Owns: main `platform/security/**`, `platform/web/**`, `platform/trace/**` and the
same test paths, `src/main/resources/application.yml`, test `support/**`.

- health, liveness and readiness answer without login and show status only;
  readiness includes the database
- other requests without login get 401; with the password they are accepted;
  a state-changing request without a CSRF token gets 403
- blank `APP_PASSWORD` stops startup with a clear message
- every response has `X-Trace-Id`, matching `traceId` in the log
- graceful shutdown and structured logging are configurable as in the RFC
- `./mvnw spring-boot:run` starts on `finance_engine`, listens on `127.0.0.1` only
  and reports healthy, without `NVIDIA_API_KEY`; output shown
- `mvn verify` passes with output shown

### 0.5 Application container. Status: Deferred
Not part of phase 0 or its acceptance criteria. To be planned again when Docker can
be used on the machine.
