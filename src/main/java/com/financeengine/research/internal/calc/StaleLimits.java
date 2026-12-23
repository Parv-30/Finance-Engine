package com.financeengine.research.internal.calc;

/** How old figures and prices may be before they are marked stale. */
public record StaleLimits(int figureMonths, int priceDays) {
}
