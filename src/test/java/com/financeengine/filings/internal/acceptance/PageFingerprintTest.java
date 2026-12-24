package com.financeengine.filings.internal.acceptance;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.internal.pdf.TextPiece;
import com.financeengine.filings.internal.statement.PageMarks;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Whether two sets of statement pages are one print. */
class PageFingerprintTest {

    private static final List<String> REPORT = List.of("Particulars 31 March 2025 31 March 2024",
            "Revenue from operations 11 1,000.00 900.00", "Other income 12 50.00 40.00",
            "Finance costs 13 20.00 18.00", "Total expenses 800.00 730.00");

    @Test
    void thePageInABiggerFileWithAStampIsACopy() {
        List<String> stamped = new ArrayList<>(REPORT);
        stamped.add("Certified true copy 7 2");

        assertThat(PageFingerprint.copies(List.of(page(3, REPORT)),
                List.of(page(1, List.of("Notice 1 2")), page(41, stamped)))).isTrue();
    }

    @Test
    void otherSpacingAndCaseIsStillACopy() {
        List<String> again = REPORT.stream().map(line -> line.toUpperCase().replace(" ", "  ")
                .replace("1,000.00", "1000.0")).toList();

        assertThat(PageFingerprint.copies(List.of(page(1, REPORT)), List.of(page(1, again)))).isTrue();
    }

    @Test
    void amountsStandingWhereTheyStoodAreACopyThoughTheLabelsReadOtherwise() {
        List<TextPiece> words = List.of(word("1,000.00", 400, 100), word("900.00", 500, 100));

        assertThat(PageFingerprint.copies(
                List.of(PageFingerprint.marks(1, List.of("Revenue 1,000.00 900.00"), words)),
                List.of(PageFingerprint.marks(1, List.of("Qzxv 1 2"), words)))).isTrue();
    }

    @Test
    void anotherPrintOfTheFiguresIsNone() {
        assertThat(PageFingerprint.copies(List.of(page(1, REPORT)), List.of(page(1,
                List.of("Revenue from operations 1,00,000.00 90,000.00", "Other income 5,000.00 4,000.00")))))
                .isFalse();
    }

    @Test
    void whatCannotBeToldApartCountsAsACopy() {
        assertThat(PageFingerprint.copies(List.of(page(1, REPORT)), List.of())).isTrue();
        assertThat(PageFingerprint.copies(List.of(page(1, REPORT)), List.of(page(1, List.of("Notes")))))
                .isTrue();
    }

    private static PageMarks page(int number, List<String> lines) {
        return PageFingerprint.marks(number, lines, List.of());
    }

    private static TextPiece word(String text, float right, float baseline) {
        return new TextPiece(text, right - 40, right, baseline, 8);
    }
}
