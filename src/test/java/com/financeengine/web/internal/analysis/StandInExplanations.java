package com.financeengine.web.internal.analysis;

import com.financeengine.research.api.AnalysisState;
import com.financeengine.research.api.Explanation;
import com.financeengine.research.api.ExplanationPreview;
import com.financeengine.research.api.Explanations;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Remembers what it was asked, and answers with made-up results. */
class StandInExplanations implements Explanations {

    static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID RUN = UUID.fromString("00000000-0000-0000-0000-000000000002");
    static final String HASH = "ab".repeat(32);

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;
    boolean missing;
    AnalysisState state = new AnalysisState(true, "made-up-model", 3, 100, null);

    @Override
    public AnalysisState modelState() {
        return state;
    }

    @Override
    public Optional<ExplanationPreview> preview(UUID companyId) {
        take(companyId);
        return found(new ExplanationPreview("Explain.", "Company: Alpha\n", HASH));
    }

    @Override
    public Optional<UUID> request(UUID companyId, String contentHash) {
        take(companyId, contentHash);
        return found(RUN);
    }

    @Override
    public Optional<Explanation> latest(UUID companyId) {
        take(companyId);
        return found(new Explanation(companyId, LocalDate.of(2026, 6, 30), "Plain words.",
                "made-up-model", Instant.parse("2026-06-30T10:15:30Z"), true));
    }

    private <T> Optional<T> found(T value) {
        return missing ? Optional.empty() : Optional.of(value);
    }

    private void take(Object... values) {
        if (failure != null) {
            throw failure;
        }
        received.addAll(List.of(values));
    }
}
