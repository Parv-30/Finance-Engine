# Finance Engine: design

Status: approved in brainstorming, 2026-12-23

## Goal
Get facts about Indian companies, mutual funds and the owner's SIPs quickly, keep
them current, shortlist candidates by the owner's rules, and show graphs.
Second goal: a backend project that demonstrates a self-built engine with real AI use.

## Non-goals
Trading or placing orders, predicting returns, advice to other people (regulated
by SEBI), multiple users, microservices, training a model, drag-and-drop editor,
creating workflows from plain English (possible later).

## Flow
`Scheduler → Collectors → AI reader → Checks → Database → Dashboard, Ask, Alerts`

## Features
- **Stocks:** balance sheet, profit, cash flow, debt, multi-year trends, warning signs
- **Funds:** returns against benchmark, risk, expense ratio, holdings, manager changes
- **SIPs:** amount invested, current value, XIRR, overlap between funds
- **Shortlist:** filter → score (code) → AI reads filings of top names → show
  why listed, what could go wrong, graphs, data age → save to track later.
  Banks and lenders have their own scorecard; funds are compared within category
- **Strategy checks:** emergency money, goals, asset mix, rebalancing drift,
  tax holding periods. Thresholds and tax rates are settings, to be verified
- **Ask:** plain-English questions answered with source links
- **Pages:** Home, Shortlist, Company/Fund, Ask, Engine (runs, failures, repairs)
- **Graphs:** price and NAV history, revenue, profit, debt and cash flow trends,
  fund against benchmark, SIP value against amount invested

## Engine
Own code on PostgreSQL: scheduler, job queue, workers, saved step state, retries
with backoff, timeouts, workflow versioning, dead-letter queue. No compensation
(undo) logic: the workflows mainly read and store data (owner decision, 2026-12-23).

**AI repair:** a step fails → the AI gets the error, input and history → proposes
a patch → the engine replays it on saved input → checks must pass. Low-risk
patches go live, others wait for the owner. Failed runs resume from that step.
What the AI may change is defined in the phase 5 RFC.

## Running it
On the owner's laptop, using the installed PostgreSQL 17. Docker is not required;
packaging in containers is deferred (ADR 0009).

## Failure handling
Every step is safe to run twice. Bad data is held for review. A model or site
outage delays work and never corrupts stored data.

## Testing
Hand-worked examples for calculations. Engine tests kill a worker mid-run.
AI reader accuracy is measured by comparing PDF extraction with XBRL figures for
the same company and period.

## Data sources
Unverified until used. Check licences and site terms first.

| Data | Source |
|---|---|
| Fund NAVs | AMFI files, or mfnav.in |
| Fund holdings, expense ratios | Fund-house disclosures; github.com/pipansarkar/mf-portfolio-data |
| Prices | NSE bhavcopy (not adjusted for splits and bonuses) |
| Initial company statements | Kaggle: sameerprogrammer/detailed-financial-data-of-4456-nse-and-bse-company (about 2023) |
| New filings | NSE and BSE XBRL and PDFs (no official scraping permission found) |

## AI
NVIDIA API behind one interface. Third-party guides report about 40 requests a
minute and trial terms that exclude production use; confirm on build.nvidia.com.
The key is `NVIDIA_API_KEY` in `.env`.

## Risks
- Exchanges may block or forbid automated downloads
- Extraction accuracy from scanned or unusual PDFs
- Scoring backtests are unfair without point-in-time data, so saved shortlists
  are the trustworthy record
- Scope: each phase must end usable
