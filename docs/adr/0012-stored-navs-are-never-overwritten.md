# 0012: A stored NAV is never overwritten

Status: accepted with RFC 0002, 2026-12-23

**Decision:** NAVs are inserted only, keyed by scheme and date. A different value for
an existing key is held for review.
**Why:** loading is safe to repeat in any order, and a bad file cannot damage good
data.
**Trade-off:** genuine corrections wait for the owner.
