# 0030. A repair is data, checked by code and approved by the owner

Date: 2026-12-31. Status: accepted by the owner
([RFC 0007](../rfcs/0007-repair-ask-and-alerts.md)).

## Context
A change in the NAV file's layout stops collection. A model that wrote code could fix
more faults, but the fix would need a build and a restart and could not be proven safe
by a few checks. A wrong fix could store wrong prices.

## Decision
A repair changes no code. It is either one automatic retry of a failed download, or a
reading profile: a separator, a date format and the column of each of eight fields.
Code tests a profile against stored data, with thresholds that are constants. A profile
is applied only when the owner approves it. Only NAV collection is repaired.

## Consequences
Few kinds of fault can be fixed. The rest are only reported. An approved profile cannot
be removed from the application.
