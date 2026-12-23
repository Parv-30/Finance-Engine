package com.financeengine.filings.internal.pdf;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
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

    private final Deadline deadline;
    private final int maxCharacters;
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
