# 0011: NAV catch-up follows date coverage, not missed schedules

Status: accepted with RFC 0002, 2026-12-23

**Decision:** missed days get no runs of their own. The NAV workflow records the
last date covered by the history download and fetches from there, with a 7-day
overlap.
**Why:** the latest-NAV file cannot supply missed days; coverage also repairs failed
runs and late publications.
**Trade-off:** depends on the publisher's history report (confirmed working on
2026-12-23; its maximum date range is not known), and a long gap takes several runs.
