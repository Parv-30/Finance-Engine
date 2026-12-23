package com.financeengine.marketdata.api;

/** A fund scheme. The plan, option and ISIN are null when the publisher gives none. */
public record Scheme(int schemeCode, String name, String plan, String option, String isinGrowth) {
}
