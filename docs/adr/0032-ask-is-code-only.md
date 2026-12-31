# 0032. Ask is code only

Date: 2026-12-31. Status: accepted by the owner
([RFC 0007](../rfcs/0007-repair-ask-and-alerts.md)).

## Context
A model would understand more phrasings and write better answers. It would also receive
the typed question, which may name the owner's money, and its words could not be fully
checked.

## Decision
Ask recognises names and topics from lists of words and reads the answer from the
modules' interfaces. It lives in `web`, which may not use `ai`, and it only reads. Every
line has a source. The question is not stored or logged.

## Consequences
Ask understands a limited set of questions and uses no model quota.
