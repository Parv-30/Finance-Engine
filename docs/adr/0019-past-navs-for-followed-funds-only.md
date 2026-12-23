# 0019: Past NAVs are stored for followed funds only

Status: accepted with RFC 0003, 2026-12-23

**Decision:** a backfill stores rows only for funds the owner follows, and keeps each
downloaded file whole. Daily collection still stores every fund.
**Why:** years of every fund's NAVs would fill the database of a small machine; other
funds can be loaded from the kept files without downloading again.
**Trade-off:** history completeness is tracked per fund, and a newly followed fund
needs a reload.
