package com.financeengine.filings.internal.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PageLayoutTest {

    private static PlacedLine bold(String text, float right) {
        return new PlacedLine(text, true, true, 50, right, 80);
    }

    private static PlacedLine body(String text, float right) {
        return new PlacedLine(text, false, false, 50, right, 80);
    }

    private static List<Heading> headings(PlacedLine... lines) {
        return Headings.in(List.of(lines));
    }

    @Test
    void aShortBoldLineAboveAFullerOneIsAHeading() {
        assertThat(headings(body("It ends here.", 200), bold("2. Fair Valuation", 150),
                body("The company holds investments of a large amount.", 300)))
                .containsExactly(new Heading(1, 1));
        assertThat(headings(bold("Impairment of Brands and", 290), bold("Goodwill", 100),
                body("The carrying amount of the brands is tested each year.", 300)))
                .containsExactly(new Heading(0, 1));
    }

    @Test
    void boldTextThatIsNotPlainlyAWholeHeadingIsNone() {
        String next = "Limited has a claim that it does not accept at all.";
        // full to the margin, so the line only wrapped
        assertThat(headings(bold("Made Up Paints and Varnishes of the", 290), body(next, 300))).isEmpty();
        // no wider line below to say where the margin is
        assertThat(headings(bold("Claims", 100), body("None.", 90))).isEmpty();
        assertThat(headings(bold("Claims", 100), body("are disputed by the company and others.", 300))).isEmpty();
        assertThat(headings(bold("The claims are not yet paid.", 150), body(next, 300))).isEmpty();
        assertThat(headings(bold("and the claims", 150), body(next, 300))).isEmpty();
        assertThat(headings(bold("Claims", 100), new PlacedLine(next, false, true, 50, 300, 80))).isEmpty();
        assertThat(headings(bold("Claims", 100), new PlacedLine(next, false, false, 320, 560, 350))).isEmpty();
        assertThat(headings(bold("Claims", 100))).isEmpty();
        List<PlacedLine> tooMany = new ArrayList<>(java.util.Collections.nCopies(5, bold("Claims", 100)));
        tooMany.add(body(next, 300));
        assertThat(Headings.in(tooMany)).isEmpty();
    }

    private static TextPiece word(float left, float right, float row) {
        return new TextPiece("word", left, right, row, 5);
    }

    @Test
    void textSideBySideIsToldFromOneColumn() {
        List<TextPiece> two = new ArrayList<>();
        List<TextPiece> one = new ArrayList<>();
        List<TextPiece> figures = new ArrayList<>();
        for (int row = 100; row < 300; row += 14) {
            for (int word = 0; word < 4; word++) {
                two.add(word(50 + word * 50, 95 + word * 50, row));
                two.add(word(320 + word * 50, 365 + word * 50, row));
            }
            for (int word = 0; word < 10; word++) {
                one.add(word(50 + word * 50, 95 + word * 50, row));
            }
            figures.add(word(50, 90, row));
            figures.add(word(94, 150, row));
            figures.add(word(154, 200, row));
            figures.add(word(500, 540, row));
        }

        assertThat(Columns.sideBySide(two)).isTrue();
        assertThat(Columns.sideBySide(one)).isFalse();
        assertThat(Columns.sideBySide(figures)).isFalse();
        assertThat(Columns.sideBySide(List.of())).isFalse();
    }
}
