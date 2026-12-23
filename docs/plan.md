# Plan

Each phase starts with an RFC, which breaks it into tasks, and ends with a report
and the owner's approval.

| Phase | Result | Acceptance criteria | Status |
|---|---|---|---|
| 0 | Skeleton and first RFC | `mvn verify` passes, `docker compose up` starts app and database, module boundary test exists, RFC 0001 approved | RFC in review |
| 1 | Engine collecting fund NAVs | Scheduled NAV workflow runs; killing a worker mid-run loses and duplicates nothing | Not started |
| 2 | SIP tracking and first graphs | Value and XIRR match a hand-worked example; NAV and SIP graphs shown | Not started |
| 3 | Stock data, scoring, shortlists | About 50 companies loaded; scores match hand-worked examples; shortlist saved | Not started |
| 4 | AI filing reader | Accuracy measured against XBRL; every figure links to its page | Not started |
| 5 | AI repair, Ask, alerts | Injected failures scored (fixed out of total); answers cite sources | Not started |

## Current tasks
Phase 0, from RFC 0001. Start only after the RFC is approved. Do them in order:
each depends on the one before, and `pom.xml`, `application.yml` and
`compose.yaml` have one owner at a time.

Java paths below are under `src/main/java/com/financeengine/` (main) or
`src/test/java/com/financeengine/` (test).

### 0.1 Maven build and entry point. Status: Not started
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
- `mvn test` passes without Docker

### 0.3 Database and migrations. Status: Not started
Owns: main `platform/db/**`, test `platform/db/**`, test `support/**`,
`src/main/resources/application.yml`, `src/main/resources/db/**`, `compose.yaml`,
`.env.example`.

- `compose.yaml` has the `db` service as in the RFC, and it becomes healthy
- `.env.example` lists `DB_PASSWORD`, `APP_PASSWORD`, `NVIDIA_API_KEY`, all empty
- a Testcontainers `*IT` starts the application and finds the six schemas, each
  with its own Flyway history table
- starting twice against the same database succeeds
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
- `mvn verify` passes with output shown

### 0.5 Application container. Status: Not started
Owns: `Dockerfile`, `.dockerignore`, `compose.yaml`.

- with a filled `.env`, `docker compose up --build` on a clean volume brings `db`
  and `app` to healthy
- both ports are bound to `127.0.0.1`; the app runs as a non-root user
- `NVIDIA_API_KEY` is not passed to the container and is not needed
- `.env` is not copied into the image
- a missing `DB_PASSWORD` or `APP_PASSWORD` gives a clear error
- commands and their output are in the report
