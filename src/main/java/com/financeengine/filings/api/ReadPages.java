package com.financeengine.filings.api;

import java.util.List;

/** Page numbers of a PDF, from 1, by the statement printed on them. */
public record ReadPages(List<Integer> balanceSheet, List<Integer> profitAndLoss) {
}
