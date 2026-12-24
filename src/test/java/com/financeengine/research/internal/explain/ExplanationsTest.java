package com.financeengine.research.internal.explain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelReply;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelState;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.RunDetail;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.RunSummary;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowSummary;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.research.api.AnalysisState;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.Explanation;
import com.financeengine.research.api.ExplanationChangedException;
import com.financeengine.research.api.ExplanationPreview;
import com.financeengine.research.api.ExplanationUnavailableException;
import com.financeengine.research.api.FiguresBasis;
import com.financeengine.research.api.MetricValue;
import com.financeengine.research.api.PricePoint;
import com.financeengine.research.api.ScoreMetric;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.FigureItem;
import com.financeengine.research.internal.screen.CompanyFacts;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExplanationsTest {

    private static final LocalDate YEAR = LocalDate.of(2026, 3, 31);

    private final Company company = new Company(UUID.randomUUID(), "Alpha", Industry.GENERAL,
            ListingStatus.LISTED, List.of("XX0000000001"));
    private final UUID statement = UUID.randomUUID();
    private String revenue = "13310000000";
    private boolean hasStatements = true;

    private final List<ModelRequest> asked = new ArrayList<>();
    private final List<ModelRequest> discarded = new ArrayList<>();
    private RuntimeException modelFailure;
    private boolean configured = true;
    private String reply = "{\"paragraphs\":[\"Revenue was 1,331 crore.\"]}";

    private final List<Explanation> stored = new ArrayList<>();
    private final List<String> hashes = new ArrayList<>();
    private final List<String> launched = new ArrayList<>();
    private final List<String> keys = new ArrayList<>();
    private final List<UUID> retried = new ArrayList<>();
    private final UUID runId = UUID.randomUUID();
    private RunStatus runStatus = RunStatus.RUNNING;

    private final Clock clock =
            Clock.fixed(Instant.parse("2026-06-30T10:00:00Z"), ZoneOffset.UTC);

    private final Companies companies = new Companies() {
        @Override
        public List<Company> all() {
            return List.of(company);
        }

        @Override
        public Optional<Company> company(UUID id) {
            return Optional.of(company).filter(found -> found.id().equals(id));
        }
    };

    private CompanyScore score() {
        return new CompanyScore(Industry.GENERAL,
                hasStatements ? Optional.of(FiguresBasis.STANDALONE) : Optional.empty(),
                hasStatements ? Optional.of(YEAR) : Optional.empty(),
                hasStatements ? List.of(statement) : List.of(),
                Optional.of(new PricePoint(LocalDate.of(2026, 6, 29), new BigDecimal("345.60"))),
                List.of(new MetricValue(ScoreMetric.ROE, Optional.of(new BigDecimal("20.00")),
                                Optional.of(new BigDecimal("75.00"))),
                        new MetricValue(ScoreMetric.ROCE, Optional.empty(), Optional.empty())),
                Map.of(Component.QUALITY, new BigDecimal("75.00")), Optional.empty(), 1, 2,
                Set.of(CompanyWarning.HIGH_DEBT), false, false, false, Optional.empty());
    }

    private CompanyFacts.Facts facts() {
        CompanyFacts.StatementFigures used = new CompanyFacts.StatementFigures(statement, YEAR,
                new AnnualFigures(YEAR, Optional.empty(), Map.of(
                        FigureItem.REVENUE, new BigDecimal(revenue),
                        FigureItem.EPS_BASIC, new BigDecimal("17.28"))));
        CompanyFacts.StatementFigures unused = new CompanyFacts.StatementFigures(UUID.randomUUID(),
                YEAR, new AnnualFigures(YEAR, Optional.empty(),
                        Map.of(FigureItem.REVENUE, new BigDecimal("99990000000"))));
        return new CompanyFacts.Facts(List.of(unused), List.of(used), Optional.empty(), false,
                false);
    }

    private final LanguageModel model = new LanguageModel() {
        @Override
        public ModelReply ask(ModelRequest request) {
            asked.add(request);
            if (modelFailure != null) {
                throw modelFailure;
            }
            return new ModelReply(reply, "made-up-model", false);
        }

        @Override
        public void discard(ModelRequest request) {
            discarded.add(request);
        }

        @Override
        public ModelState state() {
            return new ModelState(configured, "made-up-model", 0, 100, null);
        }
    };

    private final ExplanationStore store = new ExplanationStore() {
        @Override
        public void save(Explanation explanation, String factsHash, String promptVersion) {
            stored.add(explanation);
            hashes.add(factsHash);
        }

        @Override
        public Optional<Stored> latest(UUID companyId) {
            return stored.isEmpty() ? Optional.empty()
                    : Optional.of(new Stored(stored.getLast(), hashes.getLast()));
        }

        @Override
        public Optional<Instant> newestForOtherFacts(UUID companyId, String factsHash) {
            for (int at = stored.size() - 1; at >= 0; at--) {
                if (!hashes.get(at).equals(factsHash)) {
                    return Optional.of(stored.get(at).createdAt());
                }
            }
            return Optional.empty();
        }
    };

    private final EngineRuns runs = new EngineRuns() {
        @Override
        public List<WorkflowSummary> workflows() {
            return List.of();
        }

        @Override
        public List<RunSummary> runs(RunQuery query) {
            return List.of();
        }

        @Override
        public Optional<RunDetail> run(UUID id) {
            return Optional.of(new RunDetail(new RunSummary(id, ExplainWorkflow.NAME, 1, "key",
                    runStatus, "trace", clock.instant(), null), List.of()));
        }

        @Override
        public void retry(UUID id) {
            retried.add(id);
        }
    };

    private final CompanyReport report = new CompanyReport(companies,
            (id, asOf) -> Optional.of(score()), (asked, asOf) -> facts());

    private final ExplanationService service = new ExplanationService(report, store, model,
            (name, key, input) -> {
                keys.add(key);
                launched.add(input);
                return runId;
            }, runs, clock);

    private final ExplainWorkflow workflow = new ExplainWorkflow(report, store, model, clock);

    private StepResult runStep() {
        ExplanationPreview preview = service.preview(company.id()).orElseThrow();
        service.request(company.id(), preview.contentHash());
        return step(launched.getLast());
    }

    private StepResult step(String input) {
        WorkflowDefinition definition = workflow.definition();
        try {
            return definition.steps().getFirst().handler()
                    .execute(new StepContext(runId, "explain", 1, "key", input));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void thePreviewHoldsTheListedFactsAndNothingElse() {
        String text = service.preview(company.id()).orElseThrow().text();

        assertThat(text).isEqualTo("""
                Company: Alpha
                Industry: general
                Money is in crore rupees. Scores run from 0 to 100.
                Figures basis: standalone

                Annual statement for the year ended 31 March 2026
                revenue: 1331.00 crore rupees
                basic earnings per share: 17.28 rupees

                Metrics
                return on equity: value 20.00 percent, score 75.00
                return on capital employed: unknown

                Component scores
                quality: 75.00
                growth: unknown
                risk: unknown
                valuation: unknown
                overall: unknown

                Warnings
                high debt
                """);
    }

    @Test
    void exactlyThePreviewedTextIsSent() {
        ExplanationPreview preview = service.preview(company.id()).orElseThrow();

        runStep().writes().run();

        assertThat(asked).hasSize(1);
        ModelRequest request = asked.getFirst();
        assertThat(request.untrustedText()).isEqualTo(preview.text());
        assertThat(request.purpose()).isEqualTo("explanation");
        assertThat(request.instructions()).doesNotContainPattern("[0-9]");
        assertThat(launched.getFirst()).doesNotContain("Alpha", "1331");
    }

    @Test
    void thePreviewShowsTheInstructionsThatGoWithTheData() {
        String instructions = service.preview(company.id()).orElseThrow().instructions();

        runStep();

        assertThat(asked.getFirst().instructions()).isEqualTo(instructions);
    }

    @Test
    void theConfirmedHashCoversTheInstructionsAsWellAsTheData() throws Exception {
        ExplanationPreview preview = service.preview(company.id()).orElseThrow();

        String both = preview.instructions() + '\0' + preview.text();

        assertThat(preview.contentHash()).isEqualTo(HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(both.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void theModelStateIsPassedOnForThoseWhoMayNotUseTheModel() {
        configured = false;

        assertThat(service.modelState())
                .isEqualTo(new AnalysisState(false, "made-up-model", 0, 100, null));
    }

    @Test
    void theWorkflowIsOneStepWithoutScheduleOrRepair() {
        WorkflowDefinition definition = workflow.definition();

        assertThat(definition.name()).isEqualTo("research.explain");
        assertThat(definition.version()).isEqualTo(1);
        assertThat(definition.steps()).hasSize(1);
        assertThat(definition.schedule()).isEmpty();
        assertThat(definition.aiRepairAllowed()).isFalse();
    }

    @Test
    void aCheckedReplyIsStoredOnlyByTheStepsWrites() {
        StepResult result = runStep();
        assertThat(stored).isEmpty();

        result.writes().run();

        assertThat(discarded).isEmpty();
        Explanation explanation = service.latest(company.id()).orElseThrow();
        assertThat(explanation.text()).isEqualTo("Revenue was 1,331 crore.");
        assertThat(explanation.model()).isEqualTo("made-up-model");
        assertThat(explanation.asOf()).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(explanation.outOfDate()).isFalse();
    }

    @Test
    void anExplanationIsOutOfDateWhenItsFiguresChange() {
        runStep().writes().run();

        revenue = "14000000000";
        assertThat(service.latest(company.id()).orElseThrow().outOfDate()).isTrue();
        hasStatements = false;
        assertThat(service.latest(company.id()).orElseThrow().outOfDate()).isTrue();
    }

    @Test
    void asksForOneObjectThatExplainsRatherThanLists() {
        assertThat(ExplainWorkflow.PROMPT_VERSION).isEqualTo("2");
        assertThat(ExplainWorkflow.INSTRUCTIONS).contains("exactly one JSON object")
                .contains("write no amount of money, no year and no yearly figure")
                .contains("Never call the company or its shares safe");
    }

    @Test
    void aReplyWithANumberNotSentIsRejectedAndNothingStored() {
        reply = "{\"paragraphs\":[\"Revenue was 9,999 crore.\"]}";

        assertThatThrownBy(this::runStep).isInstanceOf(PermanentStepException.class)
                .hasMessageStartingWith("The reply failed the checks: ");
        assertThat(stored).isEmpty();
        // so that asking again asks the model again
        assertThat(discarded).containsExactlyElementsOf(asked);
    }

    @Test
    void figuresChangedSinceTheOwnerConfirmedAreNotSent() {
        ExplanationPreview preview = service.preview(company.id()).orElseThrow();
        service.request(company.id(), preview.contentHash());
        revenue = "14000000000";

        assertThatThrownBy(() -> step(launched.getLast()))
                .isInstanceOf(PermanentStepException.class);
        assertThatThrownBy(() -> service.request(company.id(), preview.contentHash()))
                .isInstanceOf(ExplanationChangedException.class);
        assertThat(asked).isEmpty();
    }

    @Test
    void nothingIsStartedWithTheModelOffOrNothingToExplain() {
        String hash = service.preview(company.id()).orElseThrow().contentHash();
        configured = false;
        assertThatThrownBy(() -> service.request(company.id(), hash))
                .isInstanceOf(ExplanationUnavailableException.class);
        configured = true;
        hasStatements = false;
        assertThatThrownBy(() -> service.preview(company.id()))
                .isInstanceOf(ExplanationUnavailableException.class);
        assertThat(launched).isEmpty();
    }

    @Test
    void anUnknownCompanyIsEmpty() {
        UUID other = UUID.randomUUID();

        assertThat(service.preview(other)).isEmpty();
        assertThat(service.request(other, "x")).isEmpty();
        assertThat(service.latest(other)).isEmpty();
    }

    @Test
    void askingAgainAfterAFailedRunRetriesIt() {
        String hash = service.preview(company.id()).orElseThrow().contentHash();

        assertThat(service.request(company.id(), hash)).contains(runId);
        assertThat(retried).isEmpty();
        runStatus = RunStatus.FAILED;
        assertThat(service.request(company.id(), hash)).contains(runId);
        assertThat(retried).containsExactly(runId);
    }

    @Test
    void figuresThatGoBackToAnEarlierStateStartANewRun() {
        runStep().writes().run();
        revenue = "14000000000";
        reply = "{\"paragraphs\":[\"Revenue was 1,400 crore.\"]}";
        runStep().writes().run();
        revenue = "13310000000";
        String hash = service.preview(company.id()).orElseThrow().contentHash();

        service.request(company.id(), hash);
        service.request(company.id(), hash);

        assertThat(keys.get(2)).isNotIn(keys.get(0), keys.get(1));
        // pressing twice still asks once
        assertThat(keys.get(3)).isEqualTo(keys.get(2));
    }

    @Test
    void theKeyOfARunStaysTheSameOnceItsExplanationIsStored() {
        runStep().writes().run();
        revenue = "14000000000";
        reply = "{\"paragraphs\":[\"Revenue was 1,400 crore.\"]}";
        runStep().writes().run();
        revenue = "13310000000";
        reply = "{\"paragraphs\":[\"Revenue was 1,331 crore.\"]}";
        runStep().writes().run();

        service.request(company.id(), service.preview(company.id()).orElseThrow().contentHash());

        assertThat(keys.getLast()).isEqualTo(keys.get(2));
    }

    @Test
    void aLimitDefersTheStepAndAFailureUsesAnAttempt() {
        modelFailure = new ModelUnavailableException("limit", Duration.ofMinutes(2));
        assertThatThrownBy(this::runStep).isInstanceOfSatisfying(StepDeferredException.class,
                deferred -> assertThat(deferred.delay()).isEqualTo(Duration.ofMinutes(2)));

        modelFailure = new ModelUnavailableException("timeout", Duration.ZERO);
        assertThatThrownBy(this::runStep).isSameAs(modelFailure);
        assertThat(workflow.definition().steps().getFirst().retry().maxAttempts()).isEqualTo(3);

        modelFailure = new ModelRejectedException("refused");
        assertThatThrownBy(this::runStep).isInstanceOf(PermanentStepException.class);
        modelFailure = new ModelNotConfiguredException("off");
        assertThatThrownBy(this::runStep).isInstanceOf(PermanentStepException.class);
    }
}
