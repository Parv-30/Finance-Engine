package com.financeengine.marketdata.internal.price;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads a price file in any of the known layouts, holding the lines it cannot take. */
final class PriceFileReader {

    static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final LocalDate EARLIEST = LocalDate.of(1990, 1, 1);

    private final List<PriceLayout> layouts;

    PriceFileReader(List<PriceLayout> layouts) {
        this.layouts = List.copyOf(layouts);
    }

    private record Key(String isin, LocalDate date) {
    }

    /** @throws PriceFileRejectedException if no line of the file can be trusted */
    ReadPrices read(byte[] content, LocalDate today) {
        String[] lines = text(content).split("\\r?\\n", -1);
        PriceLayout layout = layouts.stream()
                .filter(known -> known.matches(lines[0]))
                .findFirst()
                .orElseThrow(() -> new PriceFileRejectedException("the header is not that of a known layout"));
        Map<Key, List<PriceRow>> byKey = new LinkedHashMap<>();
        List<HeldPriceLine> held = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            if (!lines[i].isEmpty()) {
                readLine(layout, lines[i], i + 1, today, byKey, held);
            }
        }
        List<PriceRow> rows = new ArrayList<>();
        byKey.values().forEach(same -> takeOne(same, rows, held));
        held.sort(Comparator.comparingInt(HeldPriceLine::lineNumber));
        return new ReadPrices(List.copyOf(rows), List.copyOf(held));
    }

    private static void readLine(PriceLayout layout, String line, int number, LocalDate today,
            Map<Key, List<PriceRow>> byKey, List<HeldPriceLine> held) {
        try {
            PriceRow row = layout.read(line, number);
            if (row.date().isAfter(today)) {
                held.add(HeldPriceLine.unusable(number, line, "trade_date is in the future"));
            } else if (row.date().isBefore(EARLIEST)) {
                held.add(HeldPriceLine.unusable(number, line, "trade_date is before " + EARLIEST));
            } else {
                byKey.computeIfAbsent(new Key(row.isin(), row.date()), key -> new ArrayList<>()).add(row);
            }
        } catch (IllegalArgumentException e) {
            held.add(HeldPriceLine.unusable(number, line, e.getMessage()));
        }
    }

    // Nothing says which of two different closes is right, so neither is taken.
    private static void takeOne(List<PriceRow> same, List<PriceRow> rows, List<HeldPriceLine> held) {
        PriceRow first = same.getFirst();
        if (same.stream().allMatch(row -> row.close().compareTo(first.close()) == 0)) {
            rows.add(first);
        } else {
            same.forEach(row -> held.add(HeldPriceLine.of(row, HeldPriceLine.CONFLICTING_IN_FILE)));
        }
    }

    private static String text(byte[] content) {
        if (content.length > MAX_BYTES) {
            throw new PriceFileRejectedException("the file is larger than " + MAX_BYTES + " bytes");
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
            // Spreadsheet programs start a UTF-8 file with a byte order mark.
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            throw new PriceFileRejectedException("the file is not UTF-8 text");
        }
    }
}
