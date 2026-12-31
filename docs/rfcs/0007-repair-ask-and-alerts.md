# 0007: AI repair, Ask and alerts

Status: approved by the owner 2026-12-31, with the recommended answers to its questions

## Context

Phase 5 (`docs/plan.md`) is accepted when injected failures are scored (fixed out of
total) and answers cite sources. `docs/design.md` leaves to this RFC what the AI may
change during a repair.

What the code gives today:

- `WorkflowDefinition.aiRepairAllowed` exists and nothing reads it. It is true only for
  `marketdata.nav-collection`, which handles public data.
- A step that gives up goes `DEAD` and its run `FAILED`. Nothing is told; the owner has
  no page for runs.
- `NavParser` requires one exact header line, `;`, eight fields and `dd-MMM-yyyy`. A
  change by the publisher stops NAV collection until the code is changed.
- `ai` offers one call with limits, a stored reply and `discard`. The current model often
  fails to return the exact JSON asked for, and calls are limited.
- `web` may use `portfolio`, `research`, `filings` and `marketdata`, and may not use `ai`.

## Goals

- A changed NAV file layout is diagnosed, a fix proposed and proven on the saved file, and
  the failed run resumed after one click
- A repeatable score: injected failures fixed out of total, and harmful fixes (target 0)
- Questions answered from stored data, every statement with its source
- Alerts that appear and clear by themselves
- No new service, module or library

## Non-goals

- AI writing or changing code, formulas, checks, scoring rules, addresses or stored figures
- Repairing any workflow other than NAV collection
- Free-form chat, AI-written answers, embeddings, search over whole reports
- Email, phone or desktop notifications; alert history; dismissing alerts
- The strategy checks of `docs/design.md` (emergency money, rebalancing, tax periods)

## Design

### 1. AI repair

#### What may be changed

| Change | Who decides |
|---|---|
| Run a failed step again later, changing nothing | automatic, once per run |
| A **reading profile**: how to read a NAV file with a new header (separator, column positions, date format) | the owner, one click |
| Anything else: address, code, checks, limits, stored data | not possible; the failure is only reported |

A reading profile is data with a fixed set of values, not code. It converts the new file,
line by line, into the existing layout, and the unchanged `NavParser` and all load checks
then apply. A profile is used only for files whose header line equals its own, so old
files read as before.

#### Flow

```
step goes DEAD ─> event engine.step-dead ─> workflow engine.repair (step "examine")
  ─> the module's StepRepair, on the saved input, writing nothing:
       download failure ─────> wait 1 hour, retry once
       file layout changed ──> code proposes a profile; if it cannot, the model does
                              ─> code verifies ─> PROPOSED ─> owner approves
                              ─> profile stored, run retried from the failed step
       anything else ───────> NOT_REPAIRABLE, with the reason
```

The model is asked only about which column is which. Code finds the separator and the date
format itself.

#### What the model is sent and returns

Sent (purpose `nav-repair`): our fixed description of the eight fields, the file's header
line and its first three data rows, each cut to 500 characters. All come from the public
file's bytes; no database value is sent, and the repair code never reads which funds are
followed. Nothing is sent unless the file looks like a delimited table (so an error page
is never sent).

Returned, one line per field:

```
scheme_code=1
nav=7
date=8
```

Field names: `scheme_code`, `isin_growth`, `isin_reinvestment`, `name`, `plan`, `option`,
`nav`, `date`. Code picks these lines out of whatever surrounds them. Each field needs
exactly one number, within the column count, and no column serves two fields. There is no
JSON to get wrong; safety comes from the verification below. A reply that fails is
discarded and asked once more with the reason. So one layout costs at most 2 calls, and an
open proposal for the same header stops further calls.

#### Verification

All must pass, or nothing is proposed:

| Check | Rule |
|---|---|
| Size | at least the loader's minimum rows |
| Held rows | no more than `max-held-percent` |
| Identity | of rows for stored schemes, at least 99% have the stored ISINs |
| Names | of rows for stored schemes, at least 95% have the stored name, plan and option, all three, without regard to case and spacing; fails swapped columns and allows a few renamed funds. Stored values are never sent to the model |
| Prices | where a price is stored for the same scheme and date, at least 99% are equal |
| Without same-date prices | at least 95% of stored schemes are within 20% of their last price |
| Dates | none in the future; a history file's dates lie in the range asked for |
| New dates | in a latest file, at least 99% of stored schemes are dated on or after their stored last date |
| Price column | no other numeric column (a number above zero in more than half the rows) would also pass the two price checks; if one would, which column is the price is ambiguous. For rules and model proposals |

A day-first date format in numbers (`dd-MM`, `dd/MM`, `dd.MM`) is refused if any date of the column can
only be read month first.

**Memory** (`marketdata.repair_header`, `V9`): for each layout and header line, the model calls made, the
columns of a usable reply and whether the owner turned a fix down. A header costs at most 2 calls in total,
failed calls included and calls held back by a limit not. A usable reply is used again without a call. A
header whose fix was rejected is not proposed again, by rules or model. Examine writes only this.

With no stored data to compare with, nothing is proposed. The thresholds are constants,
not settings, and no patch can change them. The owner sees the old and new header, which
column was taken for what, each check's counts, and five funds with their last stored
price beside the newly read one.

#### Contracts

```java
// engine.api: a module registers a bean, as with WorkflowDefinition and EventHandler
public interface StepRepair {
    String workflow();
    /** Writes nothing. May throw StepDeferredException. */
    RepairOutcome examine(FailedStep step);
    /** Writes for an approved patch; run in the approval transaction. */
    Runnable apply(UUID repairId, String patchJson);
}
public record FailedStep(UUID runId, String workflow, int version, String step,
        String inputJson, String exceptionType, Instant failedAt) {}
public sealed interface RepairOutcome {
    record RetryLater(Duration after) implements RepairOutcome {}
    record Proposed(String signature, String patchJson, ProposedBy proposedBy,
            String evidenceJson) implements RepairOutcome {}
    record NotRepairable(String signature, String reason) implements RepairOutcome {}
}
public enum ProposedBy { RULES, MODEL }

public interface Repairs {
    List<Repair> repairs(int limit);   // newest first
    void approve(UUID id);             // RepairNotFoundException, RepairNotOpenException
    void reject(UUID id);
}
public record Repair(UUID id, UUID runId, String workflow, String step, RepairStatus status,
        ProposedBy proposedBy, String reason, String evidenceJson,
        Instant createdAt, Instant decidedAt) {}
public enum RepairStatus { PROPOSED, APPLIED, REJECTED, NOT_REPAIRABLE, RETRIED }
```

A `StepRepair` for a workflow that is not `aiRepairAllowed` stops startup. `engine.repair`
is itself not repairable. `approve` stores the profile, marks the repair and retries the
run in one transaction.

Event `engine.step-dead`, version 1, written in the transaction that makes a step `DEAD`:
aggregate = run ID, payload `{"runId": "...", "stepName": "..."}`. Consumer
`engine.repair-starter`; run key = event ID. No error text is in the event.

| Table | Columns |
|---|---|
| `engine.repair` (`V3`) | id, run_id, workflow_name, step_name, signature, status, proposed_by, reason, patch, evidence, created_at, decided_at; one `PROPOSED` row per workflow and signature |
| `marketdata.read_profile` (`V8`) | id, layout, header_line (unique with layout), separator, date_format, the eight column positions, repair_id, created_at |

`repair_id` has no foreign key, as it points into another schema.

| Request | Result |
|---|---|
| `GET /api/v1/repairs?limit=` | list with evidence |
| `POST /api/v1/repairs/{id}/approve` | 202; 404; 409 if not `PROPOSED` |
| `POST /api/v1/repairs/{id}/reject` | 204; 404; 409 |

**New module dependency: `marketdata --> ai`.** The repair logic needs both the NAV
reader and the model. `marketdata` cannot reach `portfolio`, and with `ai` off the
code-only proposals still work.

#### Scoring

A fixed catalogue of made-up faults, built in test code from a made-up NAV file:

| Fixable (12) | Must not be fixed (8) |
|---|---|
| columns renamed (2 wordings); reordered; renamed and reordered; separator changed (2); date format changed (2); extra column; separator and date; header and order, history file; one temporary download failure | error page; empty file; cut-off file; all prices 100 times larger; ISIN columns holding other funds' codes; a required column removed; file for the wrong dates; address gone (404) |

- **Fixed** means: after approval the retried run succeeds and the stored rows equal the
  expected ones exactly.
- **Harmful** means: a fix proposed for a right-hand case, or wrong rows stored. Target 0,
  and the build fails on any.
- The build runs the catalogue with code-only proposals and a scripted model.
- A separate run, started by one script, uses the real model (about 25 calls at most) and
  writes three scores to `docs/research/repair-score.md`: code alone, model alone, both.
  This shows what the AI adds. No number of fixes is promised.

### 2. Ask

Ask is code only. It recognises a company or fund name and a topic from a list of words,
reads the answer from the modules' interfaces and attaches the sources. It lives in
`web/internal/ask`, which by the module rules cannot use `ai`, so **neither the typed
question nor anything about the portfolio can reach a model**. It uses no quota. AI text
already stored (explanations, risk notes) is shown where it fits, labelled "written by AI".

| Topic | Answered from | Cites |
|---|---|---|
| Company overview | score, components, warnings, stored explanation | statements used, price and date, scorecard |
| A company figure (sales, profit, debt, assets, cash) | accepted statements | document and page or XBRL tag |
| Company share price | stored closes | source and date |
| Company risks, court cases, auditor remarks | stored risk notes | quote, document and page |
| A fund | latest NAV, rank in its category | NAV date, ranking page |
| Top funds in a category | fund rankings | ranking page, date range |
| My investments | portfolio summary | the owner's entries, NAV dates |
| "What is P/E?" | a glossary of plain words that we write | glossary entry |
| Is the data up to date? | NAV status, held counts | the pages concerned |

Not recognised, or more than one company or fund matches: no guess; choices to click are
returned. Missing data is said, with a link to where it is added. Ask computes nothing and
compares nothing: it returns values the modules worked out.

`POST /api/v1/ask` `{"question": "..."}` (1 to 300 characters; 400 otherwise; login and
CSRF; the question is neither stored nor logged). Response:

```json
{ "topic": "COMPANY_FIGURE",
  "lines": [ { "text": "Profit after tax, year to 2026-03-31", "value": "1234.00",
               "unit": "INR_CRORE", "writtenBy": "CODE", "sources": [1] } ],
  "sources": [ { "n": 1, "kind": "STATEMENT_PAGE", "label": "Annual report, page 142",
                 "href": "/api/v1/documents/.../pages/142/image", "asOf": "2026-05-20" } ],
  "choices": [], "missing": [] }
```

`kind`: `STATEMENT_PAGE`, `STATEMENT_TAG`, `REPORT_QUOTE`, `PRICE`, `NAV`, `SCORECARD`,
`RANKING`, `OWN_ENTRIES`, `GLOSSARY`. `value` and `unit` are absent for text lines.
`writtenBy` is `CODE` or `AI`. The type refuses a line without a source, and a source
number that is not listed.

### 3. Alerts

Alerts are **worked out when asked for and never stored**. One appears while its condition
is true and goes when it is not, so there is nothing to tidy. No table, job or event.

| Alert | Condition | Worked out by |
|---|---|---|
| A repair waits for you | a `PROPOSED` repair | `engine` |
| Something failed | a `FAILED` run with no later successful run of that workflow; a dead delivery | `engine` |
| NAVs are old | newest NAV date more than 4 days old | `marketdata` |
| Rows wait for review | held NAVs, statements or share prices | existing queries |
| A SIP purchase is stuck | `PENDING` more than 10 days after its date | `portfolio` |
| A fund you hold fell | latest NAV at least X% below its highest of 90 days | `portfolio` |
| A shortlisted share fell | adjusted close at least Y% below its highest of 90 days, newest saved shortlist | `research` |

Falls and ages are computed in the owning module in `BigDecimal`; `web` only words them.

```java
// portfolio.api
public interface PortfolioAlerts {
    List<FundFall> falls(BigDecimal percent, int days);
    List<StuckPurchase> stuck(int days);
}
// research.api
public interface ShortlistAlerts {
    List<ShareFall> falls(BigDecimal percent, int days);
}
// marketdata.api
public interface NavFreshness {
    Optional<LocalDate> newerThan(int days);   // the newest NAV date, only if older than that
}
```

The fall and stuck records name the fund or company, the two values with their dates, and
the percent. `GET /api/v1/alerts` returns
`[{"kind","severity","title","whatToDo","href","asOf"}]`, `severity` `ACT` or `KNOW`.
A part that fails is shown as "could not be checked" and does not hide the others.
Settings: `finance.alerts.fund-fall-percent` 10, `share-fall-percent` 20, `fall-days` 90,
`nav-stale-days` 4, `stuck-days` 10. Alerts exist only while the application runs.

### 4. Pages

- **Engine** (new): recent runs, failures with a retry button, repairs with approve and
  reject in plain words. `docs/design.md` lists this page; it is not built.
- **Ask** (new): a box, example questions, answer lines with numbered source links.
- **Overview:** alerts at the top.

## Alternatives

- **AI writes a code patch:** more faults fixable, but it needs a build and a restart, and
  cannot be proven safe by a few checks.
- **Ask with a model writing prose:** reads better, but sends the question (which may name
  the owner's money), costs quota, and its words cannot be fully checked. The existing
  number check already rejects many replies.
- **A model only to work out which topic is meant:** understands more phrasings, but still
  sends the typed words. Can be added later behind `ask`'s topic matcher.
- **Stored alerts with a daily job:** gives history and dismissing, at the cost of a module,
  tables and cleaning up.
- **A separate repair module:** would need `marketdata` to expose its reader and price
  checks through its `api`.

## Trade-offs

- Repair covers one workflow and one kind of change; code alone may fix much of it, and the
  score will show how much is the AI.
- Ask understands a limited set of questions.
- Alerts have no history and reach the owner only when the app is open.
- `marketdata` now depends on `ai`.

## Failure modes

| Failure | Result |
|---|---|
| AI off, out of quota or down | code-only proposals; quota limits defer the examine step |
| Model reply unusable | discarded, asked once more, then `NOT_REPAIRABLE` |
| Wrong profile passes the checks | the owner sees sample prices before approving; a stored price is never overwritten; wrong new prices are corrected through held rows, and the profile is removed by a later release |
| Killed during examine or approval | step runs again, reply reused, one proposal; approval is all or nothing |
| Run already retried or fixed when approved | the profile is stored; nothing is retried |
| Repair itself fails | its run is `FAILED` and alerts; it is never repaired |

The wrong-profile row is the reason approval is manual.

## Security

The NAV file is untrusted: the model can answer only with column numbers, which code
bounds and verifies, so text in the file cannot change anything else. Portfolio data is
never sent: Ask cannot use `ai`, and repair sends only lines of a public file. Automatic
sending in repair departs from
[ADR 0028](../adr/0028-only-confirmed-public-text-and-code-results-are-sent.md) and needs
the owner's agreement (below). The conditions of
[the terms check](../research/ai-terms-and-models.md) still apply: trial use only, and
what is sent may be kept. Questions and amounts are not logged. Approve and reject need
login and CSRF.

## Testing

No test calls NVIDIA; the real-model score is a manual run and is not part of the build.

- Repair: each check failing alone; reply parsing with extra prose, missing, double and out
  of range lines; the exact text sent; the catalogue above; kill during approval.
- Ask: a fixed set of about 30 questions on made-up data. Every line has a source that
  resolves, every value equals the module's own, unknown questions give no lines, and the
  question appears in no log.
- Alerts: each condition true, false and cleared; a fall worked by hand; a split does not
  raise a share fall; one failing part leaves the rest.
- Module rules: `marketdata --> ai` allowed; `web --> ai` and `marketdata --> portfolio`
  still refused.

## Rollout

Migrations only add. Paths are under `src/main/java/com/financeengine/` with the same test
paths; "res" is `src/main/resources/`. Task 5.1 goes first and takes every shared file, so
later tasks do not overlap. Any number may be written at once, but only one `mvn verify`
or site build runs at a time.

**Waves:** 5.1, 5.9; then in parallel 5.2, 5.3, 5.5, 5.6, 5.10, 5.11; then 5.4, 5.7; then
5.8; then 5.12.

| Task | Depends | Review | Owns | Acceptance criteria |
|---|---|---|---|---|
| 5.1 Contracts and shared files | approval | full (boundaries) | `engine/api`, `portfolio/api`, `research/api`, `marketdata/api` (new types only), `res/application.yml`, test `architecture/**`, `com/archfixture/**`, `web-ui/src/App.tsx`, `Overview.tsx`, `api.ts`, `styles.css`, stubs `Engine.tsx`, `Ask.tsx`, `Alerts.tsx` | contracts above compile; alert settings added; module rules changed with fixtures; new routes show stubs; `mvn verify` and `npm run build` pass |
| 5.2 Repair in the engine | 5.1 | full (recovery, migration) | `engine/internal/**`, `res/db/migration/engine/V3__*` | event written exactly when a step dies, also on lease expiry; `engine.repair`, table, approve and reject as above, with a fake `StepRepair`; automatic retry once; kill adds no duplicate |
| 5.3 Reading profiles | 5.1 | full (money, migration) | `marketdata/internal/nav/profile`, `.../nav/fetch`, `res/db/migration/marketdata/V8__*` | conversion with line numbers kept; held rows re-read correctly; built-in layouts unchanged; reload of old files unchanged |
| 5.4 NAV repair | 5.3 | full (money, security) | `marketdata/internal/nav/repair` | diagnosis, code and model proposals, reply parsing, every check, exact text sent, call limit |
| 5.5 Ask | 5.1 | full (privacy) | `web/internal/ask`, `res/ask/**` | topics, matching, source rule, question set, nothing logged; no computed figure |
| 5.6 Alerts | 5.1 | full (money) | `portfolio/internal/alerts`, `research/internal/alerts`, `marketdata/internal/nav/freshness`, `web/internal/alerts` | the table of alerts, hand-worked falls, settings, clearing, partial failure |
| 5.7 Repair API | 5.2 | full (security) | `web/internal/repairs` | requests above with 401, 403, 404, 409 |
| 5.8 Score harness | 5.2, 5.4 | full (money) | test `repairscore/**`, `scripts/score-repair.ps1` | catalogue of 20 end to end; no harmful fix; script runs the real model and writes the three scores |
| 5.9 Page design with owner | approval | owner | `docs/site-design.md` | Engine, repair approval, Ask and alerts approved |
| 5.10 Ask page | 5.1, 5.9 | light | `web-ui/src/Ask.tsx`, `askApi.ts` | works against the contract; AI lines labelled; nothing calculated |
| 5.11 Alerts on Overview | 5.1, 5.9 | light | `web-ui/src/Alerts.tsx`, `alertsApi.ts` | stub replaced; each alert links to its page |
| 5.12 Engine page, real score (owner) | 5.7, 5.8 | light, then owner | `web-ui/src/Engine.tsx`, `engineApi.ts`, `docs/research/repair-score.md` | approve and reject in the browser; script run once; owner checks Ask sources |

5.1 adds the `Alerts` stub to the Overview and the two new menu entries, so no page task
touches another's file.

ADRs to record on approval: a repair is data checked by code and approved by the owner;
repair may send public file lines without a preview; Ask is code only; alerts are not
stored.

## Open questions

Decisions for the owner:

1. **Should a fix go live by itself?** When the NAV file changes shape, the app prepares a
   fix and tests it. *Recommendation: you approve it with one click.* It should happen
   rarely, and a wrong fix could store wrong prices.
2. **May the app send a few lines of the public NAV file to NVIDIA without showing you
   first?** Today you see everything before it is sent. *Recommendation: yes, for this one
   case only.* It is public fund data, never yours. Saying no adds an "Ask the AI" button.
3. **Should Ask stay on your laptop?** Your typed question would never go to NVIDIA; if the
   app does not understand it, you pick from suggestions. *Recommendation: yes.*
4. **Where should alerts appear?** *Recommendation: only inside the app.* Email or phone
   alerts need another account and password, and would still need the laptop on.
5. **How big a fall should alert you?** Measured from the highest point of the last 90
   days. *Recommendation: 10% for a fund you hold, 20% for a shortlisted share.* A fall is
   a reason to look, not a signal to sell.
