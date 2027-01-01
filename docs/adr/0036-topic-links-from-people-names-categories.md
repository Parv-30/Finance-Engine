# 0036. Links between topics and items come only from people, names and categories

Date: 2027-01-01. Status: accepted by the owner
([RFC 0008](../rfcs/0008-recommendations.md)).

## Context
Nothing stored says which topic a company belongs to, and there is no fund holdings
data.

## Decision
A company has a topic only if a row of the seed file (with its basis) or the owner says
so. A fund has one only by whole words of its name or by its category line. Nothing is
guessed, with or without AI, and each suggestion says which link it used.

## Consequences
A company without a tag is never suggested, and the page says how many there are. Funds
that hold a theme without saying so are missed, and a name may promise more than the fund
holds.
