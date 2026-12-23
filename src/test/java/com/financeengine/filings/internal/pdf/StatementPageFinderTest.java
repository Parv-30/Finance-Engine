package com.financeengine.filings.internal.pdf;

import static com.financeengine.filings.internal.pdf.StatementPart.BALANCE_SHEET;
import static com.financeengine.filings.internal.pdf.StatementPart.PROFIT_AND_LOSS;
import static com.financeengine.filings.internal.statement.Basis.CONSOLIDATED;
import static com.financeengine.filings.internal.statement.Basis.STANDALONE;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StatementPageFinderTest {

    private final StatementPageFinder finder = new StatementPageFinder(PageRules.DEFAULTS);

    @TempDir
    Path directory;

    @Test
    void findsThePagesOfTheRequestedStatementAndBasis() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(60, "Standalone Balance Sheet as at 31 March 2025").figures(100, 8);
            made.page().lines(60, "Standalone Statement of Profit and Loss").figures(100, 8);
            made.page().lines(60, "Consolidated Balance Sheet").figures(100, 8);
            made.page().lines(60, "CONSOLIDATED PROFIT & LOSS ACCOUNT").figures(100, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE)).containsExactly(1);
                assertThat(finder.find(pdf, PROFIT_AND_LOSS, STANDALONE)).containsExactly(2);
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED)).containsExactly(3);
                assertThat(finder.find(pdf, PROFIT_AND_LOSS, CONSOLIDATED)).containsExactly(4);
            }
        }
    }

    @Test
    void takesTheBasisFromARunningHeaderWhenTheHeadingHasNone() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(30, "Consolidated Financial Statements", "Balance Sheet").figures(100, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED)).containsExactly(1);
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE)).isEmpty();
            }
        }
    }

    @Test
    void doesNotGuessTheBasis() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(60, "Balance Sheet").figures(100, 8);
            made.page().lines(30, "Standalone Consolidated", "Balance Sheet").figures(100, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE)).isEmpty();
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED)).isEmpty();
            }
        }
    }

    @Test
    void passesOverContentsPagesNotesAndProse() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(60, "Standalone Balance Sheet 101", "Standalone Statement of Profit and Loss 102",
                    "Notes 103", "Cash Flow 104", "Auditor 105", "Annexure 106");
            made.page().lines(60, "Notes to the Standalone Balance Sheet").figures(100, 8);
            made.page().lines(60, "We have audited the standalone", "balance sheet and the notes")
                    .figures(100, 8);
            made.page().lines(60, "Standalone Balance Sheet").figures(100, 2);
            made.page().lines(60, "Standalone review").figures(100, 30).text(50, 600, "Balance Sheet");
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE)).isEmpty();
            }
        }
    }

    @Test
    void theRulesCanBeChanged() throws IOException {
        PageRules rules = new PageRules(
                java.util.Map.of(BALANCE_SHEET, List.of("statement of financial position")), 8, 2);
        try (MadePdf made = new MadePdf()) {
            made.page().lines(60, "Standalone Statement of Financial Position").figures(100, 2);
            try (PdfDocument pdf = open(made)) {
                assertThat(new StatementPageFinder(rules).find(pdf, BALANCE_SHEET, STANDALONE))
                        .containsExactly(1);
            }
        }
    }

    private PdfDocument open(MadePdf made) {
        return PdfDocument.open(made.save(directory, "report.pdf"), PdfLimits.DEFAULTS, Clock.systemUTC());
    }
}
