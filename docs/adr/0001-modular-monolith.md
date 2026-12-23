# 0001: One application with separate modules

Status: accepted, 2026-12-23

**Decision:** one Spring Boot application; each module owns a database schema.
**Why:** one developer, one user; microservices add work without a benefit now.
**Trade-off:** modules cannot be deployed separately. Boundaries are enforced by
a test so that splitting later stays possible.
