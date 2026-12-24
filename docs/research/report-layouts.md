# Report layouts (task 4.1)

Checked 2026-12-24 with the reader at version `2-3acfd73ccf08`.

## What was looked at
Reliance Industries, annual report 2025-26, two files saved by the owner:

| File | Pages | Balance sheet | Profit and loss |
|---|---|---|---|
| Standalone | 84 | 13, 14 | 15, 16 |
| Consolidated | 105 | 13, 14 | 15, 16 |

The task asks for three reports. **Only one company was available**, with no bank and no
NBFC. The results below say how the reader does on this layout, not how accurate it is.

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

## Open
Two more companies are needed to meet the task, preferably a bank and a company from a
different report designer, saved by the owner under `data/filings/inbox`. No label or
layout distance needed changing for this report. A table extraction library is not
called for on this evidence.
