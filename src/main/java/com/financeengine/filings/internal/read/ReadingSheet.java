package com.financeengine.filings.internal.read;

import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.internal.acceptance.AutoAcceptance;
import com.financeengine.filings.internal.statement.PdfStatements;
import com.financeengine.filings.internal.statement.StatementSheet;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A reading in the sheet format. Only codes, numbers and dates of ours are written, never the file's
 * text, so that nothing in it can act as a formula when the sheet is opened.
 */
final class ReadingSheet {

    private ReadingSheet() {
    }

    // The ways a problem or a reason names the one item it is about.
    private static final Pattern OF_ONE_ITEM = Pattern.compile(
            "([a-z_]+)(?:: .*| differs from the accepted figures| differs from another reading)");
    private static final Pattern MISSING = Pattern.compile("[a-z_]+ is missing");

    /**
     * The items that the problems of a reading and the hold reasons of its statement cast doubt on.
     * Empty if any of them is a doubt that is not about single figures: then none can be trusted.
     * A wording not known here counts as such a doubt.
     */
    static Optional<Set<Item>> doubted(List<String> reasons) {
        Set<Item> doubted = EnumSet.noneOf(Item.class);
        for (String reason : reasons) {
            if (reason.equals(PdfStatements.OWNER_DECIDES) || MISSING.matcher(reason).matches()
                    || AutoAcceptance.castsNoDoubt(reason)) {
                continue;
            }
            Matcher named = OF_ONE_ITEM.matcher(reason);
            Optional<Item> item = named.matches() ? item(named.group(1)) : Optional.empty();
            if (item.isEmpty()) {
                return Optional.empty();
            }
            doubted.add(item.get());
        }
        return Optional.of(doubted);
    }

    private static Optional<Item> item(String code) {
        return Arrays.stream(Item.values())
                .filter(item -> item.name().toLowerCase(Locale.ROOT).equals(code))
                .findFirst();
    }

    /** One line for each item that was read without a doubt; empty if there is none. */
    static List<ReadLine> figures(List<ReadLine> lines, Set<Item> doubted) {
        Map<Item, ReadLine> byItem = lines.stream()
                .filter(line -> line.item() != null && line.value() != null && line.problem() == null
                        && !doubted.contains(line.item()))
                .collect(Collectors.toMap(ReadLine::item, Function.identity(), (first, more) -> first,
                        () -> new EnumMap<>(Item.class)));
        return List.copyOf(byItem.values());
    }

    /** @param figures as {@link #figures} gives them */
    static String write(ReadRecord read, String isin, String sha256, List<ReadLine> figures) {
        // Per share values and counts are unscaled, and say nothing of the statement's unit.
        BigDecimal unitScale = figures.stream()
                .filter(line -> com.financeengine.filings.internal.statement.Item.valueOf(line.item().name())
                        .kind() == com.financeengine.filings.internal.statement.Item.Kind.MONEY)
                .map(ReadLine::unitScale)
                .findFirst()
                .orElse(BigDecimal.ONE);
        StringBuilder sheet = new StringBuilder(StatementSheet.HEADER).append('\n');
        for (ReadLine line : figures) {
            // Whether it is audited is not read, and the publication date is the document's.
            sheet.append(String.join(",", isin, read.periodEnd().toString(), read.basis().name(), "unknown",
                    unitScale.stripTrailingZeros().toPlainString(), line.item().name().toLowerCase(Locale.ROOT),
                    line.value().toPlainString(), String.valueOf(line.page()), sha256, ""))
                    .append('\n');
        }
        return sheet.toString();
    }
}
