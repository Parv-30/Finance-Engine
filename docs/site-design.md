# Site design

Agreed with the owner on 2026-12-23. Mock-up with made-up figures:
[design/site-mockup.html](design/site-mockup.html). It shows the look and the
navigation; it is not code to copy.

## Aim
A premium, calm interface in the manner of private banking sites. Nothing is thrown
at the reader: detail appears when asked for, and a first-time user finds it on one try.

## Navigation
| Place | Answers | RFC 0003 page |
|---|---|---|
| Overview | How am I doing? | Home |
| Funds | What has a fund's price done? | Fund |
| Investments | What have I put in? | Transactions |
| Review (count) | What is waiting for me? | Held NAVs |

## Detail in three levels
1. Totals and the value-against-invested graph
2. A click on a fund row opens a short summary
3. The fund's own page has everything

On Overview, a slim strip above the totals says what needs the owner. It is absent
when nothing does.

## Look
- Warm charcoal family in both modes, one champagne gold accent, thin rules, much
  space (final, owner's choice):
  - Light, "ivory": page #f8f5ee, header #2a2723, text #2e2a24
  - Dark, "charcoal": page #1c1b19, header #141311, text #e4ded3
  - Neither mode uses pure black or pure white; the mock-up holds the full set
- Serif for the large figures and headings, sans-serif elsewhere, tabular figures
- Green and red only for gain and loss
- Links use the gold-brown accent, never the browser's default blue
- A plain-words "?" beside terms such as XIRR; the price date is always shown

## Dark mode
Required and complete: every page, graph, form and state. A switch in the header;
the first visit follows the system setting and the choice is remembered. Colours
come from one set of named values with a light and a dark version.

## Not yet designed
Forms for adding and correcting entries, empty and error states, and narrow screens.
They are shown to the owner when built.

## Words on screen

Use beginner-friendly words. The stock mock-up (`data/mockups/stocks.html`) is the
reference. Score parts: "Profit strength", "Growth", "Safety", "Value for money"
(higher means cheaper). Use plain phrases instead of ROE, ROCE, ROA, P/E, P/B, Net NPA,
capital adequacy, assets, liabilities, consolidated, NBFC and demerger.

## Stock pages (approved by the owner, 2026-12-24)

Companies, Company, Review and Shortlist, laid out as in `docs/design/stocks-mockup.html`.
Warnings and score show first on a company page; the rest opens on request.

## Report reader pages (approved by the owner, 2026-12-24)

Laid out as in `docs/design/reader-mockup.html`. Automatic acceptance is switched on in a
settings file; the page only shows it. A reading that lacks a needed figure cannot be
accepted: fill it in on the sheet. Lines quoted from a report keep its own words.
