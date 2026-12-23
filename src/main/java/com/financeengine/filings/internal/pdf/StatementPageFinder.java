package com.financeengine.filings.internal.pdf;

import com.financeengine.filings.internal.statement.Basis;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/** Finds pages by their headings. It finds nothing rather than guess; the owner can give pages. */
public final class StatementPageFinder {

    private static final Pattern IGNORED_WORDS = Pattern.compile("\\b(standalone|consolidated|audited)\\b");
    /** What may follow a heading; anything else makes it a sentence or a contents entry. */
    private static final String AFTER_HEADING = "($| as at\\b| as on\\b| for the\\b| ?[(\\-\u2013\u2014]).*";
    private static final String FIGURE = "(\\(?-?\\d[\\d,]*(\\.\\d+)?\\)?|[-\u2013\u2014])";
    private static final Pattern TWO_FIGURES_AT_END = Pattern.compile(".*\\s" + FIGURE + "\\s+" + FIGURE);

    private final PageRules rules;

    public StatementPageFinder(PageRules rules) {
        this.rules = rules;
    }

    /** Page numbers from 1, in order. */
    public List<Integer> find(PdfDocument pdf, StatementPart part, Basis basis) {
        return IntStream.rangeClosed(1, pdf.pageCount())
                .filter(page -> matches(pdf.lines(page), part, basis))
                .boxed()
                .toList();
    }

    private boolean matches(List<String> lines, StatementPart part, Basis basis) {
        List<String> top = lines.stream()
                .limit(rules.headingLines())
                .map(line -> line.toLowerCase(Locale.ROOT).replaceAll("\\s+", " "))
                .toList();
        return hasFigureColumns(lines) && top.stream()
                .filter(line -> isHeading(line, part))
                .anyMatch(heading -> basisOf(heading, top).equals(EnumSet.of(basis)));
    }

    private boolean isHeading(String line, StatementPart part) {
        String plain = IGNORED_WORDS.matcher(line).replaceAll("").replaceAll("\\s+", " ").strip();
        return rules.headings().getOrDefault(part, List.of()).stream()
                .anyMatch(heading -> plain.matches(Pattern.quote(heading) + AFTER_HEADING));
    }

    /** The heading's own word decides; without one, the words at the top of the page. */
    private Set<Basis> basisOf(String heading, List<String> top) {
        Set<Basis> own = named(heading);
        return own.isEmpty() ? named(String.join(" ", top)) : own;
    }

    private Set<Basis> named(String text) {
        Set<Basis> found = EnumSet.noneOf(Basis.class);
        for (Basis basis : Basis.values()) {
            if (text.matches(".*\\b" + basis.name().toLowerCase(Locale.ROOT) + "\\b.*")) {
                found.add(basis);
            }
        }
        return found;
    }

    private boolean hasFigureColumns(List<String> lines) {
        return lines.stream().filter(line -> TWO_FIGURES_AT_END.matcher(line).matches()).count()
                >= rules.minimumFigureLines();
    }
}
