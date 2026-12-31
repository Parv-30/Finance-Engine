# 0031. Repair may send public file lines without a preview

Date: 2026-12-31. Status: accepted by the owner
([RFC 0007](../rfcs/0007-repair-ask-and-alerts.md)). Departs from
[ADR 0028](0028-only-confirmed-public-text-and-code-results-are-sent.md) for this one
case, and widens [ADR 0029](0029-research-may-use-ai.md).

## Context
Repair runs by itself when a step dies. Waiting for the owner to confirm the text
would delay the proposal, and the text is a public file.

## Decision
`marketdata` may use `ai`. For a changed NAV file it sends a fixed description of the
eight fields, the file's header line and its first three data rows, each cut to 500
characters, without showing them first. It sends no stored value. It sends nothing
unless the file looks like a delimited table. At most two calls are made for one
header. This applies only when AI is switched on.

## Consequences
The service may keep what is sent. `marketdata` holds which funds are followed, so the
repair code must go on sending only the file's lines.
