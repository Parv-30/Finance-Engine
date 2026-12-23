package com.financeengine.research.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record ShortlistSummary(UUID id, String name, LocalDate asOf, String scorecardVersion,
        Instant createdAt) {
}
