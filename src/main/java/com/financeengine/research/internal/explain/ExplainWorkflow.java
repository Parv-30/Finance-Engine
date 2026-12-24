package com.financeengine.research.internal.explain;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelReply;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.research.api.Explanation;
import com.financeengine.research.api.ExplanationUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** Asks the model once about the confirmed text, and keeps the reply only if it passes. */
class ExplainWorkflow {

    static final String NAME = "research.explain";
    static final String PROMPT_VERSION = "2";

    // No digits here: a number in a reply must come from the data.
    static final String INSTRUCTIONS = """
            Explain in plain words, for one private reader, what the scores and warnings about \
            this company mean. The reader already sees every figure, so do not repeat them: write \
            no amount of money, no year and no yearly figure. Write short paragraphs, one each \
            for quality, growth and risk, and one for what is unknown or warned about. Say what \
            the measures of each look at, which of their scores are high and which low, and what \
            that says about the company as it was. A higher score is better, and a higher risk \
            score means safer. An unknown score cannot be judged. Give no opinion, forecast, \
            advice or action. Never call the company or its shares safe, cheap, strong to buy or a \
            good investment. The only numbers you may write are the quality, growth and risk \
            scores, copied exactly from the data, each once and as the last words of its own \
            sentence, in this form: The quality score is N. Give no score of a single measure, \
            only say whether it is high or low. Write no other number, none in words, and do not use the words one, half, double, quarter, basis, \
            times, percent, crore or rupees. Use no lists, links, markup, brackets or dashes \
            between words, and end every paragraph with a full stop. Your whole answer is exactly \
            one JSON object, with nothing before or after it and never a second object. All \
            paragraphs, at most five, go in its single list: \
            {"paragraphs": ["first paragraph", "second paragraph"]}""";
    private static final int MOST_OUTPUT_TOKENS = 1500;
    private static final RetryPolicy RETRY =
            new RetryPolicy(3, Duration.ofMinutes(1), 3, Duration.ofMinutes(10));
    // longer than the model client's own time limit
    private static final Duration STEP_TIMEOUT = Duration.ofMinutes(5);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CompanyReport report;
    private final ExplanationStore store;
    private final LanguageModel model;
    private final Clock clock;

    ExplainWorkflow(CompanyReport report, ExplanationStore store, LanguageModel model,
            Clock clock) {
        this.report = report;
        this.store = store;
        this.model = model;
        this.clock = clock;
    }

    /** No text or figures: a run's input is stored. */
    private record Input(UUID companyId, LocalDate asOf, String contentHash) {
    }

    static String input(UUID companyId, LocalDate asOf, String contentHash) {
        return JSON.writeValueAsString(new Input(companyId, asOf, contentHash));
    }

    WorkflowDefinition definition() {
        return new WorkflowDefinition(NAME, 1,
                List.of(new StepDefinition("explain", this::explain, RETRY, STEP_TIMEOUT)),
                Optional.empty(), false);
    }

    private StepResult explain(StepContext context) {
        Input input = JSON.readValue(context.inputJson(), Input.class);
        FactsText facts = confirmed(input);
        ModelRequest request = new ModelRequest("explanation", PROMPT_VERSION, INSTRUCTIONS,
                facts.text(), MOST_OUTPUT_TOKENS);
        ModelReply reply = ask(request);
        Explanation explanation = new Explanation(input.companyId(), input.asOf(),
                checked(request, reply, facts), reply.model(),
                clock.instant().truncatedTo(ChronoUnit.MICROS), false);
        return new StepResult("{}", List.of(),
                () -> store.save(explanation, facts.hash(), PROMPT_VERSION));
    }

    /** The text the owner saw, or nothing. */
    private FactsText confirmed(Input input) {
        try {
            return report.of(input.companyId(), input.asOf())
                    .filter(facts -> facts.contentHash(INSTRUCTIONS).equals(input.contentHash()))
                    .orElseThrow(() -> new PermanentStepException(
                            "The figures changed after they were confirmed"));
        } catch (ExplanationUnavailableException e) {
            throw new PermanentStepException(e.getMessage(), e);
        }
    }

    private ModelReply ask(ModelRequest request) {
        try {
            return model.ask(request);
        } catch (ModelUnavailableException e) {
            if (e.retryAfter().isPositive()) {
                throw new StepDeferredException(e.getMessage(), e.retryAfter());
            }
            throw e;
        } catch (ModelRejectedException | ModelNotConfiguredException e) {
            throw new PermanentStepException(e.getMessage(), e);
        }
    }

    private String checked(ModelRequest request, ModelReply reply, FactsText facts) {
        try {
            return ReplyCheck.text(reply.text(), facts);
        } catch (ReplyRejectedException e) {
            model.discard(request);
            throw new PermanentStepException("The reply failed the checks: " + e.getMessage(), e);
        }
    }
}
