package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Whether a new reading of a file agrees with what is stored. The thresholds are constants, so that
 * no setting and no patch can loosen them.
 */
class Verification {

    private static final int SAME_ISINS_PERCENT = 99;
    private static final int SAME_PRICES_PERCENT = 99;
    private static final int RECENT_PERCENT = 95;
    // Lower than the others, as funds are renamed.
    private static final int SAME_NAMES_PERCENT = 95;
    // Of the stored funds in a latest file, how many must be dated no earlier than their stored price.
    private static final int NOT_OLDER_PERCENT = 99;
    private static final BigDecimal MAX_MOVE = new BigDecimal("0.20");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int SAMPLES = 5;

    private final StoredNavs stored;
    private final NavChecks limits;

    Verification(StoredNavs stored, NavChecks limits) {
        this.stored = stored;
        this.limits = limits;
    }

    /** @param passed how many of {@code of} agree */
    record Check(String name, int passed, int of, boolean ok) {
    }

    /** A fund's last stored price beside its newly read one. */
    record Sample(int schemeCode, String name, LocalDate storedDate, String storedNav, LocalDate newDate,
            String newNav) {
    }

    /** @param comparable false if nothing stored could be compared with a price of the file */
    record Result(List<Check> checks, List<Sample> samples, boolean comparable) {
    }

    /**
     * @param from with {@code through}, the dates a history file was asked for; null if not known
     * @param others the numbers of each other column, any of which might be the price instead
     */
    Result verify(ParsedNavFile file, LocalDate today, LocalDate from, LocalDate through,
            List<Map<StoredNavs.Key, BigDecimal>> others) {
        List<NavRow> rows = file.rows();
        Map<Integer, StoredNavs.Fund> funds =
                stored.funds(rows.stream().map(NavRow::schemeCode).collect(Collectors.toSet()));
        Map<StoredNavs.Key, BigDecimal> prices =
                stored.prices(rows.stream().map(Verification::key).collect(Collectors.toSet()));
        // Each stored fund's newest price in the file.
        Map<Integer, NavRow> newest = new TreeMap<>(rows.stream()
                .filter(row -> funds.containsKey(row.schemeCode()) && row.nav().signum() > 0)
                .collect(Collectors.toMap(NavRow::schemeCode, row -> row,
                        (one, other) -> other.date().isAfter(one.date()) ? other : one)));

        List<NavRow> known = rows.stream().filter(row -> funds.containsKey(row.schemeCode())).toList();
        List<NavRow> sameDate = rows.stream().filter(row -> prices.containsKey(key(row))).toList();
        Set<Integer> withSameDate = sameDate.stream().map(NavRow::schemeCode).collect(Collectors.toSet());
        List<NavRow> recent = newest.values().stream()
                .filter(row -> !withSameDate.contains(row.schemeCode())).toList();

        Predicate<NavRow> inRange = row -> !row.date().isAfter(today)
                && (file.layout() != NavLayout.HISTORY || (from == null || !row.date().isBefore(from))
                        && (through == null || !row.date().isAfter(through)));

        // A history file is older than the stored prices; its dates are held to the range asked for.
        List<NavRow> dated = file.layout() == NavLayout.LATEST ? List.copyOf(newest.values()) : List.of();
        long alsoFitting = others.stream().filter(column -> fitsAsPrice(column, funds, prices)).count();

        List<Check> checks = List.of(
                size(file),
                held(file, today, funds, prices),
                share("identity", known, row -> sameIsins(row, funds.get(row.schemeCode())), SAME_ISINS_PERCENT),
                share("names", known, row -> sameNames(row, funds.get(row.schemeCode())), SAME_NAMES_PERCENT),
                share("prices", sameDate, row -> row.nav().compareTo(prices.get(key(row))) == 0,
                        SAME_PRICES_PERCENT),
                share("recent prices", recent, row -> isNear(row.nav(), funds.get(row.schemeCode()).lastNav()),
                        RECENT_PERCENT),
                share("dates", rows, inRange, 100),
                share("new dates", dated, row -> !row.date().isBefore(funds.get(row.schemeCode()).lastDate()),
                        NOT_OLDER_PERCENT),
                new Check("price column", 1, 1 + (int) alsoFitting, alsoFitting == 0));
        List<Sample> samples = newest.values().stream().limit(SAMPLES)
                .map(row -> sample(row, funds.get(row.schemeCode())))
                .toList();
        boolean comparable = !known.isEmpty() && !(sameDate.isEmpty() && recent.isEmpty());
        return new Result(checks, samples, comparable);
    }

    // Whether numbers would pass the two price checks as this reading's prices do.
    private static boolean fitsAsPrice(Map<StoredNavs.Key, BigDecimal> numbers,
            Map<Integer, StoredNavs.Fund> funds, Map<StoredNavs.Key, BigDecimal> prices) {
        List<StoredNavs.Key> sameDate = numbers.keySet().stream().filter(prices::containsKey).toList();
        Set<Integer> withSameDate = sameDate.stream().map(StoredNavs.Key::schemeCode).collect(Collectors.toSet());
        Map<Integer, StoredNavs.Key> newest = numbers.keySet().stream()
                .filter(key -> funds.containsKey(key.schemeCode()) && !withSameDate.contains(key.schemeCode()))
                .collect(Collectors.toMap(StoredNavs.Key::schemeCode, key -> key,
                        (one, other) -> other.date().isAfter(one.date()) ? other : one));
        long equal = sameDate.stream().filter(key -> numbers.get(key).compareTo(prices.get(key)) == 0).count();
        long near = newest.values().stream()
                .filter(key -> isNear(numbers.get(key), funds.get(key.schemeCode()).lastNav()))
                .count();
        return !(sameDate.isEmpty() && newest.isEmpty())
                && isEnough(equal, sameDate.size(), SAME_PRICES_PERCENT)
                && isEnough(near, newest.size(), RECENT_PERCENT);
    }

    private Check size(ParsedNavFile file) {
        int needed = file.layout() == NavLayout.LATEST ? Math.max(limits.minLatestRows(), 1) : 1;
        return new Check("size", file.dataRows(), needed, file.dataRows() >= needed);
    }

    // The rows a load would hold: unreadable, future, differing, conflicting, or a zero after a price.
    private Check held(ParsedNavFile file, LocalDate today, Map<Integer, StoredNavs.Fund> funds,
            Map<StoredNavs.Key, BigDecimal> prices) {
        Map<StoredNavs.Key, Set<BigDecimal>> unstored = file.rows().stream()
                .filter(row -> row.nav().signum() > 0 && !prices.containsKey(key(row)))
                .collect(Collectors.groupingBy(Verification::key,
                        Collectors.mapping(row -> row.nav().stripTrailingZeros(), Collectors.toSet())));
        long held = file.unreadable().size() + file.rows().stream().filter(row -> {
            BigDecimal known = prices.get(key(row));
            StoredNavs.Fund fund = funds.get(row.schemeCode());
            return row.date().isAfter(today)
                    || known != null && known.compareTo(row.nav()) != 0
                    || unstored.getOrDefault(key(row), Set.of()).size() > 1
                    || row.nav().signum() == 0 && fund != null && fund.lastDate().isBefore(row.date());
        }).count();
        boolean ok = BigDecimal.valueOf(held).multiply(HUNDRED)
                .compareTo(limits.maxHeldPercent().multiply(BigDecimal.valueOf(file.dataRows()))) <= 0;
        return new Check("held rows", file.dataRows() - (int) held, file.dataRows(), ok);
    }

    private static Check share(String name, List<NavRow> rows, Predicate<NavRow> agrees, int percent) {
        int passed = (int) rows.stream().filter(agrees).count();
        return new Check(name, passed, rows.size(), isEnough(passed, rows.size(), percent));
    }

    private static boolean isEnough(long passed, int of, int percent) {
        return passed * 100 >= (long) percent * of;
    }

    private static boolean sameIsins(NavRow row, StoredNavs.Fund fund) {
        return Objects.equals(row.isinGrowth(), fund.isinGrowth())
                && Objects.equals(row.isinReinvestment(), fund.isinReinvestment());
    }

    private static boolean sameNames(NavRow row, StoredNavs.Fund fund) {
        return plain(row.name()).equals(plain(fund.name()))
                && plain(row.plan()).equals(plain(fund.plan()))
                && plain(row.option()).equals(plain(fund.option()));
    }

    // Without regard to case and spacing. A missing plan or option is stored as null.
    private static String plain(String text) {
        return text == null ? "" : text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static boolean isNear(BigDecimal nav, BigDecimal last) {
        return nav.subtract(last).abs().compareTo(last.multiply(MAX_MOVE)) <= 0;
    }

    private static Sample sample(NavRow row, StoredNavs.Fund fund) {
        return new Sample(row.schemeCode(), fund.name(), fund.lastDate(), fund.lastNav().toPlainString(),
                row.date(), row.nav().toPlainString());
    }

    private static StoredNavs.Key key(NavRow row) {
        return new StoredNavs.Key(row.schemeCode(), row.date());
    }
}
