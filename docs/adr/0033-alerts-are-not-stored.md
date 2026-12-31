# 0033. Alerts are not stored

Date: 2026-12-31. Status: accepted by the owner
([RFC 0007](../rfcs/0007-repair-ask-and-alerts.md)).

## Context
Stored alerts would give history and dismissing, at the cost of tables, a daily job and
clearing up.

## Decision
Alerts are worked out at each request from current data. One appears while its
condition is true. A part that cannot be checked is shown as not checked.

## Consequences
There is no history and no dismissing, and alerts exist only while the application
runs.
