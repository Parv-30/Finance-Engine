# 0017: Accepting a held row may replace a stored NAV

Status: proposed with RFC 0003; amends ADR 0012

**Decision:** loads still never overwrite a NAV. Only the owner, accepting one held
row, may replace it, and the old and new values are recorded.
**Why:** genuine corrections need a way in that stays traceable.
**Trade-off:** a stored NAV is no longer fixed for good; units worked out from it are
recalculated.
