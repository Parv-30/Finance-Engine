# 0028. Only confirmed public text and code results are sent to the model

Date: 2026-12-24. Status: accepted by the owner
([RFC 0006](../rfcs/0006-ai-filing-reader.md)).
[ADR 0031](0031-repair-sends-public-file-lines-without-a-preview.md) adds one exception.

## Context
What is sent to the model may be kept and used by the service.

## Decision
Two things can be sent: the text of pages the owner picks from one public report, and
what the code worked out about one company (figures, measures, scores and warnings).
The owner sees the text before sending, and the request must carry the hash of what was
shown. Portfolio, SIP and transaction data, rule sets, shortlists, whole documents,
file names and paths are never sent.

## Consequences
Two steps for each request. The service still learns which companies are researched.
The company-name check on report pages only guards against a private file left in the
inbox; the preview is the owner's chance to catch personal details.
