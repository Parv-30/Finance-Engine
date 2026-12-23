# 0010: Scheduler and workers run inside the application

Status: accepted with RFC 0002, 2026-12-23

**Decision:** the scheduler, workers and lease recovery are loops in the one
application, polling PostgreSQL. Each step runs on a virtual thread with a timeout.
**Why:** one user, little memory; no new service or queue to run.
**Trade-off:** a crash stops the API and the engine together, and a thread that
ignores interruption can only be abandoned.
