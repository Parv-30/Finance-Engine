# 0025. Automatic acceptance needs independent evidence, after measurement

Date: 2026-12-24. Status: accepted by the owner
([RFC 0006](../rfcs/0006-ai-filing-reader.md)).

## Context
Approving every reading by hand is too much work. A statement that only passes its own
sums can still be wrong: the previous year's column also adds up.

## Decision
A statement read from a PDF is accepted without the owner only if the whole statement
meets the conditions of RFC 0006, including agreement with evidence from outside the
page and no disagreement anywhere. It applies only to the reader version named in
`finance.filings.auto-accept-reader-version`, which is empty by default. The owner sets
it only after seeing that version's measured results.

## Consequences
Many statements are held, above all first reports. Any change to the reading rules or
label list gives a new version and stops automatic acceptance until it is measured
again. A wrong figure is unlikely, not impossible. No version has been measured, so the
switch is off.
