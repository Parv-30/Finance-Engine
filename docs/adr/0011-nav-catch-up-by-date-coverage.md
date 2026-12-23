# 0011: NAV catch-up follows date coverage, not missed schedules

Status: accepted with RFC 0002, 2026-12-23

**Decision:** missed days get no runs of their own. The NAV workflow records the
last date covered by the history download and fetches from there, with a 7-day
overlap.
**Why:** the latest-NAV file cannot supply missed days; coverage also repairs failed
runs and late publications.
**Trade-off:** depends on a history source that is not yet verified, and a long gap
takes several runs.
