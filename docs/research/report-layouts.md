# Report layouts (task 4.1)

Checked 2026-12-24. The Reliance and results filing sections below were written with the reader
at version `2-3acfd73ccf08`; the ICICI Bank annual report and the Reliance re-check used
`5-ed355483222e`.

## What was looked at first
Reliance Industries, annual report 2025-26, two files saved by the owner:

| File | Pages | Balance sheet | Profit and loss |
|---|---|---|---|
| Standalone | 84 | 13, 14 | 15, 16 |
| Consolidated | 105 | 13, 14 | 15, 16 |

The task asks for three reports. **Only this one could be compared**; a bank and a second
company were tried later (below), and there is no NBFC. The results here say how the reader
does on this layout, not how accurate it is.

## Layout seen
- **Text:** every page has text; no page of either file needs OCR.
- **Pages:** each statement takes two printed pages. The second has no title and opens on
  the column headings. Auditor and signature lines follow the figures on the same page.
- **Titles:** running head "Standalone Financial Statements" or "Consolidated Financial
  Statements". The standalone statement headings do not say "Standalone"; the basis comes
  from the running head. One page footer names the company ("112 Reliance Industries
  Limited"), the facing one does not ("Integrated Annual Report 2025-26 113").
- **Columns:** a "Notes" column, then current year and previous year. Balance sheet
  headings are "As at 31st March, 2026"; profit and loss headings are "2025-26 2024-25".
  Note numbers can have a decimal ("27.1").
- **Units:** "in crore". The rupee sign extracts as a letter, `H` in the standalone file
  and `I` in the consolidated one (also `J`, `K` in places).
- **Text order:** the file draws the title after the figures on some pages. Both readings
  still worked.
- **Labels:** every required item uses wording already in the label list. Consolidated
  profit is shown as "Profit Before Share of Profit / (Loss) of Associates / Joint
  Ventures and Tax", then "Profit After Tax", the share of associates, and "Profit for
  the year". Tax is printed only as current and deferred lines.

## Pages found
All four statements were found without the owner giving pages, including the untitled
second pages. Asking a file for the other basis found nothing, which is right.

## Figures against XBRL
Answer key: the app's XBRL reader on the company's March results filings, for 2025-26
(current year column) and for 2024-25 (previous year column).

| Statement | Basis | Items read | Right, both years | Wrong | In XBRL, not read |
|---|---|---|---|---|---|
| Profit and loss | Standalone | 10 | 10 | 0 | exceptional items, other after tax, shares outstanding, face value |
| Balance sheet | Standalone | 6 | 6 | 0 | none |
| Profit and loss | Consolidated | 12 | 12 | 0 | exceptional items, shares outstanding, face value |
| Balance sheet | Consolidated | 7 | 7 | 0 | none |
| Cash flow | Both | 0 | 0 | 0 | operating cash flow |

In all, 35 items and 70 figures (two years) match; none differs. No item was read that the
XBRL reader lacks. The two readings agreed on all 35, every required item of a general
company was read, the statement checks passed and the reader reported no problem.

## Why items are missing
| Item | Reason |
|---|---|
| Exceptional items; standalone other after tax | No such line in the report. XBRL files a zero |
| Operating cash flow | The reader looks only for the balance sheet and profit and loss (RFC 0006 leaves cash flow analysis out) |
| Shares outstanding | Not printed as a count on the statement pages. So the check of earnings per share against profit did not run |
| Face value | Printed only inside the earnings per share heading ("face value of ... 10 each"), and no label reads it |

XBRL gives shares outstanding only as capital divided by face value. It is not a printed
figure either.

## What the reader cannot do, or may not
1. **A statement that starts on the unnamed side of a spread** was refused at version 2. It is
   now accepted when the facing page's footer names the company with the next page number.
   Re-checked at version 5: both Reliance files give the same 16 (standalone) and 19
   (consolidated) items with no problem, and all 70 figures still equal XBRL. With the two
   footers of each spread swapped in memory, so that pages 13 and 15 start on the unnamed
   side, both files are still read, with the same items and no problem. No real file that
   starts on that side has been tried.
2. **Only balance sheet items are marked as inside a section sum.** No profit and loss
   item is. For automatic acceptance (4.5), condition 4 therefore rests on the statement
   sums or on a second document for those items.
3. **Not tried:** scanned pages, side-by-side statements, rotated pages, a bank or NBFC
   layout, units other than crore, and a full annual report that also prints
   subsidiaries' statements (these two files each hold one basis only).

## ICICI Bank and TCS (same reader version)
Neither file gave a single figure through the app, so **no wrong figure was produced**.
Behind the refusals there is a wrong one waiting (below).

### What the files hold
| File (both named `..._2025-26_consolidated.pdf`) | Holds |
|---|---|
| ICICI Bank, 16 pages | **Not an annual report, and not only consolidated.** The audited results filing of 18 April 2026: standalone (pages 1 to 10), then consolidated (11 to 16), with quarter and year columns |
| TCS, 62 pages | As named: consolidated balance sheet (page 1), profit and loss (page 2), changes in equity and notes. Seen by displaying pages 1 to 5; the rest were not looked at |

### TCS: refused when opened
The app reported `PDF refused: ENCRYPTED`. The file opens without a password but is
protected: copying of text and changes are not allowed, printing is. The app refuses every
protected file, so page finding and the reader did not run, no text was extracted and
nothing was compared. Allowing files that open without a password would not be enough if
the app is to respect the "no copying" setting. A copy without that setting, from another
source, is needed to test this layout.

### ICICI Bank: nothing found, nothing read
- **Page finding:** no page, for either basis.
- **Consolidated pages given (balance sheet 12, profit and loss 11):** nothing read,
  "page 11: no clear column headings for the two years".
- **Balance sheet page 12 alone:** nothing read, "not shown to be a statement of the company".

Causes:

| Cause | Detail |
|---|---|
| Titles | "Consolidated Financial Results" and "Summarised Consolidated Balance Sheet" are not known headings |
| Columns | Five on the profit and loss: three quarters and two years, under headings on several lines. The balance sheet has three dates |
| Company check | The name is only at the top of the first page of each set, above address lines that are not recognised. No footer names it |

### If the company check had passed
The column reading and label matching were run directly on balance sheet pages 3
(standalone) and 12 (consolidated). The app does **not** do this today. The answer key is
XBRL for 2025-26 and 2024-25; where XBRL has no such item, the printed page.

| Basis | Item | Read, 2025-26 and 2024-25 (crore) | Result |
|---|---|---|---|
| Standalone | Total assets, advances, cash with the central bank | as printed | right |
| Standalone | Equity | 334689.35, 290006.46 | **wrong**: XBRL has 337371.42, 292076.30 |
| Standalone | Total liabilities | none | missing |
| Consolidated | Advances, cash with the central bank, minority interest | as printed | right |
| Consolidated | Equity | 360378.34, 311836.07 | **wrong**: owners' equity as printed is 363060.41, 313905.91 |
| Consolidated | Total assets, total liabilities | none | missing |

No figure came from any profit and loss page: the column reading used for figures found no
columns there, and the second, file order reading matched none. The file order reading found
no columns on either balance sheet. The column reading of the balance sheets picked the two
year ends correctly and passed over the December column.

- **Why equity is wrong:** the page says "Employees stock options/units outstanding" (on
  the consolidated page "Employee ..."), and the label list has "employees stock options
  outstanding". That part is optional, so it is left out of the sum **without any problem
  being raised**. With total liabilities missing, the balance check could not catch it.
- **Total liabilities:** "Borrowings (includes subordinated debt)" matches no label. The
  consolidated page also has "Policyholers' funds" (as printed), for which there is none.
  Matching borrowings alone would leave policyholders' funds out of the total.
- **Total assets, consolidated:** the text comes out as "Total Asset s".

### The XBRL answer key has a fault too
For consolidated ICICI Bank the XBRL reader gives equity of 379571.37 (2025-26) and
328742.65 (2024-25), and no minority interest. Both are the printed capital, stock options
and reserves **plus minority interest** (16510.96 and 14836.74): the filing's reserves
include it and it has no minority interest of its own. So the stored equity of this bank
holds other owners' share, against the rule of the XBRL mapping. This needs a fix or a
check before consolidated bank equity is used in ratios.

## ICICI Bank annual report 2025-26
The owner's file: 349 pages, 20,270,758 bytes, text on the statement pages. Company "ICICI Bank
Limited", bank layout, figures in thousands.

**The app reads nothing from it: no page is found, and with the pages given no figure comes
out. So no wrong figure reaches the owner today. Behind those refusals the reader picks three
wrong items (six figures).**

| Statement | Standalone page | Consolidated page |
|---|---|---|
| Balance sheet | 145 | 271 |
| Profit and loss | 146 | 272 |
| Cash flow (not read by the app) | 147, 148 | 273, 274 |

Page numbers are the file's. Each balance sheet and profit and loss is a single page.

### What the app does
| Step | Result |
|---|---|
| Open, default limits | accepted |
| Page finding, both bases | no page |
| Read, pages 145 and 146, or 271 and 272, given | nothing: "no one unit is named for every statement" |
| Company check on each of the four pages | fails (not reached by the run above) |

| Cause | Detail |
|---|---|
| Unit | The caption is "` in ‘000s" with a curly opening quote. The list has only the straight one, and the line is not reported as an unknown unit either |
| Unrecognised lines over the figures | "Standalone (or Consolidated) financial statements of ICICI Bank Limited"; "at March 31, 2026" (only "as at" is a period); "At At"; "Year ended Year ended"; "Schedule"; on the profit and loss pages also a navigation bar, "Integrated Report Statutory Reports Financial Statements" |
| Company check | The same lines, so the title that does name the company is not taken as one. The footer is "146 \| Annual Report 2025-26" and names no company |

Which of these lines must be accepted before pages are found was not tested one at a time.

### If the unit and company checks had passed
The column reading and label matching were run directly on the four pages, with the unit set to
thousands. The app does **not** do this. The column reading and the file order reading gave the
same figures, both found the right two year columns, and neither raised a section sum problem.
Compared with XBRL (in crore, to two decimals); cash, which XBRL lacks for this bank, with the
page.

| Basis | Items read | Right, both years | Wrong |
|---|---|---|---|
| Standalone | 9 | 8 | total expenses |
| Consolidated | 9 | 7 | total expenses, total liabilities |

Right: revenue, interest earned, interest expended, other income, total assets, advances, cash
with the central bank, and standalone total liabilities. One previous year figure differs by
rounding only (consolidated revenue, 186331.46 printed, 186331.47 in XBRL).

### Wrong figures
| Basis | Item | Read, 2025-26 / 2024-25 | XBRL | What was picked |
|---|---|---|---|---|
| Standalone | Total expenses | 152537.81 / 124604.71 | 134485.23 / 129154.28 | the "TOTAL" under appropriations (profit brought forward plus the year's profit) |
| Consolidated | Total expenses | 172592.77 / 140854.98 | 235061.03 / 221733.39 | the same line |
| Consolidated | Total liabilities | 2238427.52 / 2019193.21 | 2534926.60 / 2313498.76 | deposits, borrowings and other liabilities; "Policyholders' funds" (296499.07 / 294305.56) is left out |

**None of the three raised a problem**, and the two readings agree on them.

- **Total expenses:** a bank's label is "total" in the expenditure section, and the headings
  "III. PROFIT/(LOSS)" and "IV. APPROPRIATIONS/TRANSFERS" do not end that section. The printed
  "TOTAL EXPENDITURE" (150557.04 standalone) is not the XBRL item either: it includes the tax
  inside "Provisions and contingencies", and XBRL's figure does not.
- **Total liabilities:** there is no label for policyholders' funds, and an unmatched line
  among the liabilities does not stop the sum of the other parts.
- With equity not read, assets cannot be balanced against liabilities and equity.

### Missing
| Items | Cause |
|---|---|
| Equity (standalone); minority interest (consolidated, XBRL has none) | The schedule numbers "1A" and "2A" are not taken as note numbers (capital letter), so they stay in the label. For equity the reader raised "a line beside its parts matched no label" and gave no figure |
| Profit after tax | Standalone "Net profit/(loss) for the year" matches no label; consolidated wording wraps over lines |
| Profit of the owners (consolidated) | The label wraps and the figures sit beside "Group" |
| Earnings per share, basic and diluted; face value | "Basic (`)": the bracketed rupee sign is not a known remark |
| Profit before tax, tax, exceptional items | Not printed as lines |
| Shares outstanding, gross and net NPA percentages | Not on the statement pages |
| Operating cash flow | Cash flow is not read |

Of the 20 items XBRL holds for each basis, 8 are read and 12 are not.

### Limits
No limit was hit: 19.3 MB of 80 MB, 349 pages of 1,000, no page refused for its size. Opening
the file and finding both statements of one basis took about 3 seconds of the 2 minute limit,
with a 512 MB heap. Page pictures were not drawn and the upload itself was not run.

## Open
- **Compared so far:** Reliance through the app; ICICI Bank only past the app's checks. No
  NBFC, and no second general company.
- **Fix before any bank is read from a PDF, and before the unit or company checks are
  widened:** total expenses must not come from the appropriations; a liability line that is
  not matched (policyholders' funds) must not leave a total silently short.
- **Then, for this layout to be read:** the curly quote in the unit, the title and column
  heading lines, a company check that fits this report, and capital letters in schedule
  numbers. The company check change is security relevant.
- **TCS:** an unprotected copy of the statements is needed.

No table extraction library is called for on this evidence: the columns were read correctly.
