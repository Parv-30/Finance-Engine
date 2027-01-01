package com.financeengine.interests.internal.topics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelReply;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelState;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.interests.api.HintMatch;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.MatchedBy;
import com.financeengine.interests.api.Topic;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class HintMatcherTest {

    private static final String TEXT = "something about solar panels";

    private final TopicCatalogue catalogue = TopicCatalogue.load();
    private final ScriptedModel model = new ScriptedModel();

    @Test
    void wordsAreMatchedWithoutTheModel() {
        HintMatch match = on().match(TEXT, false);

        assertThat(match).isEqualTo(new HintMatch(List.of("clean-energy"), MatchedBy.WORDS));
        assertThat(model.asked).isEmpty();
    }

    @Test
    void wordsMatchAtMostFiveTopics() {
        assertThat(on().match("banking telecom chemicals defence agriculture technology automobiles", false).topics())
                .containsExactly("automobiles", "technology", "banking", "defence", "chemicals");
    }

    @ParameterizedTest
    @MethodSource("failures")
    void theTypedTextIsInNoLogWhenTheModelFails(RuntimeException failure, CapturedOutput output) {
        model.failure = failure;

        on().match("solar roof secret", true);

        assertThat(output.getAll()).doesNotContain("solar roof secret");
    }

    @Test
    void aRefusedHintIsNotQuoted(CapturedOutput output) {
        String tooLong = "solar roof secret ".repeat(20);

        assertThatThrownBy(() -> on().match(tooLong, true))
                .isInstanceOf(InvalidInterestException.class)
                .satisfies(thrown -> {
                    StringWriter trace = new StringWriter();
                    thrown.printStackTrace(new PrintWriter(trace));
                    assertThat(trace.toString()).doesNotContain("solar roof");
                });
        assertThat(output.getAll()).doesNotContain("solar roof");
    }

    @Test
    void theModelIsNotAskedWhenItsOwnSettingIsOff() {
        assertThat(new HintMatcher(catalogue, model, false).match(TEXT, true).matchedBy()).isEqualTo(MatchedBy.WORDS);
        assertThat(model.asked).isEmpty();
    }

    @Test
    void theModelIsSentTheTypedTextAndTheTopicNamesAndNothingElse() {
        model.reply = "clean-energy";

        on().match("  " + TEXT + "  ", true);

        String names = catalogue.topics().stream().map(Topic::name).collect(Collectors.joining("\n"));
        assertThat(model.asked).containsExactly(new ModelRequest("interest-hint", "v1",
                HintMatcher.INSTRUCTIONS + "\n" + names, TEXT, 2000).withoutKeepingReply());
    }

    @Test
    void onlyKnownTopicsOfTheReplyAreKeptAndAtMostFive() {
        model.reply = """
                - `Defence`.
                nonsense
                Here are some topics: banking
                defence
                * telecom
                chemicals
                agriculture
                technology
                automobiles
                """;

        assertThat(on().match(TEXT, true)).isEqualTo(new HintMatch(
                List.of("defence", "telecom", "chemicals", "agriculture", "technology"), MatchedBy.MODEL));
    }

    @Test
    void aReplyWithNoKnownTopicFallsBackToWords() {
        model.reply = "I cannot tell";

        assertThat(on().match(TEXT, true)).isEqualTo(new HintMatch(List.of("clean-energy"), MatchedBy.WORDS));
    }

    static Stream<RuntimeException> failures() {
        return Stream.of(new ModelNotConfiguredException("off"), new ModelRejectedException("refused"),
                new ModelUnavailableException("quota", Duration.ofHours(1)));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void aModelThatCannotAnswerFallsBackToWords(RuntimeException failure) {
        model.failure = failure;

        assertThat(on().match(TEXT, true)).isEqualTo(new HintMatch(List.of("clean-energy"), MatchedBy.WORDS));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void textIsNeeded(String text) {
        assertThatThrownBy(() -> on().match(text, true)).isInstanceOf(InvalidInterestException.class);
        assertThat(model.asked).isEmpty();
    }

    @Test
    void textHasAtMost200Characters() {
        assertThat(on().match("a".repeat(200), false).topics()).isEmpty();
        assertThatThrownBy(() -> on().match("a".repeat(201), true)).isInstanceOf(InvalidInterestException.class);
        assertThat(model.asked).isEmpty();
    }

    private HintMatcher on() {
        return new HintMatcher(catalogue, model, true);
    }

    private static final class ScriptedModel implements LanguageModel {

        private final List<ModelRequest> asked = new ArrayList<>();
        private final List<ModelRequest> discarded = new ArrayList<>();
        private String reply = "";
        private RuntimeException failure;

        @Override
        public ModelReply ask(ModelRequest request) {
            asked.add(request);
            if (failure != null) {
                throw failure;
            }
            return new ModelReply(reply, "scripted", false);
        }

        @Override
        public void discard(ModelRequest request) {
            discarded.add(request);
        }

        @Override
        public ModelState state() {
            throw new UnsupportedOperationException();
        }
    }
}
