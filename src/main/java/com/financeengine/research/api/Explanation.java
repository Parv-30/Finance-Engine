package com.financeengine.research.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Written by AI: plain text, to be shown as such beside the figures. Code checks its numbers, not
 * whether its words are right. No score, warning or screen reads it.
 *
 * @param outOfDate the company's figures are no longer the ones it was written from
 */
public record Explanation(UUID companyId, LocalDate asOf, String text, String model,
        Instant createdAt, boolean outOfDate) {
}
