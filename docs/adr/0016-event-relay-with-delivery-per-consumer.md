# 0016: The event relay keeps one delivery per consumer

Status: accepted with RFC 0003, 2026-12-23

**Decision:** a relay inside the application turns each outbox event into one
`event_delivery` row for each consumer, and calls the handler in the transaction that
marks the row done. Retries and dead-lettering are per delivery. No broker.
**Why:** one failing consumer does not delay the others, and database effects happen
once. This settles the question left open by RFC 0001.
**Trade-off:** handlers must be short, and share the one database.
