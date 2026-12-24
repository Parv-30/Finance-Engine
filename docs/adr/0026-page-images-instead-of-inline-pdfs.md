# 0026. Page images instead of inline PDFs

Date: 2026-12-24. Status: accepted by the owner
([RFC 0006](../rfcs/0006-ai-filing-reader.md)).

## Context
Review needs the printed page beside each figure. A stored PDF is untrusted input, and
showing it inside the site would run it in the browser's viewer on the site's address.

## Decision
The application draws one page as a PNG, within limits of size and time. The PDF itself
is only downloaded, never shown inline.

## Consequences
No searching or selecting text on the page. Drawing takes memory, so one page is drawn
at a time.
