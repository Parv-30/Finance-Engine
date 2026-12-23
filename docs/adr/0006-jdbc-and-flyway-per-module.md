# 0006: Plain JDBC and one Flyway run per module

Status: accepted with RFC 0001, 2026-12-23

**Decision:** use Spring `JdbcClient`, not JPA. Each module's schema has its own
migration folder, history table and version numbers.
**Why:** the engine needs exact SQL (row locks, conditional updates, upserts), and
separate histories avoid version collisions between modules.
**Trade-off:** more hand-written SQL and row mapping, and a small migration bean.
