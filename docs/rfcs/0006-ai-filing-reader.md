# 0006: Filing reader and AI analysis

Status: approved by the owner, 2026-12-24.

## Context
Phase 4 (`docs/plan.md`) reads company filings. It is accepted when accuracy is measured
against XBRL and every figure links to its page. In phase 3
([RFC 0005](0005-stocks-and-shortlists.md)) figures come from XBRL or a typed sheet.

**Owner's direction:** the NVIDIA API is limited, so **figures are read without any AI**.
The API is used only to explain and analyse, and the application works fully with it
off. Approval by hand is too much work, so it is automated where independent evidence
agrees. `docs/design.md` and `docs/plan.md` still say the AI extracts, and
the design says unverified extractions are held; their wording changes if this is
approved.

The phase has three parts. Part A (reading text PDFs) meets the plan's criterion. Part B
(analysis) and part C (scanned reports) are extra and do not block it.

**What phase 4 needs from phase 3**

| Needs | For | State on 2026-12-24 |
|---|---|---|
| 3.2 companies | everything | done |
| 3.4 documents and inbox (depends on 3.3 fetcher) | the PDFs to read | not started |
| 3.5 statements and review | where read figures go | not started in the plan; sheet parsing and checks are already in the code |
| 3.6 XBRL reader, and XBRL files saved by the owner | XBRL figures and the accuracy measurement | not started; no files yet |
| 3.10 API, 3.12 pages | review on screen; score explanations | not started |

3.7 (prices) is needed only for explaining scores. Tasks 4.1 to 4.3 can start before
3.4 and 3.5 are done.

**Using published accounts.** Companies publish their reports for anyone to read.
Publishing does not by itself give permission to copy or collect them: copyright and each
site's terms still apply. This is not legal advice. In practice:
- *Reading a report you saved yourself, by code on your own machine,* sends nothing to
  anyone. It is the low-risk case, and HDFC Bank's and ICICI Bank's terms allow
  downloading for personal use.
- *Automatic downloading* stays under the site rules of RFC 0005, unchanged.
- *Sending report text to NVIDIA* copies it to another company. The pages read in
  [task 3.1](../research/stock-source-check.md) say nothing about this. Asian Paints bars
  copying and Maruti Suzuki bars extraction. **The owner accepts this risk** and sends
  text for such companies too. No permission has been obtained.

**Nothing about NVIDIA is verified.** This was written without web access.
`docs/design.md` records third-party reports of about 40 requests a minute and trial
terms that exclude production use. Not known: whether personal research is allowed,
whether text sent is stored, seen or used for training, the free quota, which models are
offered and their size limits. Task 4.11 answers these before anything is sent. Part A
does not wait for it.

## Goals
- Figures from XBRL first, else from a text PDF by our own code, else from a typed sheet
- Each figure from a PDF has its page and printed line
- **No wrong figure accepted without the owner.** A statement is accepted automatically
  only when independent evidence agrees; anything else is held. This is a target that is
  measured, not a guarantee
- Extraction accuracy, and the share accepted without the owner, measured and shown
- Optional analysis: risk notes quoted from the report, and a plain-words explanation of
  the figures and scores the code worked out

## Non-goals
- AI reading, correcting or filling in figures
- The AI calculating, ranking, scoring or advising
- A promise of 100% accuracy (it cannot be given)
- Quarterly results, cash flow analysis, insurers
- Ask, repair, alerts (phase 5); chat, embeddings, training
- A new service

## Design

### Shape
```
XBRL file ─────> XBRL reader (3.6) ──┐
text PDF  ─────> two readings (code) ┼─> checks, evidence ─> held or accepted ─> scores
typed sheet ───> sheet import (3.5) ─┘                                     │
                                                                           │
  optional: report pages, or the code's results ─> ai ─> NVIDIA ─> checked text
```

| Module | Adds |
|---|---|
| `filings` | PDF text and layout, label matching, reads, risk notes, accuracy |
| `research` | score explanations |
| `ai` | model interface, NVIDIA client, limits, call log |
| `web` | endpoints and pages; it never uses `ai` directly |

**One new dependency between modules: `research --> ai`,** so that the module that
computes the scores builds the explanation text. The alternative, `web` passing facts to
`filings`, would open a route from portfolio data to the model, because `web` reads both.
`ai` is usable only by `filings` and `research`; neither depends on `portfolio`. No
events are added.

## Part A: reading figures without AI

### Order of sources
1. An accepted XBRL or sheet statement for the company, period and basis wins. A PDF
   read is then only compared with it; no statement is created.
2. Else the PDF reader, on the owner's request.
3. Else, or for what it could not read, the typed sheet.

### How the PDF reader works
Workflow `filings.read-pdf`, version 1, started by the owner for one document, period and
basis, never scheduled, `aiRepairAllowed` false. Steps `read` and `check`. One read may
be unfinished at a time.

Apache PDFBox (new dependency) gives each piece of text with its position. One page at a
time, disk scratch space, limits of 1,000 pages and 80 MB; encrypted files are refused.

| Stage | Rule |
|---|---|
| Find pages | headings such as "Balance Sheet" or "Statement of Profit and Loss", with "consolidated" or "standalone" matching the request, and a page with number columns. The owner can give the pages instead |
| Rows and columns | text on one baseline is a row; right edges of numbers form columns |
| Choose the year | the column whose heading gives the requested period end. A "Note" column is skipped. No clear heading: nothing is read |
| Unit | the caption ("₹ in crore", "in lakhs") from a fixed list; none or two: nothing is read |
| Match labels | a versioned list of labels and synonyms per industry, under its section heading where a label repeats ("Borrowings" under current and non-current). Exact match after tidying case, spaces and note marks; no guessing |
| Combine | where an item is not one printed line (a bank's equity is capital plus reserves), code adds the parts by a fixed table |
| Numbers | Indian grouping, brackets as negative, `BigDecimal`. A dash or blank is unknown, never zero |

Two rows matching one item, or a missing part, leaves that item unread. Per share values
and share counts have their own unit rules.

**Second reading.** A separate piece of code reads the same pages from the text in the
file's own order, line by line, without using positions. The two readings must give the
same value for every item. It shares the file's text and the label list, so it catches
mistakes in building rows and columns, but not garbled or hidden text or a wrong label.

**Checks.** All checks of RFC 0005, and:
- the previous year column equals the accepted figures for that year, if there are any
- **section sums:** the printed lines of each balance sheet section add to its printed
  subtotal, and the subtotals to the total
- where earnings per share and share count are read, their product is within 10% of
  profit (catches a wrong unit)

### Automatic acceptance
A PDF statement is accepted without the owner only if **all** of these hold. Code judges
the whole statement, never part of it.

| # | Condition |
|---|---|
| 1 | every required item is read, all checks pass, and no label matched twice |
| 2 | both readings agree on every figure |
| 3 | the column is anchored: its heading names the period, **and** the previous year column agrees with accepted figures or with another document's reading of that year |
| 4 | every figure also has a second witness: it is inside a statement sum or section sum that holds, **or** it equals the same year's figure in another document |
| 5 | no other document or XBRL reading disagrees with any figure |

"Another document" means a different file: the next year's report (its previous year
column) or the same year's results filing. Two readings of one file never count.

After each new read or import, code judges the held statements again, so a statement
held today can be accepted when the next document arrives. A first report alone will
often stay held. Accepted statements are marked `accepted_by` = `CHECKS`, with the
evidence stored; the owner can reject one at any time. Later evidence that disagrees
never changes it: the new statement is held and the company shows the warning.

**The switch.** `finance.filings.auto-accept-reader-version` is empty by default: nothing
is accepted automatically. The owner sets it to a reader version only after seeing that
version's measured results. Any change to the rules or label list is a new version, so
automatic acceptance stops until it is measured again.

### Storage and review

| Table (`filings`) | Columns |
|---|---|
| `doc_read` | id, document_id, period_end, basis, pages, status, problems, reader_version, run_id, created_at |
| `read_line` | read_id, item, part, page, line_text, current_token, previous_token, value, unit_scale, problem null |

A migration adds origin `PDF`, `statement.read_id` (null for other origins),
`statement.accepted_by` (`CHECKS` or `OWNER`) and `statement.evidence`.
- A PDF statement that does not meet every condition above is `HELD`, with the unmet
  conditions as reasons, and never reaches scores until accepted.
- To correct or complete it, the owner downloads the reading as a sheet, edits it and
  imports it as in phase 3.
- Review shows an image of the page, drawn by the application, with the printed line
  beside it. Every figure links there. The PDF is still only downloaded, never shown
  inline.
- Rows that matched nothing are listed, so that missing labels can be added. A change to
  the label list or rules raises `reader_version`.

### Honest limits
How well this works is **unknown until measured**. Expect whole or partial failure on:
- scanned pages and pictures of tables: nothing is read
- fonts that extract as garbled text
- two-page spreads, side-by-side statements, rotated pages, tables split across pages
- labels wrapped over lines, unusual wording, totals printed without a label
- items shown only in the notes (shares outstanding, NPA and capital ratios)

A new company is likely to need labels added, which is a code change and a release. The
typed sheet stays the way out. The checks catch wrong sums, but not every wrong line.

**Why 100% cannot be guaranteed.** Both readings can share a mistake, two errors can
cancel in a sum, a report and its next year's report can repeat one, and XBRL itself can
be wrong. The evidence rules make a wrong accepted figure unlikely, not impossible.

### Accuracy
- 10 companies (7 general, 3 banks), each with the latest two annual reports, both bases
  where they exist. XBRL for the latest year is the answer key (about 400 figures).
- 3 companies are for writing the rules. The other 7 are read only after the rules are
  frozen, and their results are the ones reported. After a rule change prompted by those
  7, new companies are needed for an honest figure.
- While measuring, **XBRL is kept out of the evidence**, or it would mark its own answer.
  Correct means equal in rupees within half of the last printed place.
- Reported separately:
  - **wrong figures accepted** by the automatic rule. Target: none
  - **coverage:** the share of statements and figures accepted without the owner
  - reading quality per item and company: correct, wrong, missing
- No errors in a sample is not proof of none: with 280 independent figures it would only
  show, with 95% confidence, an error rate under about 1%. Figures from one report are
  not independent, so the real assurance is weaker. Every later XBRL file is compared
  too, and the running counts are shown.
- A real difference between the filings (regrouping, restatement) is noted and left out
  of the wrong count, with the number shown.
- Code computes the counts; results go to `docs/research/reader-accuracy.md` with the
  reader version. No real documents or figures are committed.

## Part B: analysis with the AI

Off by default (`finance.ai.enabled=false`). With it off, or the service down, or the
quota used up, everything else works; only these two buttons refuse. Text already
produced stays visible.

| | Risk notes (`filings`) | Explanation (`research`) |
|---|---|---|
| Sent | the text of risk, auditor's report and contingent liability pages the owner picks, from one public report | for one company: name, industry, the figures, metrics, component scores and warnings from code (which include price-based ratios) |
| Returned | at most 10 notes: topic, exact quote, page, summary of at most two sentences | a few paragraphs in plain words |
| Code checks | quote is on the page; the summary has no number that is not in the quote | no number that was not sent |

**A failing note** (owner's decision, 24 December 2026). Each note is checked on its own.
Those that pass every check are kept and the others dropped; each kept note records how
many of its reply were dropped, and the screen shows that number. The run fails, and
nothing is stored, if every note fails or the reply is not the asked shape.

**How a page is sent and checked.** Text goes in the order the file draws it, one
sentence or clause to a line. Nothing is added to it. A bullet mark that is a control
character at the start of a line is sent as a space, curly apostrophes as straight ones;
any other control character stays, so a quote across it fails.
- A quote may also start after a heading the layout shows: at most four bold lines,
  broken off with room to spare above plain text of the same column that starts with a
  capital, and following a finished sentence on the same page. The heading is passed to
  the check beside the text. It never ends a quote.
- On a page without side-by-side columns a quote must also be part of the text arranged
  by position. On a page with columns that order mixes them, so only the file's order is
  checked: a file that draws such a page out of reading order is not caught.

**Never sent:** portfolio, SIP or transaction data, whether a company is owned, rule
sets, shortlists, whole documents, file names or paths. Sending shows NVIDIA which
companies are researched.

Before each request the owner sees the exact text and confirms. A notes request is
refused unless the document is marked `ANNUAL_REPORT` or `RESULTS`, is not encrypted,
names the company or its ISIN (a guard against a private file in the inbox). The preview
shows the company's site verdict and terms note; by the owner's decision it does not
block. Fetching still follows RFC 0005: a `FORBIDDEN` site is never fetched.

Output is labelled "written by AI", shown as plain text, stored with model and prompt
version, and never read by scores, warnings or screens. The model is asked for no
opinion, forecast or action. **Code cannot check that an explanation is right in words**
(it could say "rose" where a figure fell), so the figures are shown beside it. An
explanation is marked out of date when its figures change.

### Contract
```java
// ai.api
public interface LanguageModel {
    /** @throws ModelUnavailableException, ModelRejectedException, ModelNotConfiguredException */
    ModelReply ask(ModelRequest request);
    ModelState state();
}
public record ModelRequest(String purpose, String promptVersion, String instructions,
        String untrustedText, int maxOutputTokens) {}
public record ModelReply(String text, String model, boolean fromCache) {}
public record ModelState(boolean configured, String model, int callsToday,
        int dailyLimit, Instant pausedUntil) {}   // pausedUntil null when not paused
// ModelUnavailableException carries a Duration retryAfter
```

One implementation over the OpenAI-compatible chat endpoint with the JDK HTTP client, no
AI library, temperature 0. Workflows `filings.risk-notes` and `research.explain`,
version 1, started by the owner, one call per request.

| Table | Columns |
|---|---|
| `ai.model_call` | id, request_hash, purpose, model, prompt_version, requested_at, outcome, http_status, input_tokens, output_tokens, reply |
| `filings.report_note` | id, document_id, topic, quote, page, summary, model, prompt_version, created_at, dropped |
| `research.explanation` | id, company_id, as_of, facts_hash, text, model, prompt_version, created_at |

A successful reply is reused for the same hash of model, prompt and text, so a retry or
restart does not spend quota. Request text is not stored or logged.

### Key, limits and retries
- `NVIDIA_API_KEY` from `.env`, sent only in the `Authorization` header over HTTPS to
  `integrate.api.nvidia.com` (loopback allowed in tests), no redirects, never logged.
  Blank: the application starts and analysis is refused.
- `finance.ai`: `enabled` false, `model` unset, `requests-per-minute` 10,
  `max-calls-per-day` 100, `max-input-chars` 60,000, `max-output-tokens` 4,000,
  `timeout` 120 s. `model` is set in 4.11. Text over the limit is refused, never cut silently. Free allowance
  only.

| Failure | Result |
|---|---|
| 429, daily limit, pause | step deferred, no attempt used |
| Timeout, 5xx, network | 3 attempts, 1 minute, factor 3 |
| Other 4xx | fails at once |
| 5 failures in a row | calls paused for 15 minutes |

### Prompt injection
Report text is untrusted data. The model has no tools, files or network; instructions
and text are sent separately with the text marked as data (this helps but is no
control). The controls are in code: strict JSON of fixed shape and size, quotes checked
against the page, numbers checked against what was sent, no link or markup rendered, and
no path from a reply to stored figures or scores. A report can still slant a summary;
the quote sits beside it.

## Part C: scanned reports (later)
*This is our reading of the owner's word "automatically"; the owner to confirm.*

Pages without text are read by OCR running on the laptop, with no AI API. Tesseract is
the candidate; its licence, memory use and accuracy on these tables are not yet checked.
Words and positions from OCR go into the same label, column, check and evidence rules.
OCR confuses digits, and a second OCR pass is not independent, so evidence rests on sums
and other documents, and coverage is expected to be low. It has its own measurement on
scanned reports and its own switch,
`finance.filings.auto-accept-ocr-version`, empty by default.

## HTTP interface
Version 1, under `/api/v1`, with the rules of RFC 0005.

| Request | Result |
|---|---|
| `POST /documents/{id}/reads` `{periodEnd, basis, pages?}` | 202 `{"readId","runId"}`; 409 if not readable or one is running |
| `GET /filings/reads`, `GET /filings/reads/{id}` | status, lines, unmatched rows, problems, statement ID |
| `GET /filings/reads/{id}/sheet` | CSV in the sheet format |
| `GET /documents/{id}/pages/{n}/image` | PNG |
| `GET /filings/accuracy` | wrong accepted, coverage and reading counts, by reader version |
| `POST /statements/{id}/reject` (RFC 0005) | also allowed for a statement accepted by checks |
| `GET /analysis/state` | `ModelState` |
| `GET /documents/{id}/notes/preview?pages=`, `POST /documents/{id}/notes` | text and `contentHash`; then 202 with that hash, else 409 |
| `GET /companies/{id}/notes` | notes with document and page |
| `GET /companies/{id}/explanation/preview`, `POST`, `GET /companies/{id}/explanation` | the same pattern for explanations |

## Alternatives
- **AI reads the figures:** likely copes with more layouts, but spends a limited quota
  and sends every report away. Rejected by the owner.
- **A local model:** the laptop lacks the memory.
- **A table extraction library:** less code, but still needs the label, year and unit
  rules. Task 4.1 may propose one if rows and columns prove hard.
- **Approve every reading by hand:** safest, but the owner finds it too much work.
- **Accept whatever passes the statement sums:** more coverage, but the previous year's
  column also sums correctly.
- **A paid data API:** broad coverage, but no page links (RFC 0005).

## Trade-offs
- More of our own code, tuned layout by layout; some reports will still need typing.
- Strict evidence means many statements are held, mostly first reports of a company.
- Automatic acceptance can let a wrong figure into scores; marks and reject limit it.
- A new module dependency for explanations.
- Analysis depends on a free trial service that can change or stop.

## Failure modes

| Failure | Result |
|---|---|
| Layout not understood | partial or no reading, with the reason; use the sheet |
| Wrong line, column, unit or basis | held by checks and evidence; if wrongly accepted, the owner rejects it and the reader version is switched off |
| Restated or regrouped figures | readings disagree, so held |
| Huge or broken PDF | read fails; limits protect memory |
| Killed during a read or call | step runs again; one statement, cached reply reused |
| AI off, down or out of quota | analysis waits or refuses; nothing else is affected |

## Security
PDFs are parsed as untrusted input: page, size and time limits, encrypted files refused,
no scripts, attachments or links followed, PDFBox kept up to date. Login always, CSRF on
changes, no request takes a file path. Key, sending and injection rules as above.

## Testing
No test calls NVIDIA; a local server imitates it. Made-up PDFs are built in test code:
two years, note column, both bases, units, brackets, dashes, repeated labels, parts,
wrapped label, scanned and encrypted pages. Tests also cover: each acceptance condition
failing on its own keeps the statement held; nothing accepted with the switch empty or at
another version; a held statement accepted when evidence arrives; a consistently wrong
column held; accepted data never changed; accuracy counts on a worked case; the
exact text sent; the key absent from logs and tables; each failure in the table above;
invented quotes and numbers rejected; a page saying "ignore your instructions"; and
everything in Part A passing with `ai` disabled.

## Rollout
Migrations only add. `pom.xml`, `application.yml`, `filings` migrations and `web-ui/`
have one owner at a time. Paths are as in `docs/plan.md`. Every Java or SQL task ends
with `mvn verify` passing and output shown, so those runs are queued one at a time. The
DB column says whether the task's own work and tests need the database.

| Task | Depends | Review | DB | Owns | Acceptance criteria |
|---|---|---|---|---|---|
| **A** | | | | | |
| 4.1 Layout check (no code) | approval, 3 saved reports | owner | no | `docs/research/report-layouts.md` | pages, columns, units, labels and scans recorded; what the reader cannot do is said |
| 4.2 PDF text, pages, images | 4.1 | full (security) | no | `filings/internal/pdf`, `pom.xml` | positions by page, page finding, limits, encrypted and scanned cases; a 300 page file within stated memory |
| 4.3 Table and label reading | 4.2, 3.5's items | full (money) | no | `filings/internal/extract`, label resources | pure code; both readings, section sums, every rule and failure on hand-worked cases |
| 4.4 Read workflow, held statements | 3.4, 3.5, 4.3 | full (money, migration) | yes | `filings/api`, `filings/internal/read`, `.../statement`, filings migration | tables; all held; accepted data untouched; kill adds no duplicate |
| 4.5 Automatic acceptance | 4.4 | full (money, migration) | yes | `filings/internal/acceptance`, `.../statement`, filings migration, `application.yml` | the five conditions, evidence stored, re-judging, the switch, reject; off by default |
| 4.6 Reading API | 4.5, 3.10 | full (security) | yes | `web/internal/filings` | read, sheet, image and reject requests with 401, 403, 404, 409 and validation |
| 4.7 Accuracy | 3.6, 4.6 | full (money) | yes | `filings/api`, `filings/internal/accuracy`, `web/internal/filings` | dry run of the rule with XBRL withheld; wrong accepted, coverage and reading counts match a worked case |
| 4.8 Page design with owner | approval | owner | no | `docs/site-design.md` | review, evidence, accuracy and analysis screens approved |
| 4.9 Reading pages | 3.12, 4.7, 4.8 | light | no | `web-ui/**` for these | `npm run build` passes; nothing calculated; auto-accepted marked; page links work |
| 4.10 Measure and switch on (owner) | 4.9, XBRL files | owner | real | `docs/research/reader-accuracy.md` | test set measured; owner reads the results and decides on the switch; backup taken |
| **B** | | | | | |
| 4.11 Terms and model check (no code) | approval | owner | no | `docs/research/ai-terms-and-models.md` | terms quoted with date; retention, training, quota and limits recorded; a model chosen; go or stop |
| 4.12 Model client | 4.11 | full (security, migration) | yes | `ai/**`, ai migration, `application.yml`, test config | interface, limits, failures, cache and key rules against a local server |
| 4.13 Risk notes | 4.2, 4.12, 3.4 | full (security) | yes | `filings/api`, `filings/internal/notes`, filings migration | send rules, preview, quote and number checks, injection case |
| 4.14 Explanations | 4.12, 3.9, 3.10 | full (security) | yes | `research/api`, `research/internal/explain`, research migration, `architecture/**` | only the listed facts sent; number check; `research --> ai` allowed and tested |
| 4.15 Analysis API and pages | 4.8, 4.13, 4.14 | full (security) | yes | `web/internal/analysis`, `web-ui/**` for these | requests above; confirm before sending; AI text labelled and plain; rest works with AI off |
| **C** | | | | | |
| 4.16 OCR trial (no code) | 4.10, owner agrees to install | owner | no | `docs/research/ocr-trial.md` | licence, memory, time and errors on 3 scanned reports; go or stop |
| 4.17 OCR reading | 4.16 | full (money, security) | yes | `filings/internal/ocr`, `pom.xml`, `application.yml` | runs locally; same rules; own switch; off by default |
| 4.18 Measure OCR (owner) | 4.17 | owner | real | `docs/research/reader-accuracy.md` | scanned test set measured; owner decides on its switch |

Part A comes first. Phase 4 can end after parts A and B; C does not block it. ADRs on
approval: figures are read by code, never by AI; automatic acceptance only on independent
evidence, after measurement; page images instead of inline PDFs; publisher-terms risk
accepted for sending report text; only confirmed public text and code results are sent;
`research` may use `ai`.

## Open questions

**Answered by the owner (2026-12-24), to be confirmed with this draft**
- Report text may be sent to NVIDIA even where the company's terms forbid copying; the
  owner accepts the risk.
- Approval is automated; check how good the PDF reader is, then decide.
- 100% accuracy is wanted. This draft defines it as no wrong figure accepted without the
  owner, measured first, and cannot guarantee it.

**To confirm**
1. **Scanned reports.** We read "automatically" as: they should be read too, by local
   OCR, later (part C). *Recommendation: yes, but only after part A is measured.*
2. **The acceptance rule** is strict, so many statements will be held, above all first
   reports. *Recommendation: keep it;* loosen only with measured results.

**Still to decide**
3. **NVIDIA's own terms.** The accepted risk covers publishers' terms, not these.
   *Recommendation: send nothing until 4.11 says go.*
4. **Is part B in phase 4?** *Recommendation: yes, after part A,* risk notes first.
5. **XBRL files.** *Recommendation: save them by hand* as for 3.6, and both years'
   reports for each test company. Without XBRL, accuracy can only be measured against
   typed figures, which changes the plan's criterion.
6. **Order.** *Recommendation: after 3.12, finish 3.13 with XBRL or a few typed
   companies, then use the reader for the rest.*
