# 0008: Steps run at least once and commit once

Status: accepted with RFC 0001, 2026-12-23

**Decision:** workers hold a lease with a token. A step's database writes and
events run in the engine's completion transaction, only if the token still matches.
**Why:** a killed or slow worker can neither lose nor duplicate stored data.
**Trade-off:** relies on one database, and handlers must not write while executing.
