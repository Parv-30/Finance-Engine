# 0009: Installed PostgreSQL, no Docker in phase 0

Status: owner decision, 2026-12-23

**Decision:** the app uses the PostgreSQL 17 installed on the machine
(`localhost:5432`), database `finance_engine`. Database tests use
`finance_engine_test`. Both are owned by login role `finance`. Phase 0 needs neither
Docker nor Testcontainers; packaging the app in containers is deferred.
**Why:** the machine is short of RAM, and the database server is already installed.
**Trade-off:** setup is a manual step and the server version and settings are not
pinned by the project. One role owns both databases, so keeping tests out of real
data rests on checks in the test code, not on database permissions.
