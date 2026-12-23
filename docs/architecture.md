# Architecture

Planned design. Updated after each phase to match the code.

```mermaid
flowchart LR
  web --> engine
  web --> marketdata
  web --> filings
  web --> research
  web --> portfolio
  marketdata --> engine
  filings --> engine
  research --> engine
  portfolio --> engine
  ai --> engine
  filings --> ai
  research --> marketdata
  research --> filings
  portfolio --> marketdata
```

`A --> B` means code in A depends on B's `api` package. `engine` depends on no
module. Modules register workflow steps as beans with `engine.api`, and at run time
the engine calls those handlers through its own interface (ADR 0005). The shared
`platform` package (clock, security, trace IDs, migrations) is not a module and is
left out of the diagram.

| Module | Owns |
|---|---|
| engine | Workflows, job queue, run history, outbox |
| marketdata | Share prices, fund NAVs and holdings |
| filings | Documents and extracted figures |
| research | Scores and shortlists |
| portfolio | SIPs and holdings |
| ai | Model calls, rate limit, repair proposals |
| web | API and React site, no data |

One application and one PostgreSQL database, with a schema per module (all but
`web`). The database is `finance_engine` on the PostgreSQL 17 server installed on
the machine; tests use `finance_engine_test` (ADR 0009). Engine and event contracts are outlined in
[RFC 0001](rfcs/0001-skeleton-and-engine-contracts.md); APIs are defined per phase
in RFCs before implementation.
