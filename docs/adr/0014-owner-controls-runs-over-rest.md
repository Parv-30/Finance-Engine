# 0014: Runs are seen and started through the REST API

Status: accepted with RFC 0002, 2026-12-23

**Decision:** versioned endpoints under `/api/v1`, with a small PowerShell script for
the two that change state.
**Why:** the site in phase 2 uses the same API, and CSRF protection stays on.
**Trade-off:** until then, output is raw JSON.
