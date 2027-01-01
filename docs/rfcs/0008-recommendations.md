# 0008: Suggestions that match your interests

Status: approved by the owner, 2027-01-01, with the recommendation for each open question
(downloading Neo4j still needs a separate yes)

## Context

The owner gives a vague hint ("I like clean energy"). The app starts from it, watches what
they open, save, shortlist and dismiss, adjusts itself, and shows companies and funds that
match, each with the reason. The main purpose is a strong backend piece for a CV.
The owner has chosen Neo4j, installed locally without Docker.

What the data can support today:

- About 15 companies are loaded. `filings.api.Industry` is only `GENERAL`, `BANK`, `NBFC`
  or `INSURER`, so nothing says that a company is in clean energy.
- There is **no fund holdings data**. A fund has a name and the publisher's category line.
  A "Sectoral/ Thematic" category does not say which sector.
- There is no record of what the owner looks at, and no way to save one company or fund.

So every link between a topic and a company or fund is either written down by a person or
read from a fund's own name or category, and the screen says which.

## Goals

- A hint gives a first list at once; later actions visibly change it
- Every suggestion shows its path, such as *your interest Clean energy -> related: Power ->
  this company (tagged from its annual report)*
- The owner can see what was learned, and erase it
- PostgreSQL stays the source of truth; Neo4j can be wiped and rebuilt at any time
- The application works with Neo4j stopped or not installed
- Numbers to quote that a test or script produces

## Non-goals

- Buy, sell or hold advice, price forecasts, suggested amounts
- Knowing what a fund holds
- Machine learning, embeddings, learning from other people
- Using portfolio data (SIPs, transactions, values) as a signal
- Guessing company topics automatically, with or without AI
- A new service of ours, or Spring Data Neo4j

## Design

### 1. Module and ownership

New module `interests`, schema `interests`, inside the same application. It owns topics,
company tags, activity, learned weights and the graph. It is a module and not part of
`research` because it has its own data and its own store.

Allowed: `interests --> engine, marketdata, filings, research, ai`; `web --> interests`.
Nothing else depends on it. It **cannot** use `portfolio`, so the build proves that
portfolio data is not an input. Added ArchUnit rule: `org.neo4j..` is used only in
`interests.internal.graph`.

### 2. Topics and links

Topics are a versioned resource file (`interests/topics`), not a table: slug, name, words
that match a hint, related topics, fund name words, fund category lines.

Seed list: Clean energy, Power and energy, Electric vehicles, Automobiles, Technology,
Banking, Financial services, Health and pharma, Consumer goods, Manufacturing,
Infrastructure, Defence, Metals and mining, Chemicals, Real estate, Telecom, Agriculture,
Government-owned companies, Large companies, Mid and small companies, Index funds, Tax
saving.

Related pairs include Clean energy with Power and energy and with Electric vehicles;
Electric vehicles with Automobiles; Banking with Financial services; Infrastructure with
Manufacturing; Defence with Manufacturing.

| Link | Where it comes from | Shown as |
|---|---|---|
| Company to topic | A seed file (`isin,topic,basis`), each row naming its basis (a report page or the company's own description), confirmed by the owner; and the owner's own additions and removals | "tagged: <basis>" or "tagged by you" |
| Fund to topic, by name | Whole-word match of the topic's fund name words in the scheme name | "its name mentions ..." |
| Fund to topic, by category | Fixed category lines, such as Large Cap, Index, ELSS | "its category is ..." |

Only open-ended Direct Growth funds are used. A company without a tag is never suggested,
and the page says how many are untagged. A hint may well match **no loaded company**; the
page then says so and shows what it has.

"SIP" suggestions are fund suggestions: a SIP is a way of paying into a fund. The app does
not know whether a given fund accepts one and does not claim it.

### 3. Signals and learning

| Signal | Weight | Notes |
|---|---|---|
| Hint, for each chosen topic | 6 | a head start that fades, so that behaviour takes over |
| Save | 5 | new button; Unsave removes the contribution; a saved item leaves the suggestions and is listed apart |
| Shortlist saved | 3, shared equally by the companies that passed | from an event of `research` |
| Dismiss ("not for me") | 3, against | lowers its topics but never removes one; also hides that item until undone |
| Open a company or fund | 1 | at most once per item per day |

An item's weight is split equally between its topics. For each topic, with a half-life of
**45 days**:

`for = sum of weight x 2^(-age / 45 days)` over every signal but dismissals

`against = the same sum over dismissals`

`strength = for x for / (for + against)`, and 0 if nothing is for the topic

`share = strength / sum of all strengths`

So dismissals take from a topic the fraction of what was said about it that was against it:
6 for and 3 against leaves 4. They cannot bring a hinted, saved or opened topic to zero.

Until 2027-01-01 the dismissals were subtracted (`max(0, for - against)`). In the
[simulation](../research/interest-evaluation.md) that zeroed most topics, the remaining
ones ran out of unseen companies, and lists emptied. The price of the change: a topic liked
once by mistake stays in the list at a low share, and where only one topic has a strength,
its share is 1 however often its items are dismissed (the dismissed items are still hidden).

All parts fade at the same rate, so a long break does not reorder anything; it only means
that new actions count for more than old ones. Age uses the injected `Clock`.

"Learns" means exactly this arithmetic. It is not machine learning, and should not be
described as such on a CV.

### 4. Ranking

Two kinds of path, and no others:

1. **Direct:** a topic of interest is a topic of the item
2. **Related:** a topic of interest is related to a topic of the item; counts half

`match(item) = sum over the item's topics U of max(share(U), 0.5 x max share(T), T related to U) / sqrt(number of the item's topics)`

Worked example: strengths Clean energy 6 and Banking 2 give shares 0.75 and 0.25. A company
tagged Clean energy scores 0.75; one tagged Power and energy scores 0.375; one tagged
Banking and Technology scores 0.177.

- Companies and funds are two separate lists; at most 3 per topic in each. The limit keeps a
  list from being one topic, and also makes it shorter than asked for when few topics have
  a strength (in the simulation 4.4 of 10 places are filled straight after a one-topic hint)
- Equal companies are ordered by name. Equal funds are ordered by the existing fund ranking
  (past returns), then name
- The company score or fund rank may be shown beside a card as a fact; it never changes
  the match
- The reason is filled from a fixed template with the path, the basis of the link and the
  counts behind the interest ("from your hint, 3 opens, 1 save"). No AI writes it
- Code computes everything in `BigDecimal`. **Neo4j says which paths exist; Java says how
  much they are worth**, from the weights in PostgreSQL

### 5. The hint

Word matching from the topic file comes first. The owner sees the matched topics as chips,
edits them and saves. The typed text is not stored or logged.

If AI is on (off by default, its own setting as well as `finance.ai.enabled`), an "Ask the
AI" button sends the typed text and the list of topic names, and nothing else (purpose
`interest-hint`). The reply is one slug per line; anything not in the list is dropped. The
owner still confirms. Off, failing or out of quota: word matching and the full topic list.

### 6. Flow

```mermaid
flowchart LR
  ui["Hint, open, save, dismiss"] -->|"one transaction"| log[("interests.activity")]
  ui --> ob[("engine.outbox")]
  rs["research: shortlist saved"] --> ob
  ob -->|relay| learn["consumers"]
  learn --> log
  learn --> w[("interests.interest")]
  w --> sync["graph sync loop"]
  tags["tags, fund list, topic file"] --> sync
  sync -->|Bolt| neo[("Neo4j")]
  neo --> rank["ranker"]
  w --> rank
  w -.->|"Neo4j off"| java["same paths, in Java"] -.-> rank
```

The relay consumers touch **PostgreSQL only**. A consumer that wrote to Neo4j would fail
while Neo4j is off, end `DEAD` after 5 attempts, raise alerts, and could hold up the single
relay thread.

| Consumer | Event | Does | Why a repeat is harmless |
|---|---|---|---|
| `interests.learn` | `interests.changed` v1 | recomputes all strengths from the activity log and raises the revision | full recompute, in any order |
| `interests.shortlisted` | `research.shortlist-saved` v1 | reads the shortlist through `research.api`, adds activity rows, publishes `interests.changed` | unique key on event ID and company |

`interests.changed` is written, in the same transaction, by every hint, action and tag
change (a tag change moves weight between topics). Payloads are `interests.changed`: `{}` with aggregate `owner`; `research.shortlist-saved`:
`{"shortlistId": "..."}` with the shortlist ID as aggregate. Outbox rows are never deleted,
so no event says what the owner looked at.

### 7. Graph model

```
(:Profile {id:'owner'})-[:INTERESTED_IN {weight}]->(:Topic {slug, name})
(:Topic)-[:RELATED_TO]-(:Topic)
(:Company {id, name})-[:ABOUT {basis}]->(:Topic)
(:Fund {code, name})-[:ABOUT {basis}]->(:Topic)
(:SyncState {contentHash, syncedAt})
```

Unique constraints on `Topic.slug`, `Company.id` and `Fund.code`. Funds with no topic are
left out. `weight` is a float kept only for looking at the graph; ranking does not read it.
Activity is not copied to Neo4j.

**Sync is rebuild.** The graph is small (hundreds of nodes), so there is no incremental
update to get wrong:

1. Every 5 seconds, if the revision has changed, or 10 minutes have passed: build the
   wanted content from PostgreSQL and the modules
2. Every 10 minutes and at startup, read the graph back and compare its hash with the
   wanted one (the **drift check**); otherwise compare with `SyncState`
3. If different, delete and recreate everything in one Neo4j transaction

The same code serves first load, repair of drift and the "Rebuild" button.

### 8. Contracts

```java
// interests.api
public interface Interests {
    InterestProfile profile();
    HintMatch match(String text, boolean useModel);
    void setHint(List<String> topics);              // 1 to 5; replaces the earlier hint
    void record(ActivityKind kind, ItemRef item);
    void reset();
}
public interface Suggestions { SuggestionList top(ItemType type, int limit); }   // 1 to 20
public interface CompanyTopics {
    List<TopicTag> tags(UUID companyId);
    void replace(UUID companyId, List<String> topics);
}
public interface GraphAdmin { void rebuild(); }   // refused when the graph is off
public enum ItemType { COMPANY, FUND }
public record ItemRef(ItemType type, String id) {}  // company UUID or scheme code
public enum ActivityKind { OPENED, SAVED, UNSAVED, DISMISSED, UNDISMISSED }

// interests.internal.suggest, implemented in Java and in Neo4j
interface PathSource { List<TopicPath> paths(Set<String> interestedTopics); }
record TopicPath(ItemRef item, String itemTopic, String viaTopic, LinkBasis basis) {}
```

| Request | Result |
|---|---|
| `GET /api/v1/interests` | all topics; learned topics with strength, share and counts by signal; saved and dismissed items; graph state `OFF`, `UNAVAILABLE`, `BEHIND` or `IN_SYNC` with the last sync time |
| `POST /api/v1/interests/hint/match` `{"text","useModel"}` | 200 `{"topics":[], "matchedBy":"WORDS"\|"MODEL"}`; text 1 to 200 characters; stores nothing |
| `PUT /api/v1/interests/hint` `{"topics":[]}` | 204; 400 |
| `POST /api/v1/interests/activity` `{"kind","type","id"}` | 202; 400; 404 |
| `DELETE /api/v1/interests` | 204, everything learned erased |
| `GET /api/v1/suggestions?type=&limit=` | `{"method":"GRAPH"\|"SIMPLE","untaggedCompanies":n,"fundsLoaded":bool,"items":[{"type","id","name","match","reason","path":[{"kind","label"}]}]}`; `match` is a decimal string; `fundsLoaded` is false while fund history is not loaded, so no fund is suggested |
| `GET`, `PUT /api/v1/companies/{id}/topics` | 200 `[{"topic","source":"SEED_FILE"\|"OWNER","detail"}]`; `{"topics":[]}` replaces them, 204; 404, 400 |
| `POST /api/v1/interests/graph/rebuild` | 202; 409 if the graph is off |

All need the login; changes need CSRF. IDs travel in bodies except the company ID, as today.

Tables (`interests`, `V1`): `activity` (id, kind, item_type, item_id, topic for hints, at,
day, source_event_id), `interest` (topic, strength, as_of), `company_topic` (company_id,
topic, added or removed; overrides the seed file), `state` (revision, reset_at).

Settings: `finance.interests.graph.enabled` `false`, `graph.uri` `bolt://127.0.0.1:7687`,
`NEO4J_PASSWORD` in `.env` (blank leaves the graph off), `half-life-days` 45,
`model-hint-enabled` `false`.

### 9. Screens

- **For you** (new): hint box with topic chips; "Companies" and "Funds" that match your
  interests, each card with its reason, Save and "Not for me"; a small path picture behind "Why?"
- **What I have learned** (same page): topics with strength bars and the counts behind
  them, dismissed items with undo, "Erase everything learned", graph status and Rebuild
- **Company page:** topic tags, editable; Save. **Fund card:** Save

Wording is "matches your interests". Never "recommended", "buy" or "best", and a line says
that a match is not advice. Where past returns order equal funds, it says so.

### 10. Neo4j on this machine

**Nothing is downloaded or installed without the owner's permission.** The facts marked *
are from memory and **not verified**; task 6.1 checks them on neo4j.com first.

| Item | Value |
|---|---|
| Edition and version | Community, 5.26 long-term support line*; use a newer long-term line if one exists |
| Java | Java 21, already used by the project, is supported*. Newer yearly releases (2025.x on) also need 21 or later* |
| Licence | Server GPLv3*; Java driver Apache 2.0*. We talk to it over the network and do not ship it, so the project's own licence should be unaffected (not legal advice) |
| Download | Windows zip, roughly 150 to 250 MB*; the driver adds a few MB through Maven |
| Memory | heap 256 to 512 MB, page cache 128 MB; whole process about 0.7 to 1 GB*, to be measured |

Steps: unzip outside the repository; in `conf/neo4j.conf` set `server.memory.heap.initial_size=256m`,
`server.memory.heap.max_size=512m`, `server.memory.pagecache.size=128m` and
`dbms.usage_report.enabled=false`; `bin\neo4j-admin dbms set-initial-password`; put it in
`.env`; start with `bin\neo4j console` only when wanted (no Windows service, so it uses no
memory otherwise). It listens on localhost by default. Neo4j Desktop is not needed.

Community Edition has one user database, so it holds only this projection.

## Alternatives

- **PostgreSQL only** (recursive queries): enough at this size and one thing less to run.
  Not chosen because the owner wants Neo4j and graph work is part of the CV aim
- **Apply each event to the graph as a change:** more to show, but ordering, repeats and
  lost updates all become real problems for a graph that can be rewritten in a moment
- **Spring Data Neo4j:** an object mapper for a handful of queries
- **Embedded Neo4j test harness:** no server, but a large GPL test dependency*, extra
  memory in every build (perhaps 0.5 to 1 GB*) and ties to Java and server versions
- **No fallback when Neo4j is off:** less code, but the feature disappears and the tests
  would need a separate fake anyway
- **A language model or embeddings to tag companies:** unproven links presented as facts

## Trade-offs

- Neo4j earns little at this size. The honest claim is a rebuildable graph projection with
  fallback and drift detection, not that a graph was the only way
- Paths are written twice (Cypher and Java). In return: fallback, tests without a server,
  and one implementation checks the other
- Suggestions are only as good as the tags, and with about 15 companies the lists are short
- Fund links from names miss funds that hold a theme without saying so, and may include
  funds whose name promises more than they hold
- Up to a few seconds pass between an action and a changed list

## Failure modes

| Failure | Result |
|---|---|
| Neo4j off, not installed or wrong password | Java paths, `method: SIMPLE`, status shown; not part of readiness; nothing `DEAD`, no alert |
| Neo4j slow | 2 s connect and 5 s query limits; after a failure, Java paths for 30 s before trying again |
| Neo4j behind (revision not yet synced) | Java paths, so a dismissed item never comes back |
| Killed during sync | the one transaction rolls back; the next tick redoes it |
| Graph edited or lost | drift check rewrites it |
| Event delivered twice or out of order | same result, see section 6 |
| Consumer fails | existing retries and dead delivery |
| Event from before a reset arrives after it | ignored: it occurred before `reset_at` |
| Tag or hint names a topic later removed from the file | ignored, and counted in the log |
| No interests yet | asks for a hint; no list is made up |
| Backfill of funds not loaded | companies only, and the page says why |

## Security

**Activity data** says what the owner is curious about, so it is treated like portfolio
data:

- Stays on this machine; never sent to a model; not logged; not in events or URLs
- The only text that can leave is a hint the owner sends with the button (section 5), in
  line with [ADR 0028](../adr/0028-only-confirmed-public-text-and-code-results-are-sent.md).
  The conditions of [the terms check](../research/ai-terms-and-models.md) apply
- "Erase everything learned" deletes activity (hints, saves, dismissals) and strengths,
  and the next sync removes the graph's interest links. Company tags stay. If Neo4j is off,
  its old links stay on disk until it next runs; its logs and old backups may keep copies
- Neo4j on localhost only, with a password; values are passed as query parameters, never
  built into Cypher

## Testing

**Choice: `mvn verify` needs no Neo4j server.** Everything except the Cypher is tested on
the Java paths, which are production code, not a mock.

Graph tests (same cases run against both path sources, sync, drift, outage) run only when
`NEO4J_TEST_URI` is set:

- in CI, in a separate job with a Neo4j service container on GitHub's machine. **No cost to
  the owner's memory**, and no Docker locally
- locally, by choice; they wipe the database, which the app then rebuilds, and need
  `-Dneo4j.test.wipe=true`. Memory: the server's 0.7 to 1 GB*

Also: hand-worked examples for strength, decay and match; each consumer delivered twice and
out of order; reset; word matching and model reply parsing with a scripted model; that no
activity appears in a log or event.

### Evaluation

There is one user, so no live metric means anything. These are produced by tests or a
script, on made-up data, and written to `docs/research/interest-evaluation.md`:

| Measure | How |
|---|---|
| Learning | Simulated owners with hidden tastes start from one vague hint and act, with noise, on what they see. Precision@10 after 0, 10, 25 and 50 actions, against "hint only" and random. Fixed seeds |
| Agreement | Neo4j and Java paths on several hundred generated graphs; target 0 differences |
| Recovery | Neo4j stopped mid-run and wiped: activity lost (target 0), time to match again |
| Speed | p95 suggestion time and rebuild time with 5,000 items |

No result is promised. The simulation shares the topic model with the ranker, so it shows
that learning works as designed, not that real people would like the list; any quoted
figure says "simulated".

## Rollout

Phase 6. Migrations only add. The graph is off until the owner installs Neo4j, so each task
leaves a working application. Paths as in RFC 0007, with the same test paths. Only one
`mvn verify` or site build runs at a time.

**Waves:** 6.1, 6.2, 6.3; then 6.4, 6.6; then 6.5; then 6.7; then 6.8, 6.9; then 6.10,
6.12; then 6.11; then 6.13.

| Task | Depends | Review | Owns | Acceptance criteria |
|---|---|---|---|---|
| 6.1 Neo4j check and install (no code) | approval, permission | light | `docs/research/neo4j-check.md` | every starred fact verified with source; installed; memory measured |
| 6.2 Contracts and shared files | approval | full | `interests/api`, package files of `interests`, `pom.xml`, `res/application.yml`, `.env.example`, `platform/db/ModuleSchemas`, `res/db/migration/interests/**`, test `architecture/**`, `com/archfixture/**`, test `support/**`, `web-ui/src/App.tsx`, `styles.css`, stub `ForYou.tsx` | contracts compile; rules and fixtures updated; `interests --> portfolio` refused; verify and site build pass |
| 6.3 Page design with owner | approval | owner | `docs/site-design.md` | screens of section 9 approved |
| 6.4 Topics, tags and hint matching | 6.2 | full (security) | `interests/internal/topics`, `res/interests/**` | topic file checked at startup; links of section 2; owner overrides; model reply parsing; exact text sent |
| 6.5 Activity and learning | 6.4 | full (recovery, privacy) | `interests/internal/activity`, `interests/internal/learn` | weights and decay hand-worked; repeats; reset; nothing personal in events or logs |
| 6.6 Shortlist event | 6.2 | light | `research/internal` (shortlist save only) | event written in the save's transaction, not otherwise |
| 6.7 Paths and ranking | 6.5 | full (ranking) | `interests/internal/suggest` | worked example; order, limits, reasons; all on Java paths |
| 6.8 Graph sync and CI job | 6.1, 6.7 | full (recovery) | `interests/internal/graph`, `.github/workflows/ci.yml` | sync, drift, outage and kill cases; same results as Java paths; verify passes with no server |
| 6.9 API | 6.7 | full (security) | `web/internal/interests` | requests of section 8 with 400, 401, 403, 404; shows `OFF` until 6.8 lands |
| 6.10 For you page | 6.3, 6.9 | light | `web-ui/src/ForYou.tsx`, `interestsApi.ts` | cards, reasons, learned view, reset; nothing calculated |
| 6.11 Signals on existing pages | 6.3, 6.9, 6.10 | light | `web-ui/src/CompanyPage.tsx`, `FundCard.tsx`, new `SaveButton.tsx` | opens and saves recorded; tags editable; a failed call never breaks the page |
| 6.12 Evaluation | 6.7, 6.8 | light | test `interestseval/**`, `scripts/evaluate-interests.ps1`, `docs/research/interest-evaluation.md` | the four measures, reproducible |
| 6.13 Owner acceptance | 6.10, 6.11, 6.12 | owner | none | company tags confirmed; a hint, then actions, visibly change the list; Neo4j stopped and the page still works |

Where two tasks of a wave need a shared file, 6.2 has it first; a later change to one is
queued. ADRs to record on approval: interests are a module of their own with Neo4j as a
rebuildable projection; Neo4j finds paths and Java ranks them; links between topics and
items come only from people, names and categories.

## Open questions

Decisions for the owner:

1. **May Neo4j Community be downloaded (roughly 150 to 250 MB, not verified) and installed?**
   It would use perhaps 1 GB of memory while running. *Recommendation: yes, and start it
   only when you want it.*
2. **Who says which company belongs to which topic?** *Recommendation: the app proposes a
   list with the reason for each, and you confirm or correct it.*
3. **Load more companies first?** With about 15, many topics will be empty. *Recommendation:
   build now with funds and what is loaded, and finish loading about 50 (task 3.13) before
   showing it to anyone.*
4. **May a hint be sent to NVIDIA?** *Recommendation: off; if you switch it on, only when
   you press the button.*
5. **May CI start a temporary Neo4j on GitHub to test the graph code?**
   *Recommendation: yes. It costs your laptop nothing.*
