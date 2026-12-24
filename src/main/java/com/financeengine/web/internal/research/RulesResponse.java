package com.financeengine.web.internal.research;

import com.financeengine.filings.api.Industry;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.ScreenRules;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/** Rules in the shape a request gives them. */
record RulesResponse(Set<Industry> industries, Map<Component, String> minimumScores,
        Set<CompanyWarning> excludedWarnings, boolean excludeStale) {

    static RulesResponse of(ScreenRules rules) {
        Map<Component, String> minimums = new EnumMap<>(Component.class);
        rules.minimumScores()
                .forEach((component, score) -> minimums.put(component, score.toPlainString()));
        return new RulesResponse(rules.industries(), minimums, rules.excludedWarnings(),
                rules.excludeStale());
    }
}
