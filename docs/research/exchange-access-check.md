# Can a plain program collect result files (XBRL) from BSE and NSE?

Checked 24 December 2026, about 06:19 to 06:26 UTC, from the owner's machine.

## How it was checked
- User agent `finance-engine/0.1 (automated; personal research)`, plain GETs with curl.
- No cookies sent, no proxy, no sign-up, at least 11 seconds between requests.
- At most 8 requests per host; a host is dropped at its first refusal.
- One day, one machine, a handful of requests. It does not show what happens at
  higher volume or on another day.

## Verdict

| Exchange | Results page | Data endpoint used by the page | XBRL file | Overall |
|---|---|---|---|---|
| NSE | Yes (200) | Yes (200, JSON) | Yes (200) | **Yes** |
| BSE | Page shell only (200) | **Not confirmed**; the API host answered 403 | Yes (200), found through the RSS feed | **Partly: new filings yes, API no** |

Both sites' terms forbid automated collection (see below). "Yes" means technically
reachable, not permitted.

## NSE

`www.nseindia.com` answers 301 to `www.nseindia.in`.

| What | Address | Result |
|---|---|---|
| Results page | `https://www.nseindia.in/companies-listing/corporate-filings-financial-results` | 200 |
| Data, older results | `https://www.nseindia.in/api/corporates-financial-results?index=equities&period=Quarterly` | 200, 3,816 records, 2.9 MB |
| Integrated filing page | `https://www.nseindia.in/companies-listing/corporate-integrated-filing?integratedType=integratedfilingfinancials` | 200 |
| Data, integrated filings | `https://www.nseindia.in/api/integrated-filing-results` | 200, but `"no data found"` without parameters |
| Feed, integrated filings | `https://nsearchives.nseindia.in/content/RSS/Integrated_Filing_Financials.xml` | 200, 20 items, 22 to 24 December |
| Feed, older results | `https://nsearchives.nseindia.in/content/RSS/Financial_Results.xml` | 200, 3 items, no file links |
| XBRL, older | `https://nsearchives.nseindia.in/corporate/xbrl/INDAS_121277_1705282_30072026051753.xml` | 200, 20 KB |
| XBRL, current | `https://nsearchives.nseindia.com/corporate/xbrl/INTEGRATED_FILING_NBFC_INDAS_1767926_24122026102845_WEB.xml` | 200, 64 KB |

Address patterns:
- Older: `/corporate/xbrl/INDAS_<number>_<number>_<ddMMyyyyHHmmss>.xml`
- Current: `/corporate/xbrl/INTEGRATED_FILING_[NBFC_]INDAS_<number>_<ddMMyyyyHHmmss>_WEB.xml`

The names cannot be predicted. Take them from the feed or the JSON (`xbrl` field).

Notes:
- The older data endpoint's latest period end is **31 December 2024**. Later
  quarters are filed as "integrated filings", so current work needs the feed or
  the integrated endpoint.
- The integrated endpoint's parameters were not worked out (request limit
  reached). Its history is therefore untested.
- 18 of the older records have a placeholder link ending `/-` instead of a file.
- The page sets Akamai bot-management cookies (`_abck`, `bm_sz`). Requests without
  them worked, but NSE can tighten this at any time.

## BSE

| What | Address | Result |
|---|---|---|
| Results page | `https://www.bseindia.com/corporates/Comp_Resultsnew.aspx` (301 to `/corporates/Comp_Resultsnew`) | 200, an empty app shell; the data is loaded by script |
| Data endpoint of the results page | not identified | Its script file was not fetched (request limit) |
| API host | `https://api.bseindia.com/BseIndiaAPI/api/SensexGraphData/w?...` | **403 Access Denied**; host dropped |
| Feed | `https://www.bseindia.com/Data/XML/FinancialResultsFeed.aspx` | 200, 6 items (3 companies) |
| XBRL, XML | `https://www.bseindia.com/XBRLFILES/IFNBFCDuplicateUploadDocument/Integrated_Finance_NBFC500173_24122026102827_IFNBFC.xml` | 200, 104 KB |
| XBRL, inline (HTML) | `https://www.bseindia.com/XBRLFILES/IFIndasDuplicateUploadDocument/Integrated_Finance_Ind_As_507205_24122026113626_IFIndAs.html` | 200, 584 KB |

The 403 was on a different endpoint of the API host (an index graph, the only API
address visible in the main script). The results data most likely sits on the same
host, so treat it as closed to this program; this was not tested directly.

Address pattern:
`/XBRLFILES/IF<type>DuplicateUploadDocument/Integrated_Finance_<type><scrip code>_<ddMMyyyyHHmmss>_IF<type>.<xml|html>`
(the separators vary by type, so take the link from the feed).

In the feed, the NBFC filing is `.xml` and the Ind AS filings are inline XBRL
`.html`, so a parser would need to read both.

With a feed of only 6 items, filings can be missed in a busy results season, and
there is no tested way to fetch older ones.

## robots.txt

| Host | Result |
|---|---|
| `www.nseindia.com` | 301 to `www.nseindia.in/robots.txt` |
| `www.nseindia.in` | `User-agent: *`, `Allow: /`, `Disallow: /market-data-test` |
| `nsearchives.nseindia.in` | 404, none |
| `www.bseindia.com` | 200, but returns the site's HTML page, so there are no rules |
| `api.bseindia.com`, `nsearchives.nseindia.com` | not requested |

## Terms of use

**NSE**, `https://www.nseindia.in/static/nse-terms-of-use`, read 24 December 2026:
> "prohibited to conduct any systematic or automated data collection activities"

The same page also bars copying or storing site content without NSE's prior written
permission, with an exception for material offered for download.

**BSE**, `https://beta.bseindia.com/static/about/website_policy.html`, read
24 December 2026:
> "should not conduct any systematic or automated data collection activities"

The clause goes on to name scraping and data extraction, and allows it only with
BSE's express written consent. This copy is on BSE's `beta` subdomain; the terms
on the main site were not read.

## Recommendation

1. Use **NSE** as the source. Read the integrated filing feed, then download only
   the XBRL files for companies that are tracked. One source is enough for
   companies listed on both exchanges.
2. Poll the feed about every 15 to 30 minutes in results season, less often
   otherwise. It holds 20 items, so record a gap when the oldest item is newer
   than the last one seen.
3. Keep BSE as an optional second feed for BSE-only companies. Do not use
   `api.bseindia.com`.
4. For past quarters, keep importing files by hand until the integrated endpoint's
   parameters are confirmed.
5. Build in the stop rule: on the first 403, 429 or challenge page, switch that
   host off with a timer, alert the owner and do not retry on its own. At least 10
   seconds between requests, one at a time, and cache every file.
6. The terms forbid this on both exchanges. The owner has accepted that risk; the
   consequence could be a block or a complaint. Asking the exchange for written
   permission, or buying its data feed, removes the risk.
