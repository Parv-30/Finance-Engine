# 0004: Fund history and top funds

Status: approved by the owner, 2026-12-24

## Context
The owner holds no SIP yet and wants to compare funds before investing. The request:
download the prices of the good funds and show the top 20 in each main group
(Indian market).

Nothing can be ranked before its history is stored. Today the database has NAVs only
from the start of daily collection, and a backfill (RFC 0003) needs a SIP and stores
followed funds only. One history request returns every fund, so storing more funds
needs no more requests than a backfill of the same years.

This pulls part of the shortlist work planned for phase 3 forward, for funds only. It
does not change phase 2 or its acceptance.

**Publisher terms.** The terms forbid storing "any significant portion" of the site
and no permission has been obtained. ADR 0021 accepted that risk for **held funds
only**. This RFC goes beyond it: five years of prices for every Direct Growth fund is
**closer to what the terms prohibit**. The owner is asking for it, and it is built
only if the owner approves ADR 0022. It is an accepted risk, not a permission.

## Goals
- Five years of NAVs for all Direct Growth schemes, with no SIP needed
- The top 20 funds in each of four groups: equity, hybrid, debt, index and other
- Ranking calculated by code, with every input shown beside the result

## Non-goals
- A forecast, a recommendation or buying anything
- Expense ratio, holdings, fund size, manager, benchmark, exit load, tax, risk rating
  (each needs a new source)
- Regular plans, IDCW options, closed-ended and interval funds, ETFs
- One list across groups; saved shortlists (phase 3); a new service

## Design

### Which funds
A fund is **Direct Growth** when all of these hold, ignoring case:
- its heading starts `Open Ended Schemes` and is not an ETF heading
- the plan and the option are both filled in
- the plan contains "direct"
- the option contains "growth" or "cumulative" (the same option under another name) and
  none of "IDCW", "dividend" or "unclaimed"

Open-ended funds left out are **counted by reason**, in this order, each once:

| Reason | Which |
|---|---|
| ETF | the heading type is `Exchange Traded Funds (ETFs)`, or the heading is `Other Scheme - Gold ETF` or `Other Scheme - Other ETFs`. The name is never used |
| No plan or option | either is blank |
| Unclaimed | the option contains "unclaimed" |

The **category** comes from the heading lines of the files, such as
`Open Ended Schemes(Equity Scheme - Large Cap Fund)`, which the parser now skips. A data
row takes the last such heading above it. Fund-house lines are not headings. Spaces
inside the brackets and repeated spaces are ignored (the two file layouts differ).

The publisher uses old and new headings side by side, so a category is a **list of equal
headings**, matched exactly. `research` holds the list. Below, "A / B - x" means both `A -
x` and `B - x`.

**Equity** (`Equity Scheme / Equity Schemes`):

| Category | Headings |
|---|---|
| Large Cap, Large & Mid Cap, Mid Cap, Small Cap, Multi Cap, Flexi Cap, Focused, Value, Contra, Dividend Yield | both types - `<category> Fund` |
| ELSS | `Equity Scheme - ELSS`, `Equity Schemes - ELSS- Tax Saver Fund` |
| Sectoral and Thematic | `Equity Scheme - Sectoral/ Thematic`, `Equity Schemes - Sectoral Fund`, `Equity Schemes - Thematic Fund` |

**Hybrid** (`Hybrid Scheme / Hybrid Schemes`):

| Category | Headings |
|---|---|
| Aggressive Hybrid, Conservative Hybrid, Balanced Hybrid, Arbitrage | both types - `<category> Fund` |
| Balanced Advantage | `Hybrid Scheme - Dynamic Asset Allocation or Balanced Advantage`, `Hybrid Schemes - Balanced Advantage Fund/ Dynamic Asset Allocation` |
| Multi Asset Allocation | `Hybrid Scheme - Multi Asset Allocation`, `Hybrid Schemes - Multi Asset Allocation Fund` |
| Equity Savings | `Hybrid Scheme - Equity Savings`, `Hybrid Schemes - Equity Savings Fund` |

**Debt** (old `Debt Scheme - x`, new `Income/Debt Oriented Schemes - y`):

| Category | Old x | New y |
|---|---|---|
| Overnight | Overnight Fund | Overnight Fund |
| Liquid | Liquid Fund | Liquid Fund |
| Ultra Short | Ultra Short Duration Fund | Ultra Short Term Fund |
| Low Duration | Low Duration Fund | Ultra Short to Short Term Fund |
| Money Market | Money Market Fund | Money Market Fund |
| Short Term | Short Duration Fund | Short Term Fund |
| Medium Term | Medium Duration Fund | Medium Term Fund |
| Medium to Long Term | Medium to Long Duration Fund | Medium to Long Term Fund |
| Long Term | Long Duration Fund | Long Term Fund |
| Dynamic | Dynamic Bond | Dynamic Term Fund |
| Corporate Bond | Corporate Bond Fund | Corporate Bond Fund |
| Credit Risk | Credit Risk Fund | Credit Risk Fund |
| Banking and PSU | Banking and PSU Fund | Banking and PSU Debt Fund |
| Gilt | Gilt Fund | Gilt Fund |
| 10-year Gilt | | 10-year Constant Maturity Gilt Fund |
| Floating Rate | | Floating Interest Rates Fund |
| Sectoral Debt | | Sectoral Fund |

**Index and other:**

| Category | Headings |
|---|---|
| Index Funds | `Other Scheme - Index Funds`; `Index Funds - Equity Funds`, `- Debt Funds`, `- Hybrid Fund` |
| Fund of Funds (Domestic) | `Other Scheme - FoF Domestic`, `Fund of Funds Scheme (Domestic) - Fund of Funds Scheme (Domestic)` |
| Fund of Funds (Overseas) | `Other Scheme - FoF Overseas`, `Overseas Fund of Funds - Fund of Funds investing overseas` |
| Retirement | `Solution Oriented Scheme - Retirement Fund`, `Solution Oriented Schemes ** - Retirement Fund` |
| Children's | `Solution Oriented Scheme - Children’s Fund`, `Children’s Fund - Childrens' Fund` |
| Life Cycle 5, 10, 15, 30 Years (four) | `Life Cycle Funds - Life Cycle Fund with Maturity of N Years` |

Three merges are judgements: the old `Sectoral/ Thematic` and `Index Funds` headings
cannot be split, so their newer, finer headings join them (debt and equity index funds
are therefore compared together); `Ultra Short to Short Term` is taken to be the new name
of `Low Duration`.

A Direct Growth fund whose heading is in no list is counted as "unclassified" and not
ranked. It is never guessed into a group.

### Download
`POST /api/v1/marketdata/nav-jobs` `{"kind":"BACKFILL","scope":"DIRECT_GROWTH"}`.
`scope` is `HELD` (default, unchanged) or `DIRECT_GROWTH`.

- Target: today minus 5 years and 14 days. No SIP and no portfolio call
- Ranges, order, one request every 2 minutes, no redirects, cancel on refusal,
  `backfill-enabled` and the closing reload are as in RFC 0003
- Stored from each file: followed funds **and** Direct Growth rows (the whole rule
  above, heading included). When the job
  starts, files already marked followed-only are marked for Direct Growth too, so
  the closing reload fills them without another request
- 409 if backfill is off, a job is running or there is no history yet
- About 60 requests, so about 2 hours of waiting plus loading and the reload. The
  laptop must stay awake; a failed run is retried as before

Migration `marketdata/V6`, additions only:

| Table | Column |
|---|---|
| `nav_scheme` | `category text null` (the heading text; set from latest files, never replaced by null) |
| `nav_file` | `direct_growth_too boolean not null default false` |
| `nav_job` | `scope text not null default 'HELD'`, checked `HELD` or `DIRECT_GROWTH` |

Daily collection fills `category`; a reload of stored latest files also does.

### What "top" means
Code in the `research` module, `BigDecimal` only. **As of** = the date history is
loaded through. A fund is compared only with its own category.

| Measure | Definition |
|---|---|
| 5-year return | yearly rate, `(end / start)^(1/5) - 1` |
| 3-year return | the same over 3 years |
| Worst fall | largest drop from an earlier high to a later low within the 5 years, as a percentage |
| Completeness | share of expected price dates that the fund has. Expected dates are those on which at least half of the category's funds that existed 5 years ago have a price |

`end` is the last price on or before the as-of date, `start` the last on or before the
date 5 (or 3) years earlier; each at most 7 days before its date. The root is found
with `BigDecimal` arithmetic only.

**Excluded**, and counted by reason on the page:
- ETF, no plan or option, unclaimed (see "Which funds"; counted among funds priced in
  the 7 days up to the as-of date)
- less than 5 years of history
- no price in the 7 days up to the as-of date (closed or merged)
- completeness under 95%
- fewer than 220 prices in any of the five years, or a break of more than 14 days
  between two prices (counted as `INCOMPLETE`; dates that most peers also miss are
  not expected dates, so completeness alone cannot see them)
- a change of more than 25% between two consecutive prices (a unit split or a data
  fault is likelier than a market move; there is no other check for it)
- a category with fewer than 5 funds left
- unclassified

**Score**, 0 to 100, from the fund's standing within its category:

`score = 0.4 x P(5-year return) + 0.3 x P(3-year return) + 0.3 x P(smallness of worst fall)`

`P` is a percentile: `100 x (peers worse + half the peers equal) / (peers - 1)`.

**The list.** Each group shows the 20 highest scores, with ties broken by 5-year
return, then scheme code. Each row shows group position, name, category, rank and
size in its category, score, both returns, worst fall and completeness. The list can
be narrowed to one category. Because the score is relative to the category, a
position says "strong among its own kind", not "higher return than the row below".

**What it cannot tell**, shown on the page:
- Past returns do not predict future returns
- Merged and closed funds drop out, so the survivors look better than the field did
- A window starting in late 2021 does not include the 2020 crash
- Categories carry very different risk; a high score in a small-cap or sector
  category is not safety. "Index and other" mixes unlike things (broad index, sector
  index, gold, overseas)
- Costs beyond those already in the NAV, tax, exit load and fit with the owner's goals
  are not considered. Categories are today's, not those of five years ago
- This is not investment advice

### Contracts
`marketdata.api`:

```java
public interface FundCatalogue {
    List<ListedFund> directGrowthFunds();
    List<LeftOut> leftOut(LocalDate pricedSince);   // open-ended funds left out of the above
    Optional<LoadedRange> loadedRange();   // empty until history exists
    long priceRevision();   // moves when a stored price or fund detail changes
    Map<Integer, List<NavPoint>> series(List<Integer> schemeCodes, LocalDate from, LocalDate to);
}
public record ListedFund(int schemeCode, String name, String category) {}  // category may be null
public record LeftOut(String category, LeftOutReason reason, int count) {}  // category: heading
public enum LeftOutReason { ETF, NO_PLAN_OR_OPTION, UNCLAIMED }
public record LoadedRange(LocalDate from, LocalDate through) {}
```

`research.api`:

```java
public interface FundRankings {
    Ranking top(FundGroup group, Optional<String> category, int limit);     // limit 1..100
}
public enum FundGroup { EQUITY, HYBRID, DEBT, INDEX_AND_OTHER }
public enum RankingState { READY, HISTORY_NOT_LOADED }
public enum Exclusion { ETF, NO_PLAN_OR_OPTION, UNCLAIMED,
        SHORT_HISTORY, NOT_CURRENT, INCOMPLETE, PRICE_JUMP, SMALL_CATEGORY }
public record Ranking(RankingState state, LocalDate asOf, List<String> categories,
        Map<Exclusion, Integer> excluded, int unclassified, List<RankedFund> funds) {}
public record RankedFund(int position, int schemeCode, String name, String category,
        int categoryRank, int categorySize, BigDecimal score, BigDecimal return5y,
        BigDecimal return3y, BigDecimal worstFall, BigDecimal completeness) {}
```

`GET /api/v1/research/fund-rankings?group=EQUITY&category=&limit=20` returns the same
shape, decimals as JSON strings; needs the login; 400 for bad input. Categories are the
names in "Which funds". A left-out fund counts in the group of its heading (ETFs under
index and other). The state is `HISTORY_NOT_LOADED`, with no funds, until the loaded
range starts early enough for a 5-year start price: a partial download never gives a
ranking.

No ranking tables. The result is calculated on request, category by category, and one
result per group is kept in memory for the same loaded range and price revision, so a
corrected price shows on the next request. The revision is one row in
`marketdata.price_revision`, moved by triggers on `nav` and `nav_scheme` (migration
`V10`), and read before the prices. No events.

A new page, **Top funds**, with one tab per group. Its look is agreed with the owner
first, as `docs/site-design.md` requires.

### Size on this laptop
Redone in R1 from the stored history file of 16 to 23 December 2026 (4.8 MB, 45,810
rows, about 106 bytes a row): some 8,880 rows per business day, 600 to 700 per weekend
day, and about 1,830 Direct Growth rows per business day.

| What | Estimate |
|---|---|
| One 31-day file | about 200,000 rows, 21 MB (cap 60 MB) |
| 60 files downloaded | about 1.2 GB of traffic if not compressed in transfer |
| Raw files kept, gzip about 11:1 | about 110 MB |
| NAV rows added | at most about 2.3 million (funds younger than 5 years have fewer; closed funds add some) |
| Database growth, about 160 bytes a row with its index (assumed, not measured) | about 0.4 GB; 0.5 GB if funds with a blank plan were stored too |

Both thresholds are met (growth under 1 GB; free disk 144 GB on `D:`, 66 GB on `C:`),
so **storing fewer is not needed**. It is disk, not RAM, that grows. Daily collection of
every fund already adds about as many rows each year. Memory peaks while one file is
parsed, as in any backfill; R3 measures it. Backups grow by the same data.

### R1 findings
From the two stored files, read on 2026-12-24 with no new download. The latest file has
14,546 schemes, one row each. The findings led to the rule and lists in "Which funds".

**Headings.** 104 distinct lines, 98 of them open ended. The form is
`Open Ended Schemes(<type> - <category>)`; the history file has spaces inside the
brackets (`Schemes ( X )`), and both use a curly apostrophe in "Children's". Old and new
names exist side by side.

Heading types in use: `Equity Scheme(s)`, `Hybrid Scheme(s)`, `Debt Scheme`,
`Income/Debt Oriented Schemes`, `Other Scheme`, `Index Funds`, `Exchange Traded Funds
(ETFs)`, `Fund of Funds Scheme (Domestic)`, `Overseas Fund of Funds`, `Solution Oriented
Scheme(s)`, `Children's Fund`, `Life Cycle Funds`, and the old `Growth`, `Income` and
`Gilt` with no category (unclassified).

Closed and interval headings start `Close Ended Schemes` or `Interval Fund Schemes`.
Fund-house lines (56) have no brackets except `IL&FS Mutual Fund (IDF)`.

**Plan values:** `Direct Plan` (4,412), `Regular Plan` (4,426), blank (5,708, mostly
closed-ended). The history file gives the same plan and option for every shared scheme.

**Option values:** 355 spellings, or blank. Most common: `Growth`, `IDCW`,
`Growth Option`, `IDCW Option`, `GROWTH`, then IDCW frequencies. Growth also appears as
`Direct Growth`, `GROWTH OPTION`, `(Growth)`, `Growth Option Option` and `Cumulative`.
The IDCW side includes misspellings (`IDWC`, `DCW`) and "Income Distribution cum capital
withdrawal"; none of these contains "growth".

**Direct Growth count** under the final rule, current open-ended funds (priced from 15
December 2026, of 8,726):

| Group | Direct Growth |
|---|---|
| Equity | 580 |
| Hybrid | 197 |
| Debt | 352 |
| Index and other | 641 |
| Unclassified | 0 |
| Total | 1,770 |

| Left out | Equity | Hybrid | Debt | Index and other | Total |
|---|---|---|---|---|---|
| ETF | 0 | 0 | 0 | 377 | 377 |
| No plan or option (not ETF) | 40 | 17 | 133 | 46 | 236 |
| Unclaimed | 0 | 0 | 31 | 0 | 31 |

Categories with fewer than 5 such funds, so not ranked: the four Life Cycle ones and
Sectoral Debt (4). Some counted funds are younger than 5 years and will be excluded too.

**What is left unknown.** Nothing in either file says which of the rows with no plan or
option is Direct Growth (for example `Motilal Oswal Large Cap Fund` has 4 rows), so some
good funds are absent. The page shows the count.

The size estimate above was made before ETFs and unclaimed options were dropped (about
1,830 rows a day against about 1,770 funds), so it is slightly high.

### Amendment: measures shown beside the score
Recorded 2026-12-31 (financial correctness backlog, C7). `RankedFund` also carries
four values that are **not part of the score**, worked out on prices a month apart over
the five years:

| Value | Definition | Null when |
|---|---|---|
| `volatility` | sample standard deviation of monthly returns, times the square root of 12, in percent | fewer than 54 monthly returns |
| `lowestYearReturn` | the lowest one-year return ending in each month, in percent | fewer than 44 one-year returns |
| `middleYearReturn` | the middle (median) one of them | with the lowest |
| `recoveryDays` | days from the low of the worst fall back to the earlier high; zero if there was no fall | not yet recovered |

## Tasks
Test and report rules as in `docs/plan.md`. All come after 2.15. R2, R3 and R5 own
`marketdata` contracts or migrations and never run beside each other or another
`marketdata` task.

| Task | Depends | Review | Owned files |
|---|---|---|---|
| R1 Check the real files | approval | light | this RFC |
| R2 Category | R1 | full | `marketdata/internal/nav/parse`, `.../store`, `db/migration/marketdata/V6__*.sql` |
| R3 Direct Growth backfill | R2 | full | `marketdata/api`, `marketdata/internal/nav/job`, `.../store`, `web/internal/marketdata` |
| R4 Ranking calculations | approval | full | `research/internal/calc` |
| R5 Ranking service and API | R3, R4 | light | `marketdata/api`, `marketdata/internal/nav/query`, `research/api`, `research/internal`, `web/internal/research` |
| R6 Top funds page | R5, design agreed | light | `web-ui` |
| R7 First real run (owner) | R3 | none | none |

- **R1:** from the stored latest file, without a new download: the distinct category
  headings, plan and option values, the Direct Growth count per group, and the size
  estimate redone. Stop if headings do not give the four groups or the rule misses
  funds
- **R2:** headings are attached to rows from fixtures with fund-house lines, several
  headings, both bracket spacings and none; `V6` keeps existing rows; a history load or
  a null never removes a category
- **R3:** against a local server only: target date, no SIP needed, only followed and
  Direct Growth rows stored (IDCW and Regular rows not), earlier followed-only files
  filled by the reload, `HELD` behaviour unchanged, a kill loses and duplicates
  nothing; one 31-day made-up range with 3,000 Direct Growth funds loads within the
  step timeout, memory and time reported
- **R4:** a hand-worked category of 5 funds gives the stated returns, fall,
  completeness, percentiles and order; each exclusion, ties and the 7-day edges are
  tested; no `double`
- **R5:** `research` reads only through `marketdata.api`; state, limit, category,
  401 and 400 tests; a group of 800 made-up funds with 5 years answers in under 15 s
- **R6:** four tabs, category filter, excluded counts, as-of date and the "cannot
  tell" text are visible; the site calculates no figure
- **R7 note:** publisher terms read on 2026-12-24, unchanged from RFC 0002.
- **R7:** terms read again and recorded here (a change is told to the owner first);
  backup and free disk checked; one job run; a few NAVs and one fund's returns checked
  against the publisher's site

## Alternatives
- **Followed funds only, owner picks candidates first:** stays within ADR 0021, but
  the owner does not yet know which funds to pick.
- **Every fund:** about 11 million rows for plans the ranking ignores.
- **Publisher's or a third party's published rankings:** other terms to check, and
  the calculation would not be ours.
- **Rank by return only:** simpler, but rewards the riskiest funds.
- **Rank raw figures across a whole group:** mixes large-cap with small-cap; the
  highest-risk category would fill the list.
- **Store ranking results:** needed for saved shortlists later, not for a view.

## Trade-offs
- More of the publisher's data is stored, without permission.
- Funds younger than 5 years are invisible, even good ones.
- The weights 40/30/30 and the thresholds are a judgement, not a proven method.

## Failure modes

| Failure | Result |
|---|---|
| Publisher refuses a request | job cancelled; stored data kept; ranking stays "not loaded" if short |
| Laptop sleeps or a run fails | chain waits or stops; retry resumes |
| Heading wording changes | funds become unclassified and are counted, not misplaced |
| Partial download | no ranking shown |

## Security
Public data only. Rankings hold no portfolio data; the followed-fund list is not
exposed by the new interface. Heading text is untrusted: length-limited, bound as a
SQL parameter and shown as text. Same login rules.

## Testing
No test uses a real site; fixtures are made up. See the task criteria.

## Rollout
R1 to R7. The migration only adds columns. The off switch is `backfill-enabled=false`.

## Open questions
Decided by the owner: the top 20 in each group; Indian market.

For the owner to approve:
1. Store five years of every Direct Growth fund, beyond ADR 0021 and closer to the
   publisher's prohibition, without permission (ADR 0022)
2. The four groups, with solution-oriented, children's and life cycle funds under "index
   and other"
3. The score (40% 5-year, 30% 3-year, 30% worst fall) and leaving out funds younger
   than 5 years
