package com.financeengine.web.internal.ask;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.List;

/** The response of version 1. A line without a source, or with one not listed, cannot be made. */
record Answer(Topic topic, List<Line> lines, List<Source> sources, List<Choice> choices,
        List<Missing> missing) {

    enum Topic {
        COMPANY_OVERVIEW, COMPANY_FIGURE, SHARE_PRICE, COMPANY_RISKS, FUND, TOP_FUNDS, MY_INVESTMENTS,
        GLOSSARY, DATA_STATUS, UNKNOWN
    }

    enum Kind {
        STATEMENT_PAGE, STATEMENT_TAG, REPORT_QUOTE, PRICE, NAV, SCORECARD, RANKING, OWN_ENTRIES,
        GLOSSARY
    }

    enum WrittenBy {
        CODE, AI
    }

    /** {@code value} and {@code unit} are absent for text. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Line(String text, String value, String unit, WrittenBy writtenBy, List<Integer> sources) {

        Line {
            sources = List.copyOf(sources);
            if (sources.isEmpty()) {
                throw new IllegalArgumentException("A line needs a source");
            }
        }
    }

    /**
     * @param href a page of the site ({@code #/...}) or a file of the API; null only for the glossary,
     *        whose entry is the line itself
     */
    record Source(int n, Kind kind, String label, String href, LocalDate asOf) {

        Source {
            if (href == null && kind != Kind.GLOSSARY) {
                throw new IllegalArgumentException("A source needs a place to open");
            }
        }
    }

    /** Something to click: {@code question} is asked as it is. */
    record Choice(String label, String question) {
    }

    record Missing(String text, String href) {
    }

    Answer {
        lines = List.copyOf(lines);
        sources = List.copyOf(sources);
        choices = List.copyOf(choices);
        missing = List.copyOf(missing);
        List<Integer> listed = sources.stream().map(Source::n).toList();
        if (!lines.stream().allMatch(line -> listed.containsAll(line.sources()))) {
            throw new IllegalArgumentException("A line names a source that is not listed");
        }
    }
}
