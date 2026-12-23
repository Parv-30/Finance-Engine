package com.financeengine.research.internal.ranking;

import com.financeengine.research.api.FundGroup;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The categories of each group and the headings that mean them (RFC 0004, "Which funds"). */
final class FundCategories {

    record Category(FundGroup group, String name) {
    }

    private static final String WRAPPER = "Open Ended Schemes(";

    private static final Map<String, Category> BY_HEADING = new HashMap<>();
    private static final Map<FundGroup, List<String>> NAMES = new HashMap<>();

    static {
        equity();
        hybrid();
        debt();
        indexAndOther();
    }

    private FundCategories() {
    }

    /** {@code heading} is the whole heading line. Empty if it is in no list. */
    static Optional<Category> of(String heading) {
        if (!heading.startsWith(WRAPPER) || !heading.endsWith(")")) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_HEADING.get(heading.substring(WRAPPER.length(), heading.length() - 1)));
    }

    /** In the order of the RFC. */
    static List<String> names(FundGroup group) {
        return List.copyOf(NAMES.get(group));
    }

    private static void add(FundGroup group, String name, String... headings) {
        NAMES.computeIfAbsent(group, any -> new ArrayList<>()).add(name);
        for (String heading : headings) {
            BY_HEADING.put(heading, new Category(group, name));
        }
    }

    private static void equity() {
        for (String name : List.of("Large Cap", "Large & Mid Cap", "Mid Cap", "Small Cap", "Multi Cap",
                "Flexi Cap", "Focused", "Value", "Contra", "Dividend Yield")) {
            bothTypes(FundGroup.EQUITY, "Equity", name);
        }
        add(FundGroup.EQUITY, "ELSS", "Equity Scheme - ELSS", "Equity Schemes - ELSS- Tax Saver Fund");
        add(FundGroup.EQUITY, "Sectoral and Thematic", "Equity Scheme - Sectoral/ Thematic",
                "Equity Schemes - Sectoral Fund", "Equity Schemes - Thematic Fund");
    }

    private static void hybrid() {
        for (String name : List.of("Aggressive Hybrid", "Conservative Hybrid", "Balanced Hybrid", "Arbitrage")) {
            bothTypes(FundGroup.HYBRID, "Hybrid", name);
        }
        add(FundGroup.HYBRID, "Balanced Advantage", "Hybrid Scheme - Dynamic Asset Allocation or Balanced Advantage",
                "Hybrid Schemes - Balanced Advantage Fund/ Dynamic Asset Allocation");
        add(FundGroup.HYBRID, "Multi Asset Allocation", "Hybrid Scheme - Multi Asset Allocation",
                "Hybrid Schemes - Multi Asset Allocation Fund");
        add(FundGroup.HYBRID, "Equity Savings", "Hybrid Scheme - Equity Savings",
                "Hybrid Schemes - Equity Savings Fund");
    }

    private static void debt() {
        debt("Overnight", "Overnight Fund", "Overnight Fund");
        debt("Liquid", "Liquid Fund", "Liquid Fund");
        debt("Ultra Short", "Ultra Short Duration Fund", "Ultra Short Term Fund");
        debt("Low Duration", "Low Duration Fund", "Ultra Short to Short Term Fund");
        debt("Money Market", "Money Market Fund", "Money Market Fund");
        debt("Short Term", "Short Duration Fund", "Short Term Fund");
        debt("Medium Term", "Medium Duration Fund", "Medium Term Fund");
        debt("Medium to Long Term", "Medium to Long Duration Fund", "Medium to Long Term Fund");
        debt("Long Term", "Long Duration Fund", "Long Term Fund");
        debt("Dynamic", "Dynamic Bond", "Dynamic Term Fund");
        debt("Corporate Bond", "Corporate Bond Fund", "Corporate Bond Fund");
        debt("Credit Risk", "Credit Risk Fund", "Credit Risk Fund");
        debt("Banking and PSU", "Banking and PSU Fund", "Banking and PSU Debt Fund");
        debt("Gilt", "Gilt Fund", "Gilt Fund");
        debt("10-year Gilt", null, "10-year Constant Maturity Gilt Fund");
        debt("Floating Rate", null, "Floating Interest Rates Fund");
        debt("Sectoral Debt", null, "Sectoral Fund");
    }

    private static void indexAndOther() {
        FundGroup group = FundGroup.INDEX_AND_OTHER;
        add(group, "Index Funds", "Other Scheme - Index Funds", "Index Funds - Equity Funds",
                "Index Funds - Debt Funds", "Index Funds - Hybrid Fund");
        add(group, "Fund of Funds (Domestic)", "Other Scheme - FoF Domestic",
                "Fund of Funds Scheme (Domestic) - Fund of Funds Scheme (Domestic)");
        add(group, "Fund of Funds (Overseas)", "Other Scheme - FoF Overseas",
                "Overseas Fund of Funds - Fund of Funds investing overseas");
        add(group, "Retirement", "Solution Oriented Scheme - Retirement Fund",
                "Solution Oriented Schemes ** - Retirement Fund");
        // the publisher writes a curly apostrophe
        add(group, "Children\u2019s", "Solution Oriented Scheme - Children\u2019s Fund",
                "Children\u2019s Fund - Childrens' Fund");
        for (int years : new int[] {5, 10, 15, 30}) {
            add(group, "Life Cycle " + years + " Years",
                    "Life Cycle Funds - Life Cycle Fund with Maturity of " + years + " Years");
        }
    }

    /** The old and the new name of the type, each with "name Fund". */
    private static void bothTypes(FundGroup group, String type, String name) {
        add(group, name, type + " Scheme - " + name + " Fund", type + " Schemes - " + name + " Fund");
    }

    /** {@code oldName} is null for a category only the new headings have. */
    private static void debt(String name, String oldName, String newName) {
        String newHeading = "Income/Debt Oriented Schemes - " + newName;
        if (oldName == null) {
            add(FundGroup.DEBT, name, newHeading);
        } else {
            add(FundGroup.DEBT, name, "Debt Scheme - " + oldName, newHeading);
        }
    }
}
