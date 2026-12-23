package com.financeengine.marketdata.api;

import java.time.LocalDate;

/** A range of dates, both included, for which prices are stored. */
public record LoadedRange(LocalDate from, LocalDate through) {
}
