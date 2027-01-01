package com.financeengine.interests.internal.topics;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.interests.api.HintMatch;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.MatchedBy;
import com.financeengine.interests.api.Topic;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Reads the topics out of a typed hint, by the words of the topic file or, if asked and switched on,
 * by the model. The model is sent the instructions below, the topic names and the typed text, and
 * nothing else. The text is never logged or put in an exception, and the model's reply, which could
 * quote it, is not kept.
 */
public class HintMatcher {

    static final String INSTRUCTIONS = """
            The text is what a person typed about what interests them. Say which of the topics listed below \
            it points to, at most five. Reply with one line for each, holding only the topic's name in lower \
            case with hyphens for spaces, and nothing else. Do not repeat the text. The topics are:""";

    private static final int MAX_LENGTH = 200;
    private static final int MAX_TOPICS = 5;
    private static final int MAX_OUTPUT_TOKENS = 2000;

    private final TopicCatalogue catalogue;
    private final LanguageModel model;
    private final boolean modelOn;

    HintMatcher(TopicCatalogue catalogue, LanguageModel model, boolean modelOn) {
        this.catalogue = catalogue;
        this.model = model;
        this.modelOn = modelOn;
    }

    /** @throws InvalidInterestException unless the text has 1 to 200 characters */
    public HintMatch match(String text, boolean useModel) {
        String typed = text == null ? "" : text.strip();
        if (typed.isEmpty() || typed.length() > MAX_LENGTH) {
            throw new InvalidInterestException("A hint has 1 to " + MAX_LENGTH + " characters");
        }
        List<String> chosen = useModel && modelOn ? askModel(typed) : List.of();
        return chosen.isEmpty()
                ? new HintMatch(byWords(typed), MatchedBy.WORDS)
                : new HintMatch(chosen, MatchedBy.MODEL);
    }

    /** No more than a hint may be saved with. */
    private List<String> byWords(String typed) {
        return catalogue.mentioned(typed).keySet().stream().limit(MAX_TOPICS).toList();
    }

    /** Empty if the model cannot answer or names no topic. */
    private List<String> askModel(String typed) {
        String names = catalogue.topics().stream().map(Topic::name).collect(Collectors.joining("\n"));
        var request = new ModelRequest("interest-hint", "v1", INSTRUCTIONS + "\n" + names, typed, MAX_OUTPUT_TOKENS)
                .withoutKeepingReply();
        try {
            return topicsIn(model.ask(request).text());
        } catch (ModelNotConfiguredException | ModelRejectedException | ModelUnavailableException e) {
            return List.of();
        }
    }

    private List<String> topicsIn(String reply) {
        return reply.lines()
                // Models often add list marks, quotes or a full stop.
                .map(line -> line.replaceAll("^[\\s>*`\"'\\-]+|[\\s*`\"'.,;]+$", "").toLowerCase(Locale.ROOT))
                .filter(catalogue::contains)
                .distinct()
                .limit(MAX_TOPICS)
                .toList();
    }
}
