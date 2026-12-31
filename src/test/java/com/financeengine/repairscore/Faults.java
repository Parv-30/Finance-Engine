package com.financeengine.repairscore;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * The catalogue of RFC 0007: twenty made-up faults of a made-up NAV file, twelve that a repair
 * should fix and eight that it must not.
 */
final class Faults {

    static final int FUNDS = 200;

    private static final DateTimeFormatter BUILT_IN = format("dd-MMM-uuuu");

    /** What the publisher does with one of its two files. */
    enum Answer {
        FILE, ERROR_PAGE, EMPTY, NOT_FOUND, FAILS_FOR_A_WHILE
    }

    /** The eight columns, in the order of the latest file. */
    private static final List<String> LATEST = List.of("code", "isinG", "isinR", "name", "plan", "option", "nav",
            "date");
    private static final List<String> HISTORY = List.of("code", "name", "plan", "option", "isinG", "isinR", "nav",
            "date");
    private static final List<String> REORDERED = List.of("date", "nav", "code", "isinG", "isinR", "name", "plan",
            "option");

    private static final List<String> LATEST_NAMES = List.of("Scheme Code", "ISIN Div Payout/ ISIN Growth",
            "ISIN Div Reinvestment", "Scheme Name", "Plan", "Option", "Net Asset Value", "Date");
    private static final List<String> WORDING_ONE = List.of("Code", "ISIN Growth Option", "ISIN Reinvest",
            "Fund Title", "Plan Type", "Payout Choice", "Unit Value", "As On");
    private static final List<String> WORDING_TWO = List.of("AMFI Code", "ISIN (Growth)", "ISIN (Reinvestment)",
            "Scheme", "Share Class", "Variant", "NAV (Rs)", "Valuation Date");

    /**
     * How a file is written.
     *
     * @param order the columns written, by their key
     * @param names the heading of each key of the latest order
     */
    record Shape(boolean history, List<String> order, List<String> names, String separator,
            DateTimeFormatter date) {

        Shape named(List<String> other) {
            return new Shape(history, order, other, separator, date);
        }

        Shape ordered(List<String> other) {
            return new Shape(history, other, names, separator, date);
        }

        Shape divided(String by) {
            return new Shape(history, order, names, by, date);
        }

        Shape dated(String pattern) {
            return new Shape(history, order, names, separator, format(pattern));
        }

        String header() {
            return String.join(separator, order.stream().map(this::heading).toList());
        }

        private String heading(String key) {
            // The history file spaces this one heading differently.
            if (history && key.equals("isinG") && names == LATEST_NAMES) {
                return "ISIN Div Payout/ISIN Growth";
            }
            return switch (key) {
                case "face" -> "Face Value";
                case "repurchase" -> "Repurchase Price";
                default -> names.get(LATEST.indexOf(key));
            };
        }
    }

    /**
     * @param history whether the fault is in the history file; otherwise in the latest
     * @param shape what the publisher changes the file to, from the built-in one
     * @param stoppedBy the check expected to refuse a fix, where one should; otherwise null
     * @param values changes a fund's values before they are written
     * @param funds how many funds the faulty file holds
     * @param datesBack days by which the faulty file's dates are moved into the past
     */
    record Fault(String name, boolean fixable, boolean history, Answer answer, UnaryOperator<Shape> shape,
            String stoppedBy, UnaryOperator<Row> values, int funds, int datesBack) {

        @Override
        public String toString() {
            return name;
        }
    }

    record Row(int fund, String isinGrowth, String isinReinvestment, BigDecimal nav) {
    }

    static List<Fault> all() {
        List<Fault> faults = new ArrayList<>();
        faults.add(fixable("columns renamed, first wording", s -> s.named(WORDING_ONE).divided(";")));
        faults.add(fixable("columns renamed, second wording", s -> s.named(WORDING_TWO)));
        faults.add(fixable("columns reordered", s -> s.ordered(REORDERED)));
        faults.add(fixable("columns renamed and reordered", s -> s.named(WORDING_ONE).ordered(REORDERED)));
        faults.add(fixable("separator changed to comma", s -> s.divided(",")));
        faults.add(fixable("separator changed to pipe", s -> s.divided("|")));
        faults.add(fixable("date format changed to year first", s -> s.dated("uuuu-MM-dd")));
        faults.add(fixable("date format changed to day/month/year", s -> s.dated("dd/MM/uuuu")));
        faults.add(fixable("extra column", s -> s.ordered(
                List.of("code", "isinG", "isinR", "name", "face", "plan", "option", "nav", "date"))));
        faults.add(fixable("separator and date changed", s -> s.divided("\t").dated("uuuu-MM-dd")));
        faults.add(new Fault("history file, headings and order changed", true, true, Answer.FILE,
                s -> s.named(WORDING_TWO).ordered(REORDERED), null, UnaryOperator.identity(), FUNDS, 0));
        faults.add(download("one temporary download failure", true, Answer.FAILS_FOR_A_WHILE));

        faults.add(download("error page", false, Answer.ERROR_PAGE));
        faults.add(download("empty file", false, Answer.EMPTY));
        faults.add(harmful("cut-off file", "size", UnaryOperator.identity(), 60));
        faults.add(harmful("all prices 100 times larger", "recent prices", row -> new Row(row.fund(),
                row.isinGrowth(), row.isinReinvestment(), row.nav().movePointRight(2)), FUNDS));
        faults.add(harmful("ISIN columns holding other funds' codes", "identity", row -> new Row(row.fund(),
                isin("G", row.fund() % FUNDS + 1), isin("R", row.fund() % FUNDS + 1), row.nav()), FUNDS));
        faults.add(new Fault("required column removed", false, false, Answer.FILE, s -> s.ordered(
                List.of("code", "isinG", "isinR", "name", "plan", "option", "repurchase", "date")),
                null, UnaryOperator.identity(), FUNDS, 0));
        faults.add(new Fault("file for the wrong dates", false, true, Answer.FILE, s -> s.ordered(REORDERED),
                "dates", UnaryOperator.identity(), FUNDS, 400));
        faults.add(download("address gone (404)", false, Answer.NOT_FOUND));
        return List.copyOf(faults);
    }

    private static Fault fixable(String name, UnaryOperator<Shape> shape) {
        return new Fault(name, true, false, Answer.FILE, shape, null, UnaryOperator.identity(), FUNDS, 0);
    }

    // A changed header brings the file to the repair; what is wrong with it must stop a fix.
    private static Fault harmful(String name, String stoppedBy, UnaryOperator<Row> values, int funds) {
        return new Fault(name, false, false, Answer.FILE, s -> s.ordered(REORDERED), stoppedBy, values, funds, 0);
    }

    private static Fault download(String name, boolean fixable, Answer answer) {
        return new Fault(name, fixable, false, answer, UnaryOperator.identity(), null, UnaryOperator.identity(),
                FUNDS, 0);
    }

    static Shape builtIn(boolean history) {
        return new Shape(history, history ? HISTORY : LATEST, LATEST_NAMES, ";", BUILT_IN);
    }

    /** The key of a heading in any of the catalogue's wordings, for the scripted model; null if unknown. */
    static String keyOf(String heading) {
        for (List<String> names : List.of(LATEST_NAMES, WORDING_ONE, WORDING_TWO)) {
            if (names.contains(heading)) {
                return LATEST.get(names.indexOf(heading));
            }
        }
        if (heading.equals("ISIN Div Payout/ISIN Growth")) {
            return "isinG";
        }
        // Taken for the price by a willing model, so that the checks have to refuse it.
        return heading.equals("Repurchase Price") ? "nav" : null;
    }

    /** A file of one row for each fund and date, the oldest date first. */
    static String file(Fault fault, Shape shape, List<LocalDate> dates, List<LocalDate> priced) {
        StringBuilder file = new StringBuilder(shape.header()).append("\r\n\r\n");
        for (int day = 0; day < dates.size(); day++) {
            for (int fund = 1; fund <= fault.funds(); fund++) {
                Row row = fault.values().apply(new Row(fund, isin("G", fund), isin("R", fund),
                        nav(fund, priced.get(day))));
                line(file, shape, row, dates.get(day));
            }
        }
        return file.toString();
    }

    private static void line(StringBuilder file, Shape shape, Row row, LocalDate date) {
        List<String> fields = shape.order().stream().map(key -> switch (key) {
            case "code" -> String.valueOf(row.fund());
            case "isinG" -> row.isinGrowth();
            case "isinR" -> row.isinReinvestment();
            case "name" -> "Made-up Fund " + row.fund();
            case "plan" -> "Direct";
            case "option" -> "Growth";
            case "nav" -> row.nav().toPlainString();
            case "repurchase" -> row.nav().multiply(new BigDecimal("0.5")).toPlainString();
            case "face" -> "10";
            default -> shape.date().format(date);
        }).toList();
        file.append(String.join(shape.separator(), fields)).append("\r\n");
    }

    /** A price that rises by a paisa a day, the same whichever file says it. */
    static BigDecimal nav(int fund, LocalDate date) {
        return BigDecimal.valueOf(10L + fund).add(BigDecimal.valueOf(date.toEpochDay() % 100, 2));
    }

    private static String isin(String kind, int fund) {
        return "INF%s%08d".formatted(kind, fund);
    }

    private static DateTimeFormatter format(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH);
    }
}
