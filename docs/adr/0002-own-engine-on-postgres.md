# 0002: Own workflow engine on PostgreSQL

Status: accepted, 2026-12-23

**Decision:** build the engine and job queue on PostgreSQL; no Temporal or Kafka.
**Why:** building it is a goal of the project, and one database keeps state and
outbox writes in one transaction.
**Trade-off:** more work and lower throughput than mature tools.
