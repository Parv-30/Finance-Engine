# 0029. `research` may use `ai`

Date: 2026-12-24. Status: accepted by the owner
([RFC 0006](../rfcs/0006-ai-filing-reader.md)).
[ADR 0031](0031-repair-sends-public-file-lines-without-a-preview.md) lets `marketdata`
use `ai` too.

## Context
An explanation is built from scores that `research` works out. The alternative, `web`
passing facts to `filings`, would open a route from portfolio data to the model,
because `web` reads both.

## Decision
`ai` may be used by `filings` and `research` only. Neither depends on `portfolio`, and
`web` does not use `ai`.

## Consequences
One more module dependency, enforced by the architecture test.
