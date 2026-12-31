package com.financeengine.web.internal.ask;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** An answer as it is put together. Values are taken as the modules give them. */
final class Reply {

    private final List<Answer.Line> lines = new ArrayList<>();
    private final List<Answer.Source> sources = new ArrayList<>();
    private final List<Answer.Choice> choices = new ArrayList<>();
    private final List<Answer.Missing> missing = new ArrayList<>();

    /** The number of the source, the same one for the same source. */
    int source(Answer.Kind kind, String label, String href, LocalDate asOf) {
        for (Answer.Source known : sources) {
            if (known.kind() == kind && known.label().equals(label) && Objects.equals(known.href(), href)
                    && Objects.equals(known.asOf(), asOf)) {
                return known.n();
            }
        }
        sources.add(new Answer.Source(sources.size() + 1, kind, label, href, asOf));
        return sources.size();
    }

    void text(String text, int... from) {
        add(text, null, null, Answer.WrittenBy.CODE, from);
    }

    /** Nothing is added for an unknown value. */
    void value(String text, BigDecimal value, String unit, int... from) {
        if (value != null) {
            add(text, value.toPlainString(), unit, Answer.WrittenBy.CODE, from);
        }
    }

    void value(String text, String value, String unit, int... from) {
        add(text, value, unit, Answer.WrittenBy.CODE, from);
    }

    void writtenByAi(String text, int... from) {
        add(text, null, null, Answer.WrittenBy.AI, from);
    }

    private void add(String text, String value, String unit, Answer.WrittenBy by, int... from) {
        lines.add(new Answer.Line(text, value, unit, by, java.util.Arrays.stream(from).boxed().toList()));
    }

    void choice(String label, String question) {
        choices.add(new Answer.Choice(label, question));
    }

    void missing(String text, String href) {
        missing.add(new Answer.Missing(text, href));
    }

    Answer as(Answer.Topic topic) {
        return new Answer(topic, lines, sources, choices, missing);
    }
}
