# 0015: Scheduled workflows run once a day, when first online

Status: accepted with RFC 0002, 2026-12-23

**Decision:** a schedule is a time zone and a readiness check, not a cron time. The
scheduler starts the day's run, keyed by date, on the first tick where the check
passes. A step that loses the connection is deferred without using an attempt.
**Why:** the application runs on a laptop that may be off or offline at any set time.
**Trade-off:** the run time varies, and other kinds of schedule need a new contract.
