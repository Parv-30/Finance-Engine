# 0004: One Maven module, boundaries checked by tests

Status: accepted with RFC 0001, 2026-12-23

**Decision:** one Maven module; each application module has an `api` and an
`internal` package; ArchUnit and a schema scan in the test run enforce the rules.
**Why:** one build file and the same protection for one developer.
**Trade-off:** a breach is found by tests, not by the compiler or the database.
