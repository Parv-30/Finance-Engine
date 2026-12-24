# 0023. Collect result files from NSE at the owner's risk

Date: 2026-12-24. Status: accepted by the owner.

## Context
The NSE terms of use forbid automated collection (`docs/research/exchange-access-check.md`).
Its integrated filing feed and XBRL files answered an honestly named program without
cookies or a browser identity. RFC 0005 refused the exchanges in code.

## Decision
The owner accepts the terms risk for personal use. The application may collect result
files of listed companies on the owner's list from the NSE feed, under these limits:

- it names itself; no browser identity, cookies, proxies or other way round a block
- at least 30 seconds between requests, at most 400 requests a day (raised by the owner on
  2026-12-24 from 20 a run, to finish the company list in one day)
- the first 403, 429 or challenge page switches collection off until the owner turns it
  on again; no automatic retry
- off by default; files stay on this machine and are not shared or committed

BSE stays excluded.

## Consequences
NSE may block the connection or object. The feed holds recent filings only; collecting
earlier years is untested.
