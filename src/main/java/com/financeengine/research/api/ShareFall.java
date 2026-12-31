package com.financeengine.research.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Both closes are adjusted ones, so that a split is not read as a fall.
 *
 * @param percent how far {@code latestClose} is below {@code highestClose}, as a positive number
 */
public record ShareFall(UUID companyId, String companyName, BigDecimal highestClose,
        LocalDate highestDate, BigDecimal latestClose, LocalDate latestDate, BigDecimal percent) {
}
