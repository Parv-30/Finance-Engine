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

    private static final String COMPANY = "Acme Widgets Limited";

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
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE, COMPANY)).containsExactly(1);
                assertThat(finder.find(pdf, PROFIT_AND_LOSS, STANDALONE, COMPANY)).containsExactly(2);
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, COMPANY)).containsExactly(3);
                assertThat(finder.find(pdf, PROFIT_AND_LOSS, CONSOLIDATED, COMPANY)).containsExactly(4);
            }
        }
    }

    @Test
    void takesTheBasisFromARunningHeaderWhenTheHeadingHasNone() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(30, "Consolidated Financial Statements", "Balance Sheet").figures(100, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, COMPANY)).containsExactly(1);
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE, COMPANY)).isEmpty();
            }
        }
    }

    @Test
    void doesNotGuessTheBasis() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(60, "Balance Sheet").figures(100, 8);
            made.page().lines(30, "Standalone Consolidated", "Balance Sheet").figures(100, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE, COMPANY)).isEmpty();
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, COMPANY)).isEmpty();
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
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE, COMPANY)).isEmpty();
            }
        }
    }

    @Test
    void takesAContinuationPageThatRepeatsTheColumnHeadingsAndNoTitle() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(30, "Standalone Financial Statements", "Balance Sheet", "(Rs. in crore)",
                    "31 March 2025 31 March 2024").figures(100, 8);
            made.page().lines(30, "(Rs. in crore)", "Notes As at As at", "31 March 2025 31 March 2024")
                    .figures(100, 2);
            made.page().lines(30, "Standalone Statement of Changes in Equity", "31 March 2025 31 March 2024")
                    .figures(100, 8);
            made.page().lines(30, "Standalone Statement of Profit and Loss", "Notes 2024-25 2023-24")
                    .figures(100, 8);
            made.page().lines(30, "(Rs. in crore)", "Notes 2024-25 2023-24").figures(100, 2);
            made.page().lines(30, "Change in liabilities", "Notes 2024-25 2023-24").figures(100, 2);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE, COMPANY)).containsExactly(1, 2);
                assertThat(finder.find(pdf, PROFIT_AND_LOSS, STANDALONE, COMPANY)).containsExactly(4, 5);
            }
        }
    }

    @Test
    void passesOverSubsidiariesAndUnreadableTitles() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(30, "Acme Retail Limited", "Consolidated Balance Sheet").figures(100, 8)
                    .text(50, 600, "285 Acme Widgets Limited");
            made.page().lines(30, "CAolimdea tFedin ancial", "Consolidated Balance Sheet").figures(100, 8);
            made.page().lines(30, "Consolidated Balance Sheet", "Acme Platforms Limited").figures(100, 8);
            made.page().lines(30, "Acme Widgets Ltd", "Consolidated Balance Sheet").figures(100, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, COMPANY)).containsExactly(4);
            }
        }
    }

    @Test
    void passesOverACashFlowPageWithAWrappedLabelThatReadsAsAHeading() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(30, "Consolidated Financial Statements", "Consolidated Statement of Cash Flows",
                    "2024-25 2023-24", "Net profit as per 1,23,162 1,06,017", "Statement of Profit and Loss")
                    .figures(110, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, PROFIT_AND_LOSS, CONSOLIDATED, COMPANY)).isEmpty();
            }
        }
    }

    @Test
    void passesOverEveryTitleItDoesNotRecognise() throws IOException {
        List<List<String>> titles = List.of(
                List.of("Acme Retail LLC"), List.of("Acme Retail Inc."), List.of("Acme Retail GmbH"),
                List.of("Acme Retail LLP"), List.of("Acme Retail"),
                List.of("Acme Retail Private Limited (formerly Acme Widgets Limited)"),
                List.of("Acme Retail Limited | 285"),
                List.of("(a wholly owned subsidiary of", "Acme Widgets Limited)"));
        try (MadePdf made = new MadePdf()) {
            for (List<String> title : titles) {
                List<String> lines = new java.util.ArrayList<>(title);
                lines.add("Consolidated Balance Sheet");
                made.page().lines(30, lines.toArray(String[]::new)).figures(100, 8);
            }
            for (String heading : List.of("Consolidated Balance Sheet of Acme Retail Limited as at 31 March 2025",
                    "Consolidated Balance Sheet - Acme Retail", "Consolidated Balance Sheet (Acme Retail)",
                    "Consolidated Balance Sheet as at 31 March 2025 of Acme Retail")) {
                made.page().lines(30, heading).figures(100, 8);
            }
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, COMPANY)).isEmpty();
            }
        }
    }

    @Test
    void takesAHeadingFollowedByItsContinuationMarkDateOrUnit() throws IOException {
        try (MadePdf made = new MadePdf()) {
            for (String heading : List.of("Consolidated Balance Sheet (Contd.)",
                    "Consolidated Balance Sheet - continued", "Consolidated Balance Sheet as at 31st March, 2025",
                    "Consolidated Balance Sheet (Rs. in crore)")) {
                made.page().lines(30, heading).figures(100, 8);
            }
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, COMPANY)).containsExactly(1, 2, 3, 4);
            }
        }
    }

    @Test
    void passesOverAnUnknownTitleFarBelowTheHeading() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(30, COMPANY, "Consolidated Balance Sheet", "(Rs. in crore)", COMPANY, "(Rs. in crore)",
                    COMPANY, "(Rs. in crore)", COMPANY, "Acme Retail Limited", "31 March 2025 31 March 2024")
                    .figures(200, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, COMPANY)).isEmpty();
            }
        }
    }

    @Test
    void takesNoNotesPageForAContinuation() throws IOException {
        List<List<String>> openings = List.of(
                List.of("Notes to the Standalone Financial Statements", "Particulars 2025 2024"),
                List.of("Consolidated Financial Statements", "Particulars 31 March 2025 31 March 2024"),
                List.of("Loans repayable between 2025 and 2026"),
                List.of("Notes", "Particulars 31 March 2025 31 March 2024"),
                List.of("Particulars of loans given in 2025 and 2024"));
        for (List<String> opening : openings) {
            try (MadePdf made = new MadePdf()) {
                made.page().lines(30, "Standalone Financial Statements", "Balance Sheet").figures(100, 8);
                made.page().lines(30, opening.toArray(String[]::new)).figures(100, 8);
                try (PdfDocument pdf = open(made)) {
                    assertThat(finder.find(pdf, BALANCE_SHEET, STANDALONE, COMPANY)).as(opening.toString())
                            .containsExactly(1);
                }
            }
        }
    }

    @Test
    void knowsACompanyNameWithACapitalInsideAWord() throws IOException {
        try (MadePdf made = new MadePdf()) {
            made.page().lines(30, "InterGlobe eClerx Limited", "Consolidated Balance Sheet").figures(100, 8);
            try (PdfDocument pdf = open(made)) {
                assertThat(finder.find(pdf, BALANCE_SHEET, CONSOLIDATED, "InterGlobe eClerx Limited"))
                        .containsExactly(1);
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
                assertThat(new StatementPageFinder(rules).find(pdf, BALANCE_SHEET, STANDALONE, COMPANY))
                        .containsExactly(1);
            }
        }
    }

    private PdfDocument open(MadePdf made) {
        return PdfDocument.open(made.save(directory, "report.pdf"), PdfLimits.DEFAULTS, Clock.systemUTC());
    }
}
