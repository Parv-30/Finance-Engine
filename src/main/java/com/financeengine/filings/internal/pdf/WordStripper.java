package com.financeengine.filings.internal.pdf;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/** Reads one page within the limits, keeping the words and where they are. */
final class WordStripper extends PDFTextStripper {

    private record Word(TextPiece piece, float direction) {
    }

    // Put after each printed line, with its number, while the places are wanted.
    private static final char PLACE = '\u0002';

    private final Deadline deadline;
    private final int maxCharacters;
    private final List<PlacedLine> places = new ArrayList<>();
    private boolean placing;
    private boolean letters;
    private boolean allBold;
    private boolean startsBold;
    private boolean firstWordDone;
    private float left;
    private float right;
    private float firstWordRight;
    private final List<Word> words = new ArrayList<>();
    private int characters;

    WordStripper(boolean byPosition, Deadline deadline, int maxCharacters) {
        this.deadline = deadline;
        this.maxCharacters = maxCharacters;
        setSortByPosition(byPosition);
        setLineSeparator("\n");
    }

    List<String> lines(PDDocument document, int page) throws IOException {
        setStartPage(page);
        setEndPage(page);
        return getText(document).lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
    }

    /** The same lines as {@link #lines}, each with where it stands. */
    List<PlacedLine> placedLines(PDDocument document, int page) throws IOException {
        placing = true;
        List<PlacedLine> placed = new ArrayList<>();
        for (String line : lines(document, page)) {
            int mark = line.lastIndexOf(PLACE);
            String text = mark < 0 ? "" : line.substring(0, mark).strip();
            if (!text.isEmpty()) {
                PlacedLine place = places.get(Integer.parseInt(line.substring(mark + 1)));
                placed.add(new PlacedLine(text, place.bold(), place.startsBold(), place.left(), place.right(),
                        place.firstWordRight()));
            }
        }
        return placed;
    }

    private void endLine() throws IOException {
        if (placing && letters) {
            output.write(PLACE + Integer.toString(places.size()));
            places.add(new PlacedLine("", allBold, startsBold, left, right, firstWordRight));
        }
        letters = false;
    }

    @Override
    protected void writeLineSeparator() throws IOException {
        endLine();
        super.writeLineSeparator();
    }

    @Override
    protected void writeWordSeparator() throws IOException {
        firstWordDone |= letters;
        super.writeWordSeparator();
    }

    @Override
    protected void writePageEnd() throws IOException {
        endLine();
        super.writePageEnd();
    }

    /** Words running the way most of the page's text does; others have different coordinates. */
    List<TextPiece> words() {
        Map<Float, Integer> lengths = new HashMap<>();
        words.forEach(word -> lengths.merge(word.direction(), word.piece().text().length(), Integer::sum));
        return lengths.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(main -> words.stream()
                        .filter(word -> word.direction() == main.getKey())
                        .map(Word::piece)
                        .toList())
                .orElse(List.of());
    }

    @Override
    protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
        deadline.check();
        super.processOperator(operator, operands);
    }

    @Override
    protected void processTextPosition(TextPosition text) {
        if (++characters > maxCharacters) {
            throw new PdfRefusedException(PdfRefusedException.Reason.TOO_COMPLEX);
        }
        super.processTextPosition(text);
    }

    @Override
    protected void writeString(String text, List<TextPosition> positions) throws IOException {
        List<TextPosition> word = new ArrayList<>();
        for (TextPosition position : positions) {
            notePlace(position);
            if (position.getUnicode().isBlank()) {
                keep(word);
                word.clear();
            } else {
                word.add(position);
            }
        }
        keep(word);
        super.writeString(text, positions);
    }

    private void notePlace(TextPosition position) {
        if (position.getUnicode().isBlank()) {
            firstWordDone |= letters;
            return;
        }
        String font = position.getFont().getName();
        boolean bold = font != null && font.toLowerCase(Locale.ROOT).contains("bold");
        if (!letters) {
            letters = true;
            allBold = true;
            startsBold = bold;
            firstWordDone = false;
            left = position.getXDirAdj();
        }
        allBold &= bold;
        right = position.getXDirAdj() + position.getWidthDirAdj();
        if (!firstWordDone) {
            firstWordRight = right;
        }
    }

    private void keep(List<TextPosition> letters) {
        if (letters.isEmpty()) {
            return;
        }
        StringBuilder text = new StringBuilder();
        letters.forEach(letter -> text.append(withoutLigature(letter.getUnicode())));
        TextPosition first = letters.getFirst();
        TextPosition last = letters.getLast();
        float height = letters.stream().map(TextPosition::getHeightDir)
                .max(Comparator.naturalOrder()).orElseThrow();
        words.add(new Word(new TextPiece(text.toString(), first.getXDirAdj(),
                last.getXDirAdj() + last.getWidthDirAdj(), first.getYDirAdj(), height), first.getDir()));
    }

    /** Only ligatures: fuller normalising would turn a raised note mark into a digit. */
    private static String withoutLigature(String letter) {
        boolean ligature = letter.length() == 1 && letter.charAt(0) >= 0xFB00 && letter.charAt(0) <= 0xFB06;
        return ligature ? Normalizer.normalize(letter, Normalizer.Form.NFKC) : letter;
    }
}
