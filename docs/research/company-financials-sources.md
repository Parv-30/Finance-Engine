# Where to get company financials

Balance sheet, profit and loss and cash flow for Indian listed companies, for a personal,
non-commercial tool. Checked **23 December 2026**. This is not legal advice.

Terms are given in plain words with a link; only the key NSE clause and the law are quoted.
How much to trust each one:
- **[page]**: the page was opened.
- **[excerpt]**: seen only as a search result excerpt; the page did not open. Check it before relying on it.
- **[not read]**: the terms could not be read.

## Comparison

| Source | Data and years | Standalone / consolidated | Format | Cost | Automate? | Store for own use? |
|---|---|---|---|---|---|---|
| NSE filings | Results; balance sheet and cash flow half-yearly. Older years not confirmed | Both, where there are subsidiaries | XBRL, PDF | Free by hand; data feed ₹5–10.6 lakh a year | No | Needs written permission |
| BSE filings | Same filings | Both | XBRL, PDF | Free by hand | No permission found | Reproduction restricted |
| Company investor pages | Annual reports; years vary by company | Both, in annual reports | PDF | Free | Varies by site | Varies by site |
| MCA | Filed financial statements | As filed | Attachments to forms | About ₹100 per company (unofficial) | Not read | Not read |
| SEBI | No structured statements found | n/a | n/a | n/a | n/a | n/a |
| Open datasets | Kaggle set, about 4,400 companies, to about 2023 | Unknown | Files | Free | n/a | Licence not read |
| EODHD (paid API) | All three statements; "from 2000" outside the US | Unknown | JSON | US$59.99 a month or 599.90 a year | Yes, it is an API | Yes |
| indianapi.in | All three statements; years not stated | Unknown | JSON | Free plan; paid prices not read | Yes, it is an API | Terms silent |
| Screener | About 10 to 12 years (sources differ) | Both (not checked) | Web, Excel | Free; Premium ₹4,999 a year | No permission found | Unclear |

## NSE and BSE

**Data.** Listed companies file results with both exchanges in PDF and XBRL. Under the listing
rules (Regulation 33), the balance sheet and cash flow statement come **half-yearly**, so the
first and third quarters have profit and loss only
([Regulation 33](https://ca2013.com/lodr-regulation-33/) [page, unofficial copy]).
From the March 2025 quarter NSE lists results under "Integrated Filing - Financials"
[excerpt]. How far back XBRL goes was not confirmed.

**NSE terms** ([Terms of Use](https://www.nseindia.com/static/nse-terms-of-use)) [excerpt]:
the terms bar "systematic or automated data collection activities (including scraping",
data mining and extraction). Copying, storing or redistributing content
needs NSE's prior written permission. The page itself did not open.

**NSE paid data** ([price list, March 2026](https://nsearchives.nseindia.com/web/mediaattachment/2026-03/NSE_Pricing_file_-_Domestic_clients_20260309171343.pdf)) [excerpt]:
corporate data ₹10,60,000 a year; end-of-day corporate data ₹5,00,000 a year.

**NSE research data.** NSE has a request form for research data that includes financial results,
limited to academic, non-commercial use
([data for research](https://www.nseindia.com/static/research/initiatives-data-for-research)) [excerpt].
Whether a private individual qualifies was not found.

**BSE terms** [excerpt]: the [website policy](https://beta.bseindia.com/static/about/website_policy.html)
says BSE owns the copyright and bars reproducing the information on other sites or in electronic
retrieval systems. A [BSE document disclaimer](https://mock.bseindia.com/static/fpi/Disclaimer.aspx)
says no part may be reproduced, stored or transmitted without BSE's written permission. No clause naming scraping was found. BSE refused the page requests, so its current
terms are **[not read]**.

**Earlier finding, "no official permission to automate NSE/BSE downloads": confirmed.**
It is stronger for NSE, which appears to forbid it outright (excerpt). For BSE no permission
and no explicit ban was found.

## Company investor pages

Listed companies publish annual reports with standalone and consolidated statements. This is the
original audited document, with page numbers. Each site has its own terms. The HDFC Bank
([usage terms](https://www.hdfc.bank.in/useful-links/website-usage-terms)) and Infosys
([terms](https://www.infosys.com/terms-of-use.html)) pages refused the request, so **no company's
terms were read**. Do not assume automated download is allowed.

Indian copyright law allows "a fair dealing with any work, not being a computer programme" for
"private or personal use, including research"
([section 52(1)(a)](https://copyright.gov.in/Copyright_Act_1957/chapter_xi.html)) [page].
It may not override a site's terms of use; that question was not settled.

## MCA, SEBI, open data

- **MCA.** Filed statements can be viewed after login and a fee. Unofficial guides give ₹100
  per company ([example](https://rocwork.in/resources/how-to-download-all-documents-from-mca)).
  Terms **[not read]** (request refused). Not practical for this tool.
- **SEBI.** Sets the filing rules; no source of company statements was found there. Its
  [website policy](https://www.sebi.gov.in/website-policy.html) [page] allows reproduction
  only after asking permission by email.
- **data.gov.in.** No listed-company statement dataset was found (one search only).
- **Kaggle** ([dataset](https://www.kaggle.com/datasets/sameerprogrammer/detailed-financial-data-of-4456-nse-and-bse-company)),
  named in the design as the first load. Its licence, origin and years could **not be read**.
  It has no link from a figure to a filing.

## APIs

- **EODHD.** [Terms](https://eodhd.com/financial-apis/terms-conditions) [page]: individuals may
  store and analyse the data for private, non-commercial use; redistribution is banned. Nothing was found on keeping data after cancelling.
  [Pricing](https://eodhd.com/pricing) [page]: the free plan has **no fundamentals**; they need
  the US$59.99 plan. It has pages for NSE companies, but depth for India and whether figures are
  standalone or consolidated are unknown.
- **indianapi.in.** [Terms](https://indianapi.in/legal/terms) [page]: the APIs may be used
  for any purpose, commercial or not. No data source is named, accuracy is not guaranteed,
  and storage is not mentioned. It cannot show that it may pass on the data.
- **Financial Modeling Prep.** Terms **[not read]** (request refused).
- **NSE/BSE scraper services** (for example on Apify) do not give any right the exchanges have
  not given. Do not use.

## Third-party sites

- **Screener.** [Terms](https://www.screener.in/guides/terms) [page]: licence only for temporary,
  personal, non-commercial viewing; it bars copying the materials and mirroring them, and
  says downloaded materials must be destroyed if the licence ends. Scraping is not mentioned.
  The [plans page](https://www.screener.in/premium/) [page] offers Excel export features to free
  users, which sits awkwardly with the terms. Screener says it has no API [excerpt].
- **Trendlyne.** [Terms](https://trendlyne.com/terms) [page]: bars copying, storing
  or publishing content without written permission.
- **Tickertape.** [Terms](https://tickertape.in/meta/terms) [page]: allows downloading for
  personal, non-commercial use, but otherwise bars copying and distributing.

None of these links a figure to a filing and page.

## Recommendation

**Import files that the owner downloads by hand. Do not automate any exchange or website.**

1. The owner saves annual reports (PDF) from each company's own investor page, and XBRL results
   from the exchange or company page, into a local folder.
2. The tool reads that folder. It takes figures from XBRL with code, checks them, and stores the
   file name, file hash, source address, period, standalone or consolidated, and XBRL tag.
3. PDFs hold the history that XBRL lacks, and are read in the later filing-reader phase.
4. Keep the files and figures on this machine. Never commit or publish them.

Why: no fee, original figures with full provenance, and nothing automated. The cost is manual
work, so it suits a short watchlist, not the whole market. It is still not clear permission:
NSE's terms restrict storing even by hand (excerpt), so prefer the company's own page.

## Fallback

If hand downloading is too much work, or a wide screen across many companies is needed:
**EODHD Fundamentals** (US$59.99 a month), the one source read that clearly allows personal
storage. Before relying on it, buy one month and compare a few companies against their annual
reports for coverage, years, consolidated figures and errors. Its figures have no filing or page,
so mark them as vendor data and never let them overwrite filing data.

## The owner must decide

1. **How many companies?** A watchlist fits hand downloading; the whole market does not.
2. **Any money for data?** None, or about US$60 a month.
3. **Accept hand downloading from exchanges** despite NSE's storage clause, or use only company
   pages, or first ask NSE and BSE in writing.
4. **Source rule for XBRL.** XBRL has no page numbers. Is file plus tag enough?
5. **Keep the Kaggle load?** Only if its licence is checked, and as unverified data.
6. **Read in a browser before design is final:** NSE terms, BSE terms, and the terms of the
   first few companies on the watchlist.
