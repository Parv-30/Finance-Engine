package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Asks the model which column holds which field. It is sent our description, the file's header line
 * and three of its rows, and nothing else.
 */
class ModelColumns {

    static final String INSTRUCTIONS = """
            The text is the header line and first three rows of a delimited file of mutual fund prices. \
            Say which column holds each of these fields, counting columns from 1:
            scheme_code: the publisher's whole number for the fund
            isin_growth: the ISIN of the payout or growth option
            isin_reinvestment: the ISIN of the reinvestment option
            name: the name of the scheme
            plan: the plan, such as direct or regular
            option: the option, such as growth or dividend
            nav: the net asset value, the price of one unit
            date: the date of that price
            Reply with eight lines of the form field=number, one for each field, and no column twice.""";

    private static final int MAX_ROWS = 3;
    private static final int MAX_LINE = 500;
    private static final int MAX_OUTPUT_TOKENS = 2000;
    private static final Pattern LINE = Pattern.compile("^[\\s>*`\\-]*("
            + Stream.of(Field.values()).map(Field::key).collect(Collectors.joining("|"))
            + ")[*` \\t]*=(.*?)[\\s*`,;.]*$", Pattern.MULTILINE);
    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,4}");

    private static final int MAX_CALLS = 2;

    private final LanguageModel model;
    private final RepairMemory memory;

    ModelColumns(LanguageModel model, RepairMemory memory) {
        this.model = model;
        this.memory = memory;
    }

    /**
     * Gives an earlier usable reply for the header again. Otherwise asks, never more than twice for one
     * header however often it is examined.
     *
     * @return empty if there is no usable reply and no call left
     */
    Optional<Map<Field, Integer>> ask(NavLayout layout, TableFile file) {
        String sent = Stream.concat(Stream.of(file.header()), file.rows().stream().limit(MAX_ROWS))
                .map(ModelColumns::cut)
                .collect(Collectors.joining("\n"));
        RepairMemory.Header known = memory.find(layout, file.header()).orElse(RepairMemory.Header.NEW);
        if (!known.columns().isEmpty()) {
            return Optional.of(byField(known.columns()));
        }
        String fault = known.fault();
        for (int calls = known.calls(); calls < MAX_CALLS; calls++) {
            // Our own words only: nothing of an earlier reply goes back.
            String instructions = fault == null
                    ? INSTRUCTIONS
                    : INSTRUCTIONS + "\n\nYour last reply could not be used: " + fault + ".";
            var request = new ModelRequest("nav-repair", "v1", instructions, sent, MAX_OUTPUT_TOKENS);
            Reading reading = read(reply(layout, file.header(), request, calls, fault), file.columns().size());
            fault = reading.fault();
            List<Integer> columns = Stream.of(Field.values())
                    .map(reading.columns()::get)
                    .filter(Objects::nonNull)
                    .toList();
            remember(layout, file.header(), calls + 1, fault, fault == null ? columns : List.of());
            if (fault == null) {
                return Optional.of(reading.columns());
            }
            model.discard(request);
        }
        return Optional.empty();
    }

    // A call that fails counts too. One held back by a limit was not made.
    private String reply(NavLayout layout, String header, ModelRequest request, int calls, String fault) {
        try {
            return model.ask(request).text();
        } catch (ModelUnavailableException e) {
            if (!e.retryAfter().isPositive()) {
                remember(layout, header, calls + 1, fault, List.of());
            }
            throw e;
        } catch (ModelRejectedException e) {
            // Asking the same again would not help.
            remember(layout, header, MAX_CALLS, fault, List.of());
            throw e;
        }
    }

    private void remember(NavLayout layout, String header, int calls, String fault, List<Integer> columns) {
        memory.save(layout, header, new RepairMemory.Header(calls, fault, columns, false));
    }

    private static Map<Field, Integer> byField(List<Integer> columns) {
        Map<Field, Integer> byField = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            byField.put(field, columns.get(field.ordinal()));
        }
        return byField;
    }

    private static String cut(String line) {
        return line.length() <= MAX_LINE ? line : line.substring(0, MAX_LINE);
    }

    private record Reading(Map<Field, Integer> columns, String fault) {

        static Reading failed(String fault) {
            return new Reading(Map.of(), fault);
        }
    }

    private static Reading read(String reply, int columnCount) {
        List<MatchResult> lines = LINE.matcher(reply).results().toList();
        Map<Field, Integer> columns = new EnumMap<>(Field.class);
        for (Field field : Field.values()) {
            List<String> values = lines.stream()
                    .filter(line -> line.group(1).equals(field.key()))
                    .map(line -> line.group(2).strip())
                    .toList();
            if (values.size() != 1 || !NUMBER.matcher(values.getFirst()).matches()) {
                return Reading.failed("each field needs exactly one line with one number");
            }
            int column = Integer.parseInt(values.getFirst());
            if (column < 1 || column > columnCount) {
                return Reading.failed("a column number is outside the file");
            }
            columns.put(field, column);
        }
        return new HashSet<>(columns.values()).size() == columns.size()
                ? new Reading(columns, null)
                : Reading.failed("one column was given to two fields");
    }
}
