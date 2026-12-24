package com.financeengine.web.internal.analysis;

import com.financeengine.research.api.Explanation;
import java.time.Instant;
import java.time.LocalDate;

record ExplanationResponse(LocalDate asOf, String text, String model, Instant createdAt,
        boolean outOfDate) {

    static ExplanationResponse of(Explanation explanation) {
        return new ExplanationResponse(explanation.asOf(), explanation.text(), explanation.model(),
                explanation.createdAt(), explanation.outOfDate());
    }
}
