package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** @param percent how far {@code latestNav} is below {@code highestNav}, as a positive number */
public record FundFall(int schemeCode, String fundName, BigDecimal highestNav, LocalDate highestDate,
        BigDecimal latestNav, LocalDate latestDate, BigDecimal percent) {
}
