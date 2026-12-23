# 0007: Single user with HTTP Basic on localhost

Status: accepted with RFC 0001, 2026-12-23

**Decision:** one user, password from `.env`, HTTP Basic, ports bound to
`127.0.0.1`, CSRF protection on.
**Why:** the data includes a portfolio; this is the least setup that still stops
other local pages and processes.
**Trade-off:** no TLS or logout; revisit in phase 2 and before any remote access.
