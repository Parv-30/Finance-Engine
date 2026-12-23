# 0018: The site is static files served by the application

Status: proposed with RFC 0003

**Decision:** React, built with Vite by hand into the application's static files.
Login stays HTTP Basic (ADR 0007).
**Why:** one process and one port, no extra memory at run time, and no login change
for a single user on localhost.
**Trade-off:** `mvn verify` does not build or check the site; no logout or TLS.
