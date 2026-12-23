# 0021: Past NAVs are downloaded at the owner's risk

Status: accepted with RFC 0003, 2026-12-23

**Decision:** past NAVs are downloaded from the publisher without its permission: held
funds only are stored, from the first SIP date, with one request every 2 minutes.
`backfill-enabled=false` switches it off.
**Why:** graphs and computed units need history, and the owner chose not to wait for
permission.
**Trade-off:** the publisher's terms do not clearly allow it. The risk is accepted by
the owner; no permission has been obtained.
