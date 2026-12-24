package com.financeengine.filings.internal.pdf;

import com.financeengine.filings.internal.statement.Basis;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.regex.Pattern;

/** Finds pages by their headings. It finds nothing rather than guess; the owner can give pages. */
public final class StatementPageFinder {

    private static final String FIGURE = "(\\(?-?\\d[\\d,]*(\\.\\d+)?\\)?|[-\u2013\u2014])";
    private static final Pattern TWO_FIGURES_AT_END = Pattern.compile(".*\\s" + FIGURE + "\\s+" + FIGURE);

    private final PageRules rules;

    public StatementPageFinder(PageRules rules) {
        this.rules = rules;
    }

    /**
     * Page numbers from 1, in order: pages headed as the statement, and the untitled pages that
     * carry one on. A page with anything unknown over its figures is passed over.
     */
    public List<Integer> find(PdfDocument pdf, StatementPart part, Basis basis, String company) {
        PageTitles titles = new PageTitles(rules, company);
        List<Integer> found = new ArrayList<>();
        for (int page = 1; page <= pdf.pageCount(); page++) {
            List<String> lines = pdf.lines(page);
            boolean carriesOn = found.contains(page - 1)
                    && titles.isContinuation(lines, EnumSet.of(basis)) && figureLines(lines) > 0;
            if (carriesOn || matches(titles, lines, part, basis)) {
                found.add(page);
            }
        }
        return List.copyOf(found);
    }

    private boolean matches(PageTitles titles, List<String> lines, StatementPart part, Basis basis) {
        return figureLines(lines) >= rules.minimumFigureLines()
                && !titles.isTitledOtherwise(lines, part)
                && titles.titleLines(lines).stream().anyMatch(line -> rules.isHeading(line, part))
                && titles.basis(lines, part).equals(EnumSet.of(basis));
    }

    private long figureLines(List<String> lines) {
        return lines.stream().filter(line -> TWO_FIGURES_AT_END.matcher(line).matches()).count();
    }
}
