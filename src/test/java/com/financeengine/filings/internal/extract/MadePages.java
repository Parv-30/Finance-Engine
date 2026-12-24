package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.StatementPart;
import com.financeengine.filings.internal.pdf.TextPiece;
import java.util.ArrayList;
import java.util.List;

/** Made-up pages: words with positions, and the same rows as lines in file order. */
final class MadePages {

    static final String COMPANY = "Acme Widgets Limited";
    static final float NOTE = 300;
    static final float CURRENT = 420;
    static final float PREVIOUS = 520;
    private static final float LETTER = 5;

    private final List<TextPiece> words = new ArrayList<>();
    private final List<String> lines = new ArrayList<>();
    private float baseline = 50;

    /** A page that names no company unless the test does. */
    static MadePages untitled() {
        return new MadePages();
    }

    /** A page of the company's own, for tests that build their columns themselves. */
    static MadePages titled() {
        return new MadePages()
                .text(COMPANY)
                .text("Statement of Profit and Loss");
    }

    static MadePages balanceSheetHeading() {
        return new MadePages()
                .text(COMPANY)
                .text("Standalone Balance Sheet as at 31 March 2025")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024");
    }

    static MadePages profitAndLossHeading() {
        return new MadePages()
                .text(COMPANY)
                .text("Standalone Statement of Profit and Loss for the year ended 31 March 2025")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024");
    }

    MadePages header(String label, String current, String previous) {
        place(label, 50);
        place("Note", NOTE - 4 * LETTER);
        endingAt(current, CURRENT);
        endingAt(previous, PREVIOUS);
        return next(label + " Note " + current + " " + previous);
    }

    MadePages text(String text) {
        place(text, 50);
        return next(text);
    }

    MadePages row(String label, String current, String previous) {
        return row(label, "", current, previous);
    }

    MadePages row(String label, String note, String current, String previous) {
        place(label, 50);
        endingAt(note, NOTE);
        endingAt(current, CURRENT);
        endingAt(previous, PREVIOUS);
        return next(String.join(" ", label, note, current, previous).replaceAll(" +", " ").strip());
    }

    /** Words printed low on the page that the file draws at the given line. */
    MadePages footer(String text, int fileIndex) {
        text(text);
        lines.add(fileIndex, lines.removeLast());
        return this;
    }

    /** Two rows of a signature block, with identifiers one under the other. */
    MadePages identifiers(float right) {
        for (String number : List.of("00001695", "00001620")) {
            place("DIN:", right - 70);
            endingAt(number, right);
            next("DIN: " + number);
        }
        return this;
    }

    /** A signature block whose numbers, one under the other, do not start with a zero. */
    MadePages signatures(float right) {
        text("For and on behalf of the Board");
        for (String number : List.of("102912", "117366")) {
            place("Membership No.", right - 110);
            endingAt(number, right);
            next("Membership No. " + number);
        }
        return this;
    }

    /** Partners' numbers with no line that opens the signing. */
    MadePages membershipNumbers(float right) {
        for (String number : List.of("102912", "117366")) {
            place("M. No.", right - 70);
            endingAt(number, right);
            next("M. No. " + number);
        }
        return this;
    }

    /** A word on the last row printed on its own, such as a bracket or a minus sign. */
    MadePages piece(String text, float left, float right) {
        words.add(new TextPiece(text, left, right, baseline - 14, 8));
        return this;
    }

    /** Changes only the file order text, as hidden or garbled text would. */
    MadePages fileLine(String containing, String instead) {
        lines.replaceAll(line -> line.startsWith(containing) ? instead : line);
        return this;
    }

    /** Takes out a row, leaving its space. */
    MadePages without(String label) {
        String line = lines.stream().filter(candidate -> candidate.startsWith(label)).findFirst().orElseThrow();
        int index = lines.indexOf(line);
        float removed = 50 + index * 14;
        words.removeIf(word -> word.baseline() == removed);
        lines.set(index, "");
        return this;
    }

    PageText page(int number, StatementPart part) {
        return new PageText(number, part, List.copyOf(words), List.copyOf(lines));
    }

    private void place(String text, float left) {
        float x = left;
        for (String word : text.split(" ")) {
            if (!word.isEmpty()) {
                words.add(new TextPiece(word, x, x + word.length() * LETTER, baseline, 8));
            }
            x += (word.length() + 1) * LETTER;
        }
    }

    private void endingAt(String text, float right) {
        place(text, right - text.length() * LETTER);
    }

    private MadePages next(String line) {
        lines.add(line);
        baseline += 14;
        return this;
    }
}
