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

## Engine, Ask and alerts (approved by the owner 2026-12-31)

For [RFC 0007](rfcs/0007-repair-ask-and-alerts.md). The same look as the rest: thin rules,
cards, serif headings, gold for "look here", no new colours. Figures below are made up.

The menu becomes: Overview, Ask, Funds, Top funds, Investments, Companies, Shortlist,
Review, Engine.

### Alerts on Overview

```
 Overview
 ------------------------------------------------------------------------
 | NEEDS YOU                                                             |
 |  1 repair is waiting for your decision                       Open ->  |
 |  Open the Engine page, read what would change, then approve or reject. |
 |  ...................................................................  |
 |  2 fund price rows are waiting for your review               Open ->  |
 ------------------------------------------------------------------------
   WORTH KNOWING
   Example Flexi Cap Fund is 11.20% below its recent high      Open ->
   It was 84.10 on 3 Nov and 74.68 on 30 Dec. A fall is a reason to
   look, not a signal to sell.
 ------------------------------------------------------------------------
 Current value
 Rs 4,12,300
```

- These replace the "N items need your decision" strip, which would say the same twice.
- "Needs you" (`ACT`) is on the gold strip colour. "Worth knowing" (`KNOW`) is plain, between
  thin rules. A fall is not coloured red.
- Each alert shows its title, what to do, the date if it has one, and one link.
- Three show in each group; "Show 2 more" opens the rest.
- "Could not check ..." is shown like any other alert, so silence always means all is well.
  If the whole check fails: "Alerts could not be checked. This is not an all clear."
- While checking: a small "Checking for alerts..." line. Nothing to report: nothing shown.

### Engine

Answers "Is the app doing its jobs?" What needs a decision is first; history is closed.

```
 Engine
 The jobs the app runs by itself, such as the daily price download.

 Waiting for you
 -----------------------------------------------------------------------
 | The fund price file changed shape                                    |
 | The download stopped on 30 Dec. A new way of reading the file has    |
 | been worked out and tested. Suggested by AI, checked by the app.     |
 |                                                                      |
 | Fund               Stored price          Newly read price            |
 | Example Flexi Cap  74.68 on 29 Dec       74.91 on 30 Dec             |
 | Example Liquid     2,911.04 on 29 Dec    2,911.55 on 30 Dec          |
 |                                                                      |
 | > All 9 checks passed                                                |
 | > What changed in the file                                           |
 |                                                                      |
 | [ Approve the fix ]   [ Reject ]                                     |
 -----------------------------------------------------------------------

 Failed jobs
 Check company website        failed 28 Dec            [ Try again ]
   > What went wrong

 Daily price download          Last run 30 Dec, failed  [ Run now ]

 > Recent jobs
 > Past repairs
```

- **Repair card:** up to five sample prices show without a click; the person judges whether
  the new prices look sensible. "All 9 checks passed" opens each check with its counts
  ("1,204 of 1,204"); one with nothing to compare says so. "What changed" shows the old and
  new first line of the file, as plain text, and which column was taken for what.
- **Approve** asks once more: "Use this way of reading the file from now on? It cannot be
  undone here." [Yes, approve] [Cancel]. Then: "Approved. The failed job is tried again if
  it is still failed."
- **Reject** asks too: "Reject this fix? The app will not suggest one for this file shape
  again, and prices stay stopped until the app is updated."
- A repair already decided elsewhere: "This was already decided", and the list reloads.
- **Failed jobs:** failed ones with no later success. Failed updates between parts of the
  app are listed here too, each with "Try again". Nothing failed: "Nothing has failed."
- Jobs have plain names (daily price download, price history download, price reload, company
  website check, report reading, risk notes, company explanation, repair check), never the
  internal ones. The raw error text shows only inside "What went wrong".
- **Past repairs:** one line each: "Approved by you", "Rejected by you", "Tried again by
  itself", or "Could not be fixed" with the reason.

### Ask

```
 Ask
 Answers come only from what the app has stored. Your question stays on
 this computer and is not saved.

 [ Ask about a company, a fund or your money...        ]  [ Ask ]

 Try:  What is P/E?  |  How are my investments doing?
       Is the data up to date?  |  top equity funds

 -----------------------------------------------------------------------
 Example Ltd: overall score out of 100                        72  [1][2]
 Example Ltd: Safety score out of 100                         81  [1][2]
 [written by AI] Sales grew while debt stayed low ...              [3]

 Sources
 [1] Scorecard of Example Ltd                        as of 30 Dec 2026
 [2] Statement for the year to 31 Mar 2026, page 142
 [3] AI explanation, written from figures of 30 Dec 2026
```

- A click on an example, or on a suggested choice, asks it at once. Enter also asks.
- Every line ends with its source numbers. A source opens its page; report pages and files
  open in a new tab, so the answer stays. A glossary source has nothing to open.
- AI text carries a "written by AI" tag. Report quotes keep the report's words.
- Values are shown as stored, only formatted (rupees, percent, date). Nothing is calculated
  and nothing is coloured as good or bad.
- Missing information is listed under the answer, each with a link to where to add it.
- Not understood: "I did not understand that. Try one of these." with the choices as buttons.
- One answer at a time, kept while the app is open. No chat history.
- Errors: "Ask could not answer. Try again." The typed question stays in the box.

On a narrow screen all three stack in one column, each sample price named beside itself.

### Choices for you

1. **Alerts on Overview:** the list above (recommended), or one line "3 things need you"
   that opens on a click. The list saves a click and it is hard to miss.
2. **Approving a repair:** ask "are you sure?" (recommended), or act on the first click. One
   extra click, because an approved fix cannot be undone from the page.
3. **Engine in the menu:** always there (recommended), or reached only from an alert. Always
   there lets you check that the daily download works even when nothing is wrong.

## For you (approved by the owner 2027-01-01)

For [RFC 0008](rfcs/0008-recommendations.md), section 9. The same look as the rest, with more
space: one column, few words, and reasons and details behind a click. Names and figures below
are made up.

"For you" goes in the menu after Overview.

### The page

```
 For you
 Matches your interests. Not advice.


 [ What are you curious about?                          ]   [ Find ]


 ( Clean energy x )   ( Banking x )   + Add



 Companies

 ------------------------------------------------------------------------

   Example Solar Ltd
   Clean energy
                                          Why?     Save     Not for me

 ------------------------------------------------------------------------

   Example Grid Ltd
   Clean energy -> Power and energy
                                          Why?     Save     Not for me

 ------------------------------------------------------------------------

   Show more



 Funds

 ------------------------------------------------------------------------

   Example Energy Fund
   Clean energy -> name mentions "energy"
                                          Why?     Save     Not for me

 ------------------------------------------------------------------------

   Show more



 > Saved (2)

 > What I have learned
```

- A card has a name, one short line and three actions. The name opens the company or fund.
- Three cards show in each list; "Show more" opens the rest.
- **Find** only proposes topics. They appear as chips to edit, with [ Save interests ]. Up to
  five. "+ Add" opens the full list of topics.
- **Ask the AI** sits beside Find only when switched on, with one line under the box: "Sends
  what you typed to NVIDIA."
- **Save** moves the item to "Saved", where "Unsave" brings it back.
- **Not for me** replaces the card with "Hidden. Undo".

### Why? (opens inside the card)

```
   Example Grid Ltd
   Clean energy -> Power and energy
                                        Close     Save     Not for me

       (Clean energy) ---- (Power and energy) ---- (Example Grid Ltd)
        your interest          related                 company

       Tagged: annual report, page 12
       From your hint, 3 opens, 1 save
```

- The picture is the path, left to right; on a narrow screen, top to bottom.
- The second line says where the link comes from: "Tagged: ...", "Tagged by you", "Its name
  mentions ..." or "Its category is ...".

### What I have learned (closed until clicked)

```
 v What I have learned

   Clean energy     ####################          75%     >
   Banking          #######                       25%     >


 > Hidden (1)


   Suggestions up to date, 10:42                          Rebuild


                                            Erase everything learned
```

- A click on a topic shows its counts: "Hint, 3 opens, 1 save, 1 shortlist".
- "Hidden" lists what you dismissed, each with "Undo".
- The status line is one of: "Up to date, <time>", "Catching up", "Using the simple method
  (Neo4j is off)" or "Using the simple method (Neo4j cannot be reached)". "Rebuild" is absent
  when Neo4j is off.
- **Erase** asks once: "Erase your hint, saves, hidden items and what was learned? Company
  topics stay. This cannot be undone." [ Yes, erase ] [ Cancel ]

### Empty and error states

One line each, only when true.

| When | The page says |
|---|---|
| No interests yet | "Tell me what you are curious about." (no lists) |
| No company matches | "No loaded company matches yet." |
| Some companies have no topic | "4 companies have no topic yet." (under Companies) |
| No fund matches | "No fund matches yet." |
| Fund list not loaded | "Funds appear after fund history is loaded." |
| Funds shown | "Equal matches are ordered by past returns." (small, under Funds) |
| Loading fails | "Suggestions could not load. Try again." |

### On existing pages

```
 Example Grid Ltd                                                  Save

 Power and energy                                           Edit topics
```

- **Company page:** one quiet line of topics under the name. "Edit topics" opens the list with
  ticks, [ Done ] [ Cancel ]; each topic's source shows there. No topic: "No topic yet".
- **Fund card:** "Save" only, which reads "Saved" once pressed.
- If saving or recording an open fails, the page stays as it is; only a failed Save says
  "Not saved. Try again."

### Choices for you (For you)

1. **Path picture:** behind "Why?" (recommended), or always on each card. Behind a click is
   much calmer. The RFC puts it on the card, so this is a small change to it.
2. **What I have learned:** closed at the bottom of the page (recommended), or its own tab.
3. **Menu place:** after Overview (recommended), or beside Companies.
4. **Score or fund rank on a card:** leave it out (recommended), or show it. It does not
   change the match.
