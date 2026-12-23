# 0020: Units are stored, and XIRR uses decimals only

Status: accepted with RFC 0003, 2026-12-23

**Decision:** each transaction stores its units, either entered from the statement,
which always wins, or worked out from a NAV known to be the right one. XIRR is solved
for a daily growth factor, so it needs only whole powers of `BigDecimal`.
**Why:** the statement is the truth, a guessed NAV must not reach a money figure, and
money code does not use `double`.
**Trade-off:** some rows stay pending until NAV history is complete or units are typed.
