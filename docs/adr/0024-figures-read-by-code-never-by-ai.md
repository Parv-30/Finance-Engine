# 0024. Figures are read by code, never by AI

Date: 2026-12-24. Status: accepted by the owner
([RFC 0006](../rfcs/0006-ai-filing-reader.md)).

## Context
The NVIDIA API is limited, and sending every report to it would copy them all to
another company. The design had assumed that AI would extract the figures.

## Decision
Figures come from XBRL, from a PDF read by our own code, or from a typed sheet. No
language model reads, corrects or fills in a figure. The model is used only to explain
and to pick out notes, and the application works fully with it off.

## Consequences
More code of our own, tuned layout by layout. Layouts the code does not know are read
partly or not at all, and some figures still have to be typed. Scanned pages are not
read.
