package com.financeengine.filings.internal.xbrl;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** A small made-up filing: figures in rupees, rounded to crores, for the year to 31 March 2025. */
final class MadeXbrl {

    static final String ISIN = "INE000A01010";

    private final Map<String, String> facts = new LinkedHashMap<>();
    private String extra = "";

    static MadeXbrl consolidated() {
        MadeXbrl filing = new MadeXbrl()
                .text("ISIN", ISIN)
                .text("NatureOfReportStandaloneConsolidated", "Consolidated")
                .text("LevelOfRounding", "Crores")
                .text("DescriptionOfPresentationCurrency", "INR")
                .text("WhetherResultsAreAuditedOrUnaudited", "Audited");
        filing.money("RevenueFromOperations", "Year", 1000);
        filing.money("OtherIncome", "Year", 50);
        filing.money("Expenses", "Year", 800);
        filing.money("FinanceCosts", "Year", 20);
        filing.money("DepreciationDepletionAndAmortisationExpense", "Year", 30);
        filing.money("ExceptionalItemsBeforeTax", "Year", -10);
        filing.money("ProfitBeforeTax", "Year", 240);
        filing.money("TaxExpense", "Year", 60);
        filing.money("ShareOfProfitLossOfAssociatesAndJointVenturesAccountedForUsingEquityMethod", "Year", 15);
        filing.money("ProfitLossForPeriod", "Year", 195);
        filing.money("ProfitOrLossAttributableToOwnersOfParent", "Year", 180);
        filing.fact("BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations", "Year", "PerShare", "18.00");
        filing.fact("DilutedEarningsLossPerShareFromContinuingAndDiscontinuedOperations", "Year", "PerShare", "17.90");
        filing.fact("FaceValueOfEquityShareCapital", "Year", "PerShare", "10");
        filing.money("CashFlowsFromUsedInOperatingActivities", "Year", 210);
        filing.money("Assets", "End", 2000);
        filing.money("EquityAttributableToOwnersOfParent", "End", 900);
        filing.money("NonControllingInterest", "End", 100);
        filing.money("Liabilities", "End", 1000);
        filing.money("BorrowingsNoncurrent", "End", 300);
        filing.money("BorrowingsCurrent", "End", 40);
        filing.money("CashAndCashEquivalents", "End", 120);
        // The last quarter on its own, which is not the year.
        filing.money("RevenueFromOperations", "Quarter", 260);
        return filing;
    }

    /** A consolidated filing in the banking layout, which has no Liabilities or equity total. */
    static MadeXbrl bank() {
        MadeXbrl filing = new MadeXbrl()
                .text("ISIN", ISIN)
                .text("NatureOfReportStandaloneConsolidated", "Consolidated")
                .text("LevelOfRounding", "Crores")
                .text("DescriptionOfPresentationCurrency", "INR")
                .text("WhetherResultsAreAuditedOrUnaudited", "Audited");
        filing.money("InterestEarned", "Year", 1000);
        filing.money("OtherIncome", "Year", 200);
        filing.money("InterestExpended", "Year", 500);
        filing.money("ExpenditureExcludingProvisionsAndContingencies", "Year", 800);
        filing.money("ProvisionsOtherThanTaxAndContingencies", "Year", 100);
        filing.money("ExceptionalItems", "Year", -20);
        filing.money("ProfitLossFromOrdinaryActivitiesBeforeTax", "Year", 280);
        filing.money("TaxExpense", "Year", 70);
        filing.money("ProfitLossForThePeriod", "Year", 210);
        filing.money("ProfitLossAfterTaxesMinorityInterestAndShareOfProfitLossOfAssociates", "Year", 195);
        filing.money("PaidUpValueOfEquityShareCapital", "Year", 100);
        filing.fact("FaceValueOfEquityShareCapital", "Year", "PerShare", "10");
        filing.fact("BasicEarningsPerShareAfterExtraordinaryItems", "Year", "PerShare", "19.50");
        filing.fact("DilutedEarningsPerShareAfterExtraordinaryItems", "Year", "PerShare", "19.40");
        filing.fact("PercentageOfGrossNpa", "Year", "Pure", "0.0141");
        filing.fact("PercentageOfNpa", "Year", "Pure", "0.0037");
        filing.money("GrossNonPerformingAssets", "Year", 28);
        filing.fact("NonPerformingAssets", "Year", "INR", "74000000");
        filing.money("Capital", "End", 100);
        filing.money("ReservesAndSurplus", "End", 800);
        // Equal to the reserves above: they hold nothing but the owners' share.
        filing.money("ReserveExcludingRevaluationReserves", "Year", 800);
        filing.money("Deposits", "End", 3000);
        filing.money("Borrowings", "End", 500);
        filing.money("OtherLiabilitiesAndProvisions", "End", 600);
        filing.money("Advances", "End", 2000);
        filing.money("Assets", "End", 5000);
        return filing;
    }

    MadeXbrl text(String tag, String value) {
        facts.put(tag + "/Year", element(tag, "Year", "", value));
        return this;
    }

    MadeXbrl money(String tag, String context, long crores) {
        return fact(tag, context, "INR", crores == 0 ? "0" : crores + "0000000");
    }

    MadeXbrl fact(String tag, String context, String unit, String value) {
        facts.put(tag + "/" + context, element(tag, context, " unitRef=\"" + unit + "\" decimals=\"-7\"", value));
        return this;
    }

    /** A fact with no unitRef, as older bank files give some. */
    MadeXbrl unitless(String tag, String context, String value) {
        facts.put(tag + "/" + context, element(tag, context, "", value));
        return this;
    }

    MadeXbrl without(String tag) {
        facts.keySet().removeIf(key -> key.startsWith(tag + "/"));
        return this;
    }

    /** Raw XML placed after the facts. */
    MadeXbrl with(String xml) {
        extra += xml;
        return this;
    }

    private static String element(String tag, String context, String attributes, String value) {
        return "<in-capmkt:" + tag + " contextRef=\"" + context + "\"" + attributes + ">" + value
                + "</in-capmkt:" + tag + ">\n";
    }

    static String duration(String id, String from, String to, String dimension) {
        return context(id, "<xbrli:startDate>" + from + "</xbrli:startDate><xbrli:endDate>" + to
                + "</xbrli:endDate>", dimension);
    }

    private static String context(String id, String period, String dimension) {
        return "<xbrli:context id=\"" + id + "\"><xbrli:entity><xbrli:identifier scheme=\"x\">1</xbrli:identifier>"
                + dimension + "</xbrli:entity><xbrli:period>" + period + "</xbrli:period></xbrli:context>\n";
    }

    String xml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<xbrli:xbrl xmlns:xbrli=\"http://www.xbrl.org/2003/instance\""
                + " xmlns:iso4217=\"http://www.xbrl.org/2003/iso4217\""
                + " xmlns:xbrldi=\"http://xbrl.org/2006/xbrldi\""
                + " xmlns:in-capmkt=\"http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt\">\n"
                + duration("Year", "2024-04-01", "2025-03-31", "")
                + duration("Quarter", "2025-01-01", "2025-03-31", "")
                + duration("Segment", "2024-04-01", "2025-03-31",
                        "<xbrli:segment><xbrldi:explicitMember dimension=\"a\">b</xbrldi:explicitMember></xbrli:segment>")
                + context("End", "<xbrli:instant>2025-03-31</xbrli:instant>", "")
                + context("Start", "<xbrli:instant>2024-03-31</xbrli:instant>", "")
                + "<xbrli:unit id=\"INR\"><xbrli:measure>iso4217:INR</xbrli:measure></xbrli:unit>\n"
                + "<xbrli:unit id=\"Pure\"><xbrli:measure>xbrli:pure</xbrli:measure></xbrli:unit>\n"
                + "<xbrli:unit id=\"USD\"><xbrli:measure>iso4217:USD</xbrli:measure></xbrli:unit>\n"
                + "<xbrli:unit id=\"PerShare\"><xbrli:divide><xbrli:unitNumerator><xbrli:measure>iso4217:INR"
                + "</xbrli:measure></xbrli:unitNumerator><xbrli:unitDenominator><xbrli:measure>xbrli:shares"
                + "</xbrli:measure></xbrli:unitDenominator></xbrli:divide></xbrli:unit>\n"
                + String.join("", facts.values()) + extra + "</xbrli:xbrl>\n";
    }

    InputStream stream() {
        return stream(xml());
    }

    static InputStream stream(String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }
}
