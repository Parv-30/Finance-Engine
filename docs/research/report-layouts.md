# Report layouts (task 4.1)

Checked 2026-12-24 with the reader at version `2-3acfd73ccf08`.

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
1. **A statement that starts on the other side of the spread is refused.** These pages
   pass the company check only through the footer naming the company, which is on one side
   of the spread. With the facing page's footer put in its place, pages 13 and 15 of both
   files fail the check, and the reader would then read nothing ("not shown to be a
   statement of the company"). Page finding would still find them, and giving pages by
   hand would not help. It works here because both statements start on the named side.
   Worth fixing before judging coverage, for example by also accepting the company footer
   of the other page of the statement. Any such change is a security-relevant change to
   the company check.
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

## Open
The task is still not met: only Reliance has been compared.

- **ICICI Bank:** the annual report's statements are needed, saved by the owner; the
  results filing is a different layout. Whether results filings should be read at all is a
  separate decision.
- **TCS:** an unprotected copy of the statements is needed.
- **Fix before any bank is read from a PDF:** the stock options label, and an optional part
  that is printed but not matched should not pass silently.

No table extraction library is called for on this evidence.
