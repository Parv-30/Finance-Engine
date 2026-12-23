# Stock source check (task 3.1)

Checked 2026-12-24. RFC: `docs/rfcs/0005-stocks-and-shortlists.md`.

The companies are **examples for testing the sources, not recommendations**. This is a
reading of public pages, not legal advice. Verdicts below are proposals: the owner reads
the terms and sets each one.

## Result

**No site read here expressly permits automated collection.** One, HDFC Bank, could be
fetched by the scraper if the owner accepts the risk of terms that do not mention
automation.

| Company | robots.txt | Terms | Documents reachable by the scraper | Proposed verdict |
|---|---|---|---|---|
| HDFC Bank | allows | read; silent on automation | yes, PDF links in plain HTML | `UNCLEAR` |
| ICICI Bank | forbids `*.pdf`, `*.xls`, `*.doc` | read; silent on automation | no | `UNCLEAR`, hand route only |
| Asian Paints | forbids `/*.pdf$` | read; no copying | no | `FORBIDDEN` |
| Maruti Suzuki | allows pages | read; no extraction without consent | none found | `FORBIDDEN` |
| Infosys | 403 | not read | no | unread |
| Hindustan Unilever | 403 | not read | no | unread |
| TCS | 403 | not read | no | unread |

Infosys, Hindustan Unilever and HDFC Bank's old address were tried first; the others
were added so that enough terms could be read.

## How it was checked

Plain `GET` requests identified as `finance-engine/0.1 (automated; personal research)`.
No sign-up, no form, nothing accepted, no document downloaded, no request to NSE or BSE.
After a 403 on a host, no further request was made to it. Between one and nine requests
went to each host, not always 10 seconds apart. HTML, robots.txt and sitemaps only.

## By company

### HDFC Bank (bank)

- `www.hdfcbank.com/robots.txt`: 403, a Cloudflare DNS error page. The bank's current
  address is `www.hdfc.bank.in`, which its terms name as the site.
- robots.txt (`www.hdfc.bank.in`): 200. Two `*` groups: `Allow: /` and
  `Disallow: /homeloans-cug`.
- Terms: <https://www.hdfc.bank.in/useful-links/website-usage-terms>. The governing
  clause bars copying and entering content into a database, "except that which I may
  download for my own personal, non-commercial use". Nothing on robots or automated
  access was found.
- Investor page: <https://www.hdfc.bank.in/about-us/investor-relations>. 93 PDF links in
  plain HTML, including the 2025-26 annual report and quarterly results. Sub pages
  `annual-reports` and `financial-results` exist and were not opened.
- Formats: PDF. No XBRL link or mention on the page.

### ICICI Bank (bank)

- `www.icicibank.com/robots.txt` redirects to `www.icici.bank.in`.
- robots.txt: 200. For `*`, disallows `*.pdf`, `*.xls`, `*.doc`, `*.docx` among others.
- Terms: <https://www.icici.bank.in/disclaimer>. "You may download material displayed on
  the Site for noncommercial, personal use only". Also bars reuse without written
  permission for public or commercial purposes. Nothing on automated access was found.
- Annual report page: <https://www.icici.bank.in/about-us/annual>. Year links are in the
  HTML, but no annual report PDF link was found on it or on the 2025 page, so the list
  appears to be built by script.

### Asian Paints (general)

- robots.txt: 200. For `*`, `Disallow: /*.pdf$` and `Disallow: */company-info/`, on both
  `www.asianpaints.com` and `static.asianpaints.com`.
- Terms: <https://www.asianpaints.com/footer-links/terms-and-conditions.html>. Access is
  "only for personal, non-commercial, transitory viewing only", and materials may not be
  modified or copied. Downloaded materials must be destroyed when permission ends.
- Investor page: <https://www.asianpaints.com/more/investors.html>. The latest annual
  report link is in plain HTML and points to `static.asianpaints.com`. Older annual
  reports were not found as links.
- Formats: PDF. No XBRL seen.

### Maruti Suzuki (general)

- robots.txt: 200. Disallows a few paths such as `/amp/` and `/*.plain.html`.
- Terms: <https://www.marutisuzuki.com/arena/terms-of-use>, found through the sitemap,
  says it covers all the company's websites. Users agree to "not extract or re-utilise
  whole or part of any content on this website" without written consent.
- Investor pages: `/corporate/investors` redirects to `/corporate/investor-contacts`.
  Neither that page nor `/corporate/investors/company-updates` had a document link in its
  HTML.

### Infosys, Hindustan Unilever, TCS

`robots.txt` on `www.infosys.com`, `www.hul.co.in` and `www.tcs.com` returned 403. Under
the RFC that means no fetching. Terms, formats and links were not read. The owner can
open these sites in a browser and save files by hand, after reading their terms.

## Points for tasks 3.3 and 3.4

- robots rules need `*` and `$` wildcards; several `*` groups must be merged; blank lines
  can fall inside a group (Asian Paints).
- One file came gzip-compressed although no compression was asked for (a Maruti
  sitemap). One robots.txt had content type `text/x-robots` (ICICI).
- Documents can sit on another host (`static.asianpaints.com`), which needs its own
  robots.txt read and a `document_hosts` entry.
- HDFC Bank pages are about 1.7 MB of HTML.
- Banks have moved to `.bank.in` addresses.

## XBRL tags and price layout: not recorded

No hand-saved files exist, so tag names, how far back XBRL goes and the price file layout
are **unknown**. No XBRL was seen on any company page read. The XBRL mapping (task 3.6)
and the bhavcopy layout (task 3.7) are blocked until the files below are saved.

### Files for the owner to save

Save in a browser, after reading the exchange's terms (RFC open questions 1 and 2). The
exchange pages below were **not opened** during this check, so menu names and addresses
may differ.

XBRL, into `data/filings/inbox/`, from NSE Corporate Filings, Financial Results
(`https://www.nseindia.com/companies-listing/corporate-filings-financial-results`) or
Integrated Filing, Financials, for newer periods. BSE's company page, Financials,
Results, is the alternative.

| # | Company | Period | Basis |
|---|---|---|---|
| 1 | Asian Paints | year ended 31 March 2026 | consolidated |
| 2 | Asian Paints | year ended 31 March 2026 | standalone |
| 3 | HDFC Bank | year ended 31 March 2026 | consolidated |
| 4 | HDFC Bank | year ended 31 March 2026 | standalone |
| 5 | Asian Paints | the oldest year that offers XBRL | consolidated |
| 6 | HDFC Bank | the oldest year that offers XBRL | consolidated |

Take the annual, audited filing that includes the balance sheet. Note the year of files
5 and 6. Keep the file names as downloaded.

Prices, into `data/prices/inbox/`, from NSE All Reports
(`https://www.nseindia.com/all-reports`), the capital market bhavcopy, unzipped:

| # | Date |
|---|---|
| 7 | the latest trading day |
| 8 | the last trading day of March 2026 |
| 9 | the last trading day of March 2023 (its layout may be older) |

Both folders are under `data/`, which must stay out of Git.

## Fixtures

Made-up files in `src/test/resources/filings/sheet/`, in the sheet format of the RFC:

| File | Use |
|---|---|
| `general-example.csv` | figures of the RFC's general example (Y-3, Y-1, Y) |
| `bank-example.csv` | figures of the bank example |
| `unbalanced-balance-sheet.csv` | should be held: assets differ from equity plus liabilities |
| `unreadable-line.csv` | should be rejected whole |

Figures are in crore (`unit_scale` 10000000); ISINs and document hashes are invented.
Prices are not in the sheet: use 345.60 (general) and 240 (bank). The bank example's
earnings per share (12) is chosen to give the RFC's P/E and P/B and does not equal profit
divided by shares. The RFC does not fix how `audited` unknown or an empty
`published_on` is written, and task 3.5 defines the required items, so these files may
need changes then.

No XBRL fixtures (no real tag names yet). Price fixtures belong to task 3.7 under
`marketdata`.
