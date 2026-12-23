package com.financeengine.marketdata.internal.nav.store;

import java.util.List;
import java.util.Locale;

/** Which funds are Direct Growth, from what the publisher says of them (RFC 0004, "Which funds"). */
public final class DirectGrowth {

    // Headings as the parser spaces them, in lower case.
    private static final String OPEN_ENDED = "open ended schemes";
    private static final String ETF_TYPE = "open ended schemes(exchange traded funds (etfs)";
    private static final List<String> OLD_ETF_HEADINGS = List.of(
            "open ended schemes(other scheme - gold etf)", "open ended schemes(other scheme - other etfs)");

    private DirectGrowth() {
    }

    /** Any of the three may be null, and the fund is then not Direct Growth. */
    public static boolean matches(String category, String plan, String option) {
        return isOpenEndedAndNoEtf(lower(category)) && lower(plan).contains("direct") && isGrowth(lower(option));
    }

    private static boolean isOpenEndedAndNoEtf(String heading) {
        return heading.startsWith(OPEN_ENDED) && !heading.startsWith(ETF_TYPE) && !OLD_ETF_HEADINGS.contains(heading);
    }

    // "Cumulative" is the growth option under another name.
    private static boolean isGrowth(String option) {
        return (option.contains("growth") || option.contains("cumulative"))
                && !option.contains("idcw") && !option.contains("dividend") && !option.contains("unclaimed");
    }

    private static String lower(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }
}
