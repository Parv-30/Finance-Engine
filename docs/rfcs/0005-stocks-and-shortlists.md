# 0005: Stocks and shortlists

Status: approved by the owner with the recommended choices, 2026-12-24

## Context
Phase 3 (`docs/plan.md`) adds Indian listed companies: balance sheet and profit and
loss, share prices, scores calculated by code and saved shortlists. It is accepted when
about 50 companies are loaded, scores match hand-worked examples and a shortlist is
saved (see Open questions, 3). The engine, NAV data, portfolio and site exist from
phases 1 and 2. `filings` and `research` hold nothing yet.

The owner wants to research before investing, with a web scraper for company
financials, company websites first, each site's terms and crawl rules checked, never
posing as a person or getting around bot checks, and NSE or BSE only if the risk is
accepted after reading their terms. Little RAM, no Docker.

**What is known** (`docs/research/company-financials-sources.md`, 2026-12-23):

- NSE's terms appear to bar automated collection and need written permission to store
  content (search excerpt only; the page did not open). BSE's current terms were not
  read; no permission to automate was found.
- Company investor pages publish annual reports with standalone and consolidated
  statements. **No company's terms have been read.**
- Listed companies file results in XBRL with the exchanges. The balance sheet comes
  half-yearly. The Kaggle dataset's licence was not read.

**Unverified, checked by task 3.1 before parsers are built:** whether company sites
publish XBRL (expect mostly PDF); whether investor pages list documents in plain HTML;
XBRL tag names for companies and banks; how far back XBRL goes; price file layout.

**What the scraper can and cannot do.** It finds and saves documents. It does not read
figures out of PDFs: table extraction without review is unreliable, and the reader is
phase 4. In phase 3 figures come from XBRL (read by code) or from a sheet the owner
fills in from the PDF, with page numbers.

## Goals
- A list of companies the owner chooses, with industry and listing status
- Balance sheet and profit and loss by company and year, standalone and consolidated
  kept apart, each figure traceable to its document
- A polite scraper that fetches only from sites the owner has approved
- Original and adjusted share prices
- Scores and warning signs calculated by code, shortlists saved as a record
- Stale, held or incomplete data is visible wherever it is used

## Non-goals
- Reading figures from PDFs, any AI call (phase 4)
- Any automated request to NSE or BSE
- Quarterly or trailing-twelve-month figures, cash flow analysis (stored when the
  source has it, used only for one warning)
- Scoring insurers; dividend-adjusted returns; back-testing screens
- Automatic company list, index membership, sector averages, percentile ranks
- A new service, a new module dependency, a headless browser, Docker

## Design

### Shape
```
company site ──> filings: scraper ──> document store (data/filings, by hash)
owner's files ─> filings: inbox   ──┘        │
                                             ├─ XBRL reader ─┐
                              statement sheet (CSV) ─────────┴─> checks ──> accepted | held
owner's files ─> marketdata: prices, corporate actions
research: filings.api + marketdata.api ──> scores (on request) ──> saved shortlist
web: controllers and pages
```

| Module | Adds | Schema |
|---|---|---|
| filings | companies, site register, scraper, documents, statements | `filings` |
| marketdata | share prices, corporate actions | `marketdata` |
| research | scorecards, rules, shortlists | `research` |
| web | endpoints and pages | none |

All dependencies used are already allowed. No new events: scores are computed on
request and nothing needs to react to a new figure. Figures never enter workflow input
or output.

### Company identity
`filings` owns the company. `marketdata` knows only ISINs. An ISIN can change (for
example on a face value change), so a company has a list of ISINs and `research`
passes all of them when asking for prices.

### Site register and scraper
The scraper runs only against a **site entry** the owner has approved:

| Field | Meaning |
|---|---|
| company, `listing_url` | the investor page to read |
| `document_hosts` | other hosts its documents may come from |
| `terms_url`, `terms_read_on`, `terms_note` | what was read, and the clause |
| `verdict` | `ALLOWED`, `UNCLEAR` (terms silent or unreadable), `FORBIDDEN` |
| `risk_accepted_on` | required to fetch when `UNCLEAR` |
| `state` | `ACTIVE`, `BLOCKED`, with the reason |

A request is made only if the verdict is `ALLOWED`, or `UNCLEAR` with the risk
accepted, and the state is `ACTIVE`. `FORBIDDEN` is never fetched. A terms page the
owner could not open counts as unread, not as allowed. Editing `listing_url` or
`document_hosts` clears the verdict.

Rules in one class through which every request passes:

- `GET` over HTTPS only, to the listing host and `document_hosts`; a redirect is
  followed only within them. Loopback, private and link-local addresses are refused.
- **Exchange hosts are refused in code** (`nseindia.com`, `bseindia.com` and their
  subdomains), whatever an entry says.
- **robots.txt** is read for each host at the start of a run and obeyed for our agent
  name and `*`, including `Crawl-delay`. 404 means no rules. Any other failure to read
  it, including 401 and 403, means no fetching.
- It identifies itself honestly: `finance-engine/<version> (automated; personal
  research)`. No browser user agent, forged referer, copied cookie, proxy or CAPTCHA
  handling. No contact details unless the owner sets them.
- One request at a time, at least 10 s apart (or `Crawl-delay`, up to 60 s; a larger
  one stops the run), at most 6 requests a run including robots.txt.
- **Refusal** (401, 403, 429, 503, or a web page where a document was expected) sets
  the entry `BLOCKED` and fails the run. No retry, no other route. Only the owner
  reactivates it.
- Responses are streamed to disk, capped at 80 MB, never held whole in memory.

Workflow `filings.collect-site`, version 1, started by the owner per site, not
scheduled, `aiRepairAllowed` false:

| Step | Does |
|---|---|
| `list` | checks the entry and robots.txt, reads the listing page, extracts links ending `.pdf`, `.xml`, `.xbrl`, `.zip` |
| `download` | fetches links not yet stored, within the request limit; the rest wait for the next run |

The step saves the found links as documents of status `LISTED`; a download sets
`STORED`. Pages that build their links with JavaScript yield nothing; the result says
so, and the owner adds a direct document address or saves the file by hand. HTML is
parsed with jsoup (new dependency); robots.txt rules are a small class of ours.

### Documents
Stored as `data/filings/<sha256>` (ignored by Git, never published). The owner can also
put files into `data/filings/inbox/` and ask for a scan. Table `document(id, company_id,
sha256 null until stored, source (`SITE`, `INBOX`), url null, original_name, kind,
status, published_on null, first_seen_at, stored_at)`. The owner sets `kind` and, when
the source shows it, `published_on`. A changed file is a new document.

### Statements
One **statement** is one company, period end, period length (12 months in phase 3),
basis (`STANDALONE`, `CONSOLIDATED`) and revision.

| Table | Columns |
|---|---|
| `statement` | id, company_id, period_end, months, basis, revision, audited (true, false, unknown), currency, unit_scale (1, 1000, 100000, 10000000 ...), document_id, origin (`XBRL`, `SHEET`), published_on null, recorded_at, status (`ACCEPTED`, `HELD`, `REJECTED`), hold_reasons, decision_note |
| `figure` | statement_id, item, value numeric (as reported), page null, tag null, context null |

- Rows are never updated or overwritten. A different set of values for the same key is
  the next revision. An identical import adds nothing.
- An absent figure has no row. It is **unknown, never zero**. A zero is a row with 0.
- Every figure has a document, plus a page (`SHEET`) or tag and context (`XBRL`).
- **Point in time:** `known_from` is `published_on` when the owner or the source gave
  it, else the date of `recorded_at`. Readers asking "as of" a date see only the latest
  accepted revision with `known_from` on or before it.

Canonical items (money in `currency` at `unit_scale`; per share and percent unscaled):

| Group | Items |
|---|---|
| Profit and loss | `revenue`, `other_income`, `total_expenses`, `finance_costs`, `depreciation`, `exceptional_items`, `profit_before_tax`, `tax`, `other_after_tax`, `profit_after_tax`, `profit_owners`, `eps_basic`, `eps_diluted` |
| Balance sheet | `total_assets`, `equity` (to owners), `minority_interest`, `total_liabilities` (excluding both), `borrowings_long`, `borrowings_short`, `cash` |
| Cash flow (optional) | `operating_cash_flow` |
| Shares | `shares_outstanding` (a count, unscaled), `face_value` |
| Lenders | `advances`, `interest_earned`, `interest_expended`, `gross_npa_percent`, `net_npa_percent`, `capital_adequacy_percent` |

**Checks.** Any failure holds the statement. Tolerance is 2 units of the reported
scale.

- `total_assets = equity + minority_interest + total_liabilities`
- `revenue + other_income - total_expenses + exceptional_items = profit_before_tax`
- `profit_before_tax - tax + other_after_tax = profit_after_tax`
- a required item of the two statements is missing for that industry (the list is part
  of task 3.5); absent `minority_interest`, `exceptional_items` or `other_after_tax`
  counts as zero inside these three sums only
- a money item is more than 50 times, or less than a fiftieth of, the previous accepted
  year's (usually a wrong unit)
- an XBRL file whose company identifier or period disagrees with the request

The owner may accept a held statement with a note, or reject it. Accepted-by-owner
statements stay marked as such.

**Sheet format**, UTF-8 CSV, one figure per line, strict header:
`isin,period_end,basis,audited,unit_scale,item,value,page,document_sha256,published_on`.
A file with any unreadable line is rejected whole. A template is generated per industry.

**XBRL.** JDK StAX with DTDs and external entities disabled. A mapping table (tag to
item, per taxonomy) is a resource file built in task 3.1 from real files. A tag not in
the table is ignored; an ambiguous value (two contexts fit) holds the statement.

### Prices and corporate actions
Prices are imported from files the owner places in `data/prices/inbox/`; nothing is
downloaded. Layout: `isin,trade_date,close,source`; also the exchange bhavcopy layout
if the owner agrees (Open questions, 2), keeping only ISINs of companies on the list.

| Table (`marketdata`) | Columns |
|---|---|
| `price` | isin, trade_date, close numeric, file_sha256, line_number, recorded_at; pk (isin, trade_date) |
| `price_held` | file, line, raw line, reason |
| `corporate_action` | id, isin, ex_date, kind, ratio_from, ratio_to, new_isin null, factor null, source_url, recorded_at, cancelled_at null |

A stored price is never overwritten; a different value is held, as for NAVs.

| Kind | Effect on prices before `ex_date` |
|---|---|
| `SPLIT` (face value f1 to f2) | multiply by f2 / f1 |
| `BONUS` (a new for b held) | multiply by b / (a + b) |
| `RIGHTS`, `MERGER`, `DEMERGER` | multiply by the owner's `factor`; without one, the series **breaks**: nothing before the date is shown as adjusted |
| `DIVIDEND` | recorded, not adjusted (returns are price only and say so) |

Original closes are stored; adjusted ones are calculated on read. A change of more
than 40% between two consecutive stored days with no action recorded marks the company
"possible missing corporate action". Per share figures from before an `ex_date` are
adjusted by the same factor. Symbol changes and delisting are recorded on the company;
delisted companies and their data are never deleted.

### Contracts
```java
// filings.api
public interface Companies {
    List<Company> all();
    Optional<Company> company(UUID id);
}
public record Company(UUID id, String name, Industry industry, ListingStatus status,
        List<String> isins) {}
public enum Industry { GENERAL, BANK, NBFC, INSURER }
public enum ListingStatus { LISTED, SUSPENDED, DELISTED, MERGED }

public interface Financials {
    /** Latest accepted revision of each annual period known on asOf, oldest first. */
    List<Statement> annual(UUID companyId, Basis basis, LocalDate asOf);
    boolean hasHeld(UUID companyId);
}
public record Statement(UUID id, LocalDate periodEnd, Basis basis, int revision,
        Boolean audited, String currency, boolean acceptedByOwner, LocalDate knownFrom,
        Map<Item, BigDecimal> rupees) {}   // money scaled to rupees; absent means unknown

// marketdata.api
public interface SharePrices {
    Optional<Price> latest(List<String> isins, LocalDate asOf);
    PriceSeries series(List<String> isins, LocalDate from, LocalDate to);
    /** Factor for a per share figure dated `from`; empty if the series breaks. */
    Optional<BigDecimal> perShareFactor(List<String> isins, LocalDate from, LocalDate to);
}
```
`Price(date, close)`;
`PriceSeries(points of date, close, adjustedClose; breakDates; suspectDates)`.
Prices are those recorded by the time of the call and dated on or before `asOf`.

The interfaces above are what `research` reads. Changes made by `web` go through
further `api` interfaces, one per table group (`CompanyAdmin`, `SiteRegister`,
`Documents`, `StatementReview`, `PriceAdmin`, `Shortlists`), whose methods are exactly
the requests under "HTTP interface" and whose records carry the columns shown here.

Other `filings` tables:

| Table | Columns | Keys |
|---|---|---|
| `company` | id uuid, name, industry, status, symbol, note | pk id |
| `company_isin` | company_id, isin, from_date null | pk isin |
| `site` | company_id and the register fields above | pk company_id |

### Scoring
Pure code in `research.internal.calc`, `BigDecimal`, `MathContext.DECIMAL128`, rounded
`HALF_UP` to 2 places only for display and storage of results.

A company uses `CONSOLIDATED` if it has ever had an accepted consolidated statement,
else `STANDALONE`, never a mixture. Figures are from the latest annual statement ("Y"),
averages from Y and Y-1, growth from Y and Y-3.

Each metric gives 0 to 100: 0 at or beyond its `zero` value, 100 at or beyond `full`,
linear between. Thresholds and weights are a **scorecard**, a versioned resource file;
a change makes a new version.

| Component (weight) | GENERAL: metric (zero → full) | BANK and NBFC: metric (zero → full) |
|---|---|---|
| Quality (30) | ROE % (8 → 24); ROCE % (10 → 30) | ROA % (0.5 → 2.5); ROE % (8 → 18) |
| Growth (20) | revenue CAGR % (0 → 20); profit CAGR % (0 → 25) | advances CAGR % (0 → 20); profit CAGR % (0 → 25) |
| Risk (25, higher is safer) | debt to equity (2.0 → 0); interest cover (1.5 → 8) | net NPA % (5 → 0); capital adequacy % (11 → 21) |
| Valuation (25) | P/E (40 → 8); P/B (6.0 → 1.2) | P/E (40 → 8); P/B (5 → 1) |

These numbers are starting proposals, not tested rules (Open questions, 4). NBFCs
without a reported NPA or capital ratio get no risk score.

- ROE = `profit_owners` / average `equity`. ROA = `profit_after_tax` / average
  `total_assets`. ROCE = (`profit_before_tax` + `finance_costs`) / average (`equity` +
  `minority_interest` + both borrowings). Debt to equity = both borrowings / `equity`.
  Interest cover = (`profit_before_tax` + `finance_costs`) / `finance_costs`.
- P/E = close / `eps_basic`; P/B = close / (`equity` / `shares_outstanding`), both per
  share values adjusted to the price date.
- CAGR over 3 years = cube root of (Y / Y-3), minus 1.
- A known bad value scores 0, not unknown: loss (P/E), equity of zero or less (ROE,
  P/B, debt to equity). Zero finance costs give interest cover 100.
- Amended 2026-12-24 after code review: an absent `minority_interest` also counts as
  zero in ROCE; standalone ROE uses `profit_after_tax` when `profit_owners` is absent;
  equity (ROE) or capital employed (ROCE) of zero or less in either year scores 0.
  High debt and low interest cover warnings apply to general companies only.
- Unknown: a missing input, a CAGR whose earlier value is zero or less, a price series
  break between the figure and the price.
- A component is the mean of its metrics, and **unknown if any one is unknown**. The
  overall score is the weighted sum and exists only if all four are known.
  **Completeness** = known metrics out of all metrics, shown beside, never mixed in.
- A score is an ordering by these rules, not a probability of profit. The pages say so.

**Stale:** period end more than 18 months before `asOf`, or price more than 10 days
old. **Warnings** (rules over the same data): loss in Y; equity zero or less; debt to
equity above 2; interest cover below 1.5; revenue down against Y-1; positive profit
with negative operating cash flow; net NPA above 3%; held statement waiting; possible
missing corporate action; stale.

**Hand-worked examples** (made-up figures, ₹ crore, the scorecards above).

*General.* Y-3: revenue 1,000, profit 100. Y: revenue 1,331, finance costs 27, profit
before tax 243, profit 172.8, equity 900 (Y-1 828), borrowings 225 (Y-1 207), no
minority interest, 10 crore shares, EPS 17.28. Price ₹345.60.

| Metric | Value | Score |
|---|---|---|
| ROE; ROCE | 172.8/864 = 20%; 270/1,080 = 25% | 75; 75 → Quality **75.00** |
| Revenue; profit CAGR | 10%; 20% | 50; 80 → Growth **65.00** |
| Debt to equity; interest cover | 0.25; 10 | 87.5; 100 → Risk **93.75** |
| P/E; P/B | 20; 3.84 | 62.5; 45 → Valuation **53.75** |

Overall 22.5 + 13 + 23.4375 + 13.4375 = **72.38**.

*Bank.* Profit 172.8 (Y-3 100), average assets 11,520, average equity 1,152, advances
1,331 (Y-3 1,000), net NPA 1%, capital adequacy 16%, P/E 20, P/B 2. Quality 60
(50, 70), Growth 65 (50, 80), Risk 65 (80, 50), Valuation 68.75 (62.5, 75). Overall
**64.44**.

### Shortlists
A **rule set** is the owner's filters: industries, minimum component scores, excluded
warnings, excluded stale data. Screening applies it to every listed company as of a
date and returns three lists: passed (ordered by overall score, then name), failed with
the rule that failed, and **not judged** (a needed value unknown, or an insurer).

Each entry shows why it is listed (metrics and values) and what could go wrong
(warnings), both from code. **Saving** stores a snapshot that never changes: date,
rules, scorecard version, and per company the statement IDs, price, metrics, scores and
warnings. This is the record to judge later.

Tables in `research`: `rule_set(id, name, body, created_at)`,
`shortlist(id, name, as_of, scorecard_version, rules, created_at)`,
`shortlist_entry(shortlist_id, company_id, company_name, outcome, rank, detail)`.

### HTTP interface
Additions to version 1. Login always; CSRF on changes. Decimals are strings. Lists take
`limit`. Errors are problem details: 400 invalid, 404 unknown, 409 not allowed.

| Request (under `/api/v1`) | Result |
|---|---|
| `GET`, `POST /companies`; `PUT /companies/{id}` | companies, ISINs, status |
| `GET`, `PUT /companies/{id}/site` | site entry, verdict, risk acceptance, reactivation |
| `POST /companies/{id}/site/collect` | 202 `{"runId"}`; 409 if the entry does not permit fetching |
| `GET /companies/{id}/documents`; `PUT /documents/{id}` | documents; kind, publication date, direct address |
| `GET /documents/{id}/content` | the file, as an attachment |
| `POST /filings/inbox-scan`, `POST /filings/sheets-import` | counts and per file reasons |
| `POST /documents/{id}/read-xbrl` | statements created |
| `GET /companies/{id}/statements`; `GET /statements/held`; `POST /statements/{id}/accept`, `/reject` | figures with source; decisions |
| `POST /prices/import`; `GET /companies/{id}/prices?from=&to=` | counts; original and adjusted |
| `GET`, `POST /companies/{id}/actions`; `POST /actions/{id}/cancel` | corporate actions |
| `GET /companies/{id}/score?asOf=` | components, metrics, warnings, staleness |
| `GET`, `POST /research/rule-sets`; `POST /research/screen` | rules; screen result, not stored |
| `GET`, `POST /research/shortlists`; `GET /research/shortlists/{id}` | saved snapshots |

Imports run within the request: files are small and every import is repeatable.

### Settings
Validated; a bad value stops startup. `finance.filings`: `scrape-enabled` (false),
`request-gap` (10s, not under 5s off this computer), `max-requests-per-run` (6),
`max-bytes`, `user-agent-contact` (empty), `data-dir`. `finance.marketdata.price`:
`inbox-dir`, `jump-percent` (40). `finance.research`: `stale-months` (18),
`stale-price-days` (10).

### Pages
**Companies** (list, add, site approval), **Company** (statements with sources, revenue,
profit, debt and price graphs, score, warnings, data age), **Review** (held statements)
and **Shortlist** (rules, result, save, saved list). Layout is added to
`docs/site-design.md` and approved by the owner before the page tasks.

## Alternatives
- **Exchange XBRL downloaded automatically:** structured and complete, but NSE appears
  to forbid it.
- **A paid data API (EODHD, about US$60 a month):** broad history with clear storage
  terms, but no link to filing or page. A later fallback, marked as vendor data.
- **Kaggle set as a first load:** quick, but licence, origin and dates are unknown, so
  it breaks the source and point in time rules.
- **Hand files only, no scraper:** least risk and work to build. The owner asked for a
  scraper, and it shares the document store with the hand route.
- **A headless browser:** reads JavaScript pages, but costs memory and invites bot
  check trouble.
- **PDF table extraction in code:** no AI, but errors are hard to detect. Phase 4.
- **Percentile ranks within an industry:** no thresholds to choose, but meaningless
  with a few companies and every score moves when one is added.
- **One overall score despite gaps:** more names ranked, some of them wrongly.

## Trade-offs
- Loading figures is manual work until the phase 4 reader; 50 companies over four
  years is roughly 4,000 figures if typed.
- Each new site needs its terms read by a person, and some will allow nothing.
- A missing metric removes a company from the ranking.
- Annual figures only, so scores can lag by a year.
- `known_from` without a publication date is the day of loading, so history loaded now
  cannot be used for earlier dates.

## Failure modes

| Failure | Result |
|---|---|
| Site refuses, challenges or changes its terms | entry `BLOCKED` or verdict cleared; hand route still works |
| Listing page changed or script-built | no links found, shown to the owner |
| Killed during download | step runs again; files are named by hash |
| Wrong unit, typo, broken XBRL | held or file rejected; accepted data unchanged |
| Restated figures | new revision; saved shortlists unchanged |
| Missed corporate action | jump warning on the company |
| Old or missing figures or price | marked stale or unknown, and so is the result |
| Disk full | download or import fails; retry |

## Security
- Documents, pages and file names are untrusted data, never instructions: size limits,
  safe XML parsing, no archive extraction beyond one level with size and count limits,
  stored names are hashes, served as attachments with `nosniff`.
- The scraper's address rules stop it reaching this computer or the local network. No
  request takes a file path.
- No personal or portfolio data in any outgoing request. Watchlist and rules stay
  local.
- Downloaded documents and real extracted figures are never committed; fixtures are
  made up.

## Testing
No test contacts a real site. A local server covers robots rules, redirects, each
refusal status, size and spacing. Sheet and XBRL readers use made-up files. Each check,
revision and as-of rule has a test; adjustments cover split, bonus, both, and a break.
The two examples above are tests, with each edge rule. A saved shortlist is shown
unchanged after a restatement. ArchUnit and the schema scan already cover the modules.

## Rollout
Migrations only add; numbers are the next free one in each module when the task is
done. One database task at a time (`mvn verify`). Paths are as in `docs/plan.md`; a
main path includes its test path. Every Java or SQL task ends with `mvn verify` passing
and output shown. `pom.xml`, `application.yml`, `marketdata` migrations and `web-ui/`
are shared with other phases and have one owner at a time.

| Task | Depends | Review | Owns | Acceptance criteria |
|---|---|---|---|---|
| 3.1 Source check (no code) | approval | owner | `docs/research/stock-source-check.md`, `src/test/resources/filings/**` | for 3 companies and 1 bank: terms read and clause quoted, robots.txt, formats, whether links are in plain HTML; XBRL tags and price layout recorded from hand-saved files; made-up fixtures; what could not be read is said |
| 3.2 Companies | 3.1 | full (migration) | `filings/api`, `filings/internal/company`, filings migration | tables and `Companies`; ISIN unique across companies; delete impossible |
| 3.3 Fetcher and robots | 3.1 | full (security) | `filings/internal/fetch`, `pom.xml`, `application.yml` | every scraper rule above has a test against a local server; exchange and private addresses refused; a 30 MB body streams to disk |
| 3.4 Sites, documents, collect workflow | 3.2, 3.3 | full | `filings/internal/site`, `.../document` | no request without a permitted verdict; refusal blocks; a repeat or a kill adds no duplicate; inbox scan |
| 3.5 Statements, sheet import, review | 3.4 | full (money) | `filings/internal/statement` | required item lists; each check holds; revisions, as-of, unknown not zero; bad file rejected whole; accept and reject |
| 3.6 XBRL reader | 3.5 | full (money) | `filings/internal/xbrl` | fixtures give the expected figures, units and contexts; external entities refused; ambiguity holds |
| 3.7 Prices and actions | 3.1 | full (money) | `marketdata/api`, `marketdata/internal/price`, marketdata migration | import repeatable, differences held, adjustments and breaks match worked values, jump flag |
| 3.8 Scoring | 3.2 | full (money) | `research/internal/calc`, scorecard resources | pure code; both examples give 72.38 and 64.44; every edge and unknown rule tested |
| 3.9 Screen and shortlists | 3.5, 3.7, 3.8 | full (migration) | `research/api`, `research/internal/**` except `calc` | three outcome lists; as-of excludes later facts; snapshot unchanged after new data |
| 3.10 API | 3.4 to 3.9 | full (security) | `web/internal/{companies,filings,prices,research}` | requests above with 401, 403, 404, 409 and validation; DTOs only |
| 3.11 Page design with owner | 3.1 | owner | `docs/site-design.md` | the four pages approved |
| 3.12 Pages | 3.10, 3.11 | light | `web-ui/**` for these pages | `npm run build` passes; the site calculates nothing; stale, unknown and held are visible; browser check by the owner |
| 3.13 Load and accept (owner) | 3.12 | owner | none | sites approved one by one; agreed number of companies loaded; 3 companies spot-checked against their reports; one bank; one shortlist saved; backup taken |

May run together when file owners differ: 3.2 with 3.3; 3.7 and 3.8 beside 3.4 to 3.6
(one `mvn verify` at a time).

Decisions to record as ADRs on approval: scraper only for approved sites with exchange
hosts refused; statements as immutable revisions with `known_from`; prices imported by
hand and adjusted on read; absolute-threshold scorecards with unknown components;
shortlists as snapshots.

## Open questions
For the owner:

1. **NSE and BSE.** Automate them? *Recommendation: no.* NSE's terms appear to forbid
   it outright, and accepting a risk is not permission. Read both terms pages in a
   browser; any change needs this RFC amended first. Saving XBRL files by hand for your
   own use is the smaller risk, though NSE's storage clause still applies.
2. **Share prices.** *Recommendation: save exchange bhavcopy files by hand* (latest
   week and past year ends) and import them, accepting the storage clause risk. The
   alternative is typing closing prices into the simple layout.
3. **How many companies?** *Recommendation: accept the phase with 15, including 3
   banks or lenders*, then grow towards 50 as XBRL or the phase 4 reader reduces typing.
   This changes the plan's criterion.
4. **Scorecard numbers and weights.** *Recommendation: start with the table above,*
   and revise as a new version after seeing real results.
5. **Sites with silent or unreadable terms.** *Recommendation: fetch only where you
   have opened and read the terms and they do not forbid it, accepting each site by
   name.* Unreadable terms: save by hand.
6. **XBRL source rule.** *Recommendation: file, tag and context are enough* in place
   of a page number.
7. **Paid data or the Kaggle set.** *Recommendation: neither for now.*
8. **Contact address in the scraper's name.** *Recommendation: none,* unless a site's
   terms ask for one.

Amendment 2026-12-24 (earnings per share and splits): a published report already restates
EPS for a split or bonus made before its publication. The EPS adjustment therefore starts at
the publication date; the share count still starts at the period end. Without a publication
date, if an action falls in the six months after the period end, P/E is unknown.

Amendment 2026-12-24 (held prices): the owner can list held prices and accept or reject
each (`PriceReview`). Accepting replaces the stored price and keeps the old one in
`price_change`. Task 3.10 exposes these requests.

Amendment 2026-12-24 (NSE): ADR 0023 lifts the refusal of NSE for result files only, with
its limits. BSE stays refused.

Amendment 2026-12-24 (share count): result files do not state the number of shares, so
`shares_outstanding` is paid-up equity capital divided by face value, both from the same
file and context. Accepted only if it is a positive whole number; otherwise unknown.

Amendment 2026-12-24 (bank safety): result files do not give a bank's total capital
adequacy. When it is unknown, a lender's Safety score is worked out from the bad-loan
ratios alone, and the site says that capital strength is not included. If no bad-loan
ratio is known either, Safety stays unknown.

Amendment 2026-12-24 (lender warning): "profit without cash" applies to general companies only.

Amendment 2026-12-24 (bank bad loans): when a bank's consolidated statement has no net
bad-loan ratio, the ratio of the standalone statement for the same period end is used, if
accepted and known on the date. The score says the ratio is for the company alone. Other
figures stay consolidated.
