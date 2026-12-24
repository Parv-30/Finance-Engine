package com.financeengine.web.internal.research;

import com.financeengine.research.api.RuleSet;
import java.time.Instant;
import java.util.UUID;

record RuleSetResponse(UUID id, String name, RulesResponse rules, Instant createdAt) {

    static RuleSetResponse of(RuleSet rules) {
        return new RuleSetResponse(rules.id(), rules.name(), RulesResponse.of(rules.rules()),
                rules.createdAt());
    }
}
