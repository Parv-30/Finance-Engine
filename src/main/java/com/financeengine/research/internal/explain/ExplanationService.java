package com.financeengine.research.internal.explain;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelState;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.research.api.AnalysisState;
import com.financeengine.research.api.Explanation;
import com.financeengine.research.api.ExplanationChangedException;
import com.financeengine.research.api.ExplanationPreview;
import com.financeengine.research.api.ExplanationUnavailableException;
import com.financeengine.research.api.Explanations;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

class ExplanationService implements Explanations {

    // "today" for the owner and the filings, which are Indian
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private final CompanyReport report;
    private final ExplanationStore store;
    private final LanguageModel model;
    private final WorkflowLauncher launcher;
    private final EngineRuns runs;
    private final Clock clock;

    ExplanationService(CompanyReport report, ExplanationStore store, LanguageModel model,
            WorkflowLauncher launcher, EngineRuns runs, Clock clock) {
        this.report = report;
        this.store = store;
        this.model = model;
        this.launcher = launcher;
        this.runs = runs;
        this.clock = clock;
    }

    @Override
    public AnalysisState modelState() {
        ModelState state = model.state();
        return new AnalysisState(state.configured(), state.model(), state.callsToday(),
                state.dailyLimit(), state.pausedUntil());
    }

    @Override
    public Optional<ExplanationPreview> preview(UUID companyId) {
        return report.of(companyId, today())
                .map(facts -> new ExplanationPreview(ExplainWorkflow.INSTRUCTIONS, facts.text(),
                        facts.contentHash(ExplainWorkflow.INSTRUCTIONS)));
    }

    @Override
    public Optional<UUID> request(UUID companyId, String contentHash) {
        LocalDate today = today();
        Optional<FactsText> facts = report.of(companyId, today);
        if (facts.isEmpty()) {
            return Optional.empty();
        }
        String hash = facts.get().contentHash(ExplainWorkflow.INSTRUCTIONS);
        if (!hash.equals(contentHash)) {
            throw new ExplanationChangedException();
        }
        if (!model.state().configured()) {
            throw new ExplanationUnavailableException("The model is off or not set up");
        }
        return Optional.of(start(companyId, today, hash, facts.get().hash()));
    }

    /**
     * One run for one text, so pressing twice asks once. A failed one is tried again; a rejected
     * reply was discarded, so the model is then asked afresh.
     */
    private UUID start(UUID companyId, LocalDate asOf, String hash, String factsHash) {
        UUID runId = launcher.start(ExplainWorkflow.NAME, runKey(companyId, hash, factsHash),
                ExplainWorkflow.input(companyId, asOf, hash));
        boolean failed = runs.run(runId)
                .filter(found -> found.run().status() == RunStatus.FAILED).isPresent();
        if (failed) {
            runs.retry(runId);
        }
        return runId;
    }

    /**
     * Figures can return to an earlier state after another explanation replaced theirs. The
     * finished run for that state would write nothing, so the key names the newest explanation
     * of other figures, which also stays the same once this run's own is stored.
     */
    private String runKey(UUID companyId, String hash, String factsHash) {
        String key = companyId + ":" + hash + ":" + ExplainWorkflow.PROMPT_VERSION;
        return store.newestForOtherFacts(companyId, factsHash)
                .map(replacedAt -> key + ":" + replacedAt)
                .orElse(key);
    }

    @Override
    public Optional<Explanation> latest(UUID companyId) {
        return store.latest(companyId).map(stored -> {
            Explanation kept = stored.explanation();
            return new Explanation(kept.companyId(), kept.asOf(), kept.text(), kept.model(),
                    kept.createdAt(), outOfDate(companyId, stored.factsHash()));
        });
    }

    private boolean outOfDate(UUID companyId, String factsHash) {
        try {
            return report.of(companyId, today())
                    .filter(facts -> facts.hash().equals(factsHash)).isEmpty();
        } catch (ExplanationUnavailableException e) {
            return true;
        }
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZONE);
    }
}
