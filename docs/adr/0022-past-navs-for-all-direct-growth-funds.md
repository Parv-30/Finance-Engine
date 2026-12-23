# 0022: Past NAVs are stored for all Direct Growth funds

Status: accepted with RFC 0004, approved by the owner, 2026-12-24

**Decision:** on the owner's request, a backfill may store five years of NAVs for every
Direct Growth fund, not only held ones. Request pace, refusal handling and the
`backfill-enabled` switch are as before. Extends ADR 0019 and ADR 0021.
**Why:** the owner holds nothing yet, and funds cannot be compared without history.
**Trade-off:** this stores much more of the publisher's data and is closer to the
terms' "significant portion" prohibition. No permission has been obtained; the risk
is the owner's.
