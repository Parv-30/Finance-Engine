# 0013: Downloaded files are kept on disk

Status: accepted with RFC 0002, 2026-12-23

**Decision:** a fetch step saves the raw file, compressed, under `data/`, named by
its SHA-256 hash; a separate step loads it. The database holds the hash and path.
**Why:** every NAV traces to its source line, and a failed load can be replayed on
the same input without downloading again.
**Trade-off:** `data/` must be backed up with the database and grows over time.
