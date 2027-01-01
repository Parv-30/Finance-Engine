# 0035. Neo4j finds paths and Java ranks them

Date: 2027-01-01. Status: accepted by the owner
([RFC 0008](../rfcs/0008-recommendations.md)).

## Context
A suggestion needs the links between the owner's topics and a company or fund, and a
worth for each. The list must be the same with and without Neo4j.

## Decision
Neo4j only answers which paths exist. Java works out what each is worth, in `BigDecimal`,
from the strengths in PostgreSQL, and orders, limits and words the result. The weight
stored in the graph is for looking at it and is not read.

## Consequences
Both path sources feed one ranker, so they can be compared: no difference was found on
500 generated graphs ([evaluation](../research/interest-evaluation.md)). Graph
algorithms are not used.
