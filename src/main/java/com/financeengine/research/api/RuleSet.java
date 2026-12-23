package com.financeengine.research.api;

import java.time.Instant;
import java.util.UUID;

public record RuleSet(UUID id, String name, ScreenRules rules, Instant createdAt) {
}
