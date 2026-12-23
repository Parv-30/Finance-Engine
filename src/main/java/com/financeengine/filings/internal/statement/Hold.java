package com.financeengine.filings.internal.statement;

/** Why a statement is held for review. */
public record Hold(Check check, String reason) {
}
