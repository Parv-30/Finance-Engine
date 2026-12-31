package com.financeengine.web.internal.ask;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.Test;

class AnswerTest {

    private static final Answer.Source SOURCE = new Answer.Source(1, Answer.Kind.NAV, "NAV", "#/funds", null);

    @Test
    void refusesALineWithoutASource() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Answer.Line("A figure", "1", "INR", Answer.WrittenBy.CODE, List.of()));
    }

    @Test
    void refusesASourceNumberThatIsNotListed() {
        Answer.Line line = new Answer.Line("A figure", "1", "INR", Answer.WrittenBy.CODE, List.of(2));

        assertThatIllegalArgumentException().isThrownBy(() -> new Answer(Answer.Topic.FUND, List.of(line),
                List.of(SOURCE), List.of(), List.of()));
    }

    @Test
    void onlyAGlossaryEntryMayBeWithoutAPlaceToOpen() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Answer.Source(1, Answer.Kind.NAV, "NAV", null, null));
        new Answer.Source(1, Answer.Kind.GLOSSARY, "Our glossary", null, null);
    }
}
