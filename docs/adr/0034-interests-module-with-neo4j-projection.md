# 0034. Interests are a module of their own, with Neo4j as a rebuildable projection

Date: 2027-01-01. Status: accepted by the owner
([RFC 0008](../rfcs/0008-recommendations.md)).

## Context
Suggestions that match the owner's interests need their own data (topics, company tags,
activity, learned strengths) and a graph. The owner chose Neo4j, installed without Docker,
on a machine short of memory.

## Decision
A new module `interests` with its own schema. It may use `engine`, `marketdata`,
`filings`, `research` and `ai`, not `portfolio`; only `web` uses it. PostgreSQL holds the
truth. Neo4j holds a copy that a sync loop rewrites as a whole when it differs, and only
`interests.internal.graph` uses its driver. Without Neo4j the same paths are found in
Java. Event consumers write to PostgreSQL only.

## Consequences
The graph can be deleted at any time, and the application works with Neo4j off or not
installed. The paths are written twice, in Cypher and in Java. A change reaches the graph
a few seconds late, and a newly added company or fund up to 10 minutes late. At this size
the graph earns little: at 5,000 made-up items it is slower than Java
([evaluation](../research/interest-evaluation.md)).
