package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.marketdata.internal.nav.profile.ReadingProfile;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The eight fields of a NAV line, in the order of {@link ReadingProfile.Columns}. */
enum Field {

    SCHEME_CODE("Scheme Code"),
    ISIN_GROWTH("ISIN Div Payout/ ISIN Growth"),
    ISIN_REINVESTMENT("ISIN Div Reinvestment"),
    NAME("Scheme Name"),
    PLAN("Plan"),
    OPTION("Option"),
    NAV("Net Asset Value"),
    DATE("Date");

    private final String heading;

    Field(String heading) {
        this.heading = heading;
    }

    String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Whether a column heading is the publisher's own name of this field, however it is spaced. */
    boolean isHeadedBy(String text) {
        return plain(heading).equals(plain(text));
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** @param columns the column of each field, all eight, counted from 1 */
    static ReadingProfile.Columns columns(Map<Field, Integer> columns) {
        List<Integer> in = Arrays.stream(values()).map(columns::get).toList();
        return new ReadingProfile.Columns(in.get(0), in.get(1), in.get(2), in.get(3), in.get(4), in.get(5),
                in.get(6), in.get(7));
    }
}
