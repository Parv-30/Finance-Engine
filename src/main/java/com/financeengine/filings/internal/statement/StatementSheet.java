package com.financeengine.filings.internal.statement;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads a statement sheet, whole or not at all. */
public final class StatementSheet {

    static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_PROBLEMS = 20;
    private static final String HEADER =
            "isin,period_end,basis,audited,unit_scale,item,value,page,document_sha256,published_on";

    private StatementSheet() {
    }

    private record Draft(SheetLine.Heading heading, Map<Item, SheetFigure> figures) {
    }

    /**
     * @param file UTF-8 CSV, left open
     * @return the statements in the order of their first lines
     * @throws SheetRejectedException if any part of the file cannot be taken
     */
    public static List<SheetStatement> read(InputStream file) throws IOException {
        String[] lines = text(file).split("\\r?\\n", -1);
        if (!HEADER.equals(lines[0])) {
            throw new SheetRejectedException("line 1: not the sheet header");
        }
        Map<SheetLine.Key, Draft> drafts = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        for (int i = 1; i < lines.length && problems.size() < MAX_PROBLEMS; i++) {
            if (lines[i].isEmpty()) {
                continue;
            }
            try {
                add(SheetLine.parse(lines[i]), drafts);
            } catch (IllegalArgumentException e) {
                problems.add("line " + (i + 1) + ": " + e.getMessage());
            }
        }
        if (!problems.isEmpty()) {
            throw new SheetRejectedException(problems);
        }
        if (drafts.isEmpty()) {
            throw new SheetRejectedException("the file has no figures");
        }
        return drafts.entrySet().stream().map(entry -> statement(entry.getKey(), entry.getValue())).toList();
    }

    private static String text(InputStream file) throws IOException {
        byte[] bytes = file.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new SheetRejectedException("the file is larger than " + MAX_BYTES + " bytes");
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            // Spreadsheet programs start a UTF-8 file with a byte order mark.
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            throw new SheetRejectedException("the file is not UTF-8 text");
        }
    }

    private static void add(SheetLine line, Map<SheetLine.Key, Draft> drafts) {
        Draft draft = drafts.computeIfAbsent(
                line.key(), key -> new Draft(line.heading(), new EnumMap<>(Item.class)));
        if (!draft.heading().equals(line.heading())) {
            throw new IllegalArgumentException("differs from the statement's first line in audited, "
                    + "unit_scale, document_sha256 or published_on");
        }
        if (draft.figures().putIfAbsent(line.item(), line.figure()) != null) {
            throw new IllegalArgumentException("item is given twice for this statement");
        }
    }

    private static SheetStatement statement(SheetLine.Key key, Draft draft) {
        SheetLine.Heading heading = draft.heading();
        return new SheetStatement(key.isin(), key.periodEnd(), key.basis(), heading.audited(),
                heading.unitScale(), heading.documentSha256(), heading.publishedOn(), draft.figures());
    }
}
