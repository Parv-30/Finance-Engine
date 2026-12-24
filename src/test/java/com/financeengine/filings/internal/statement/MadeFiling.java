package com.financeengine.filings.internal.statement;

import java.util.Map;

/** A small made-up XBRL filing of a general company, in crores, for the year to 31 March 2025. */
final class MadeFiling {

    private MadeFiling() {
    }

    static String sound() {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8"?>
                <xbrli:xbrl xmlns:xbrli="http://www.xbrl.org/2003/instance"
                    xmlns:iso4217="http://www.xbrl.org/2003/iso4217"
                    xmlns:in-capmkt="http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt">
                <xbrli:context id="Year"><xbrli:entity><xbrli:identifier scheme="x">1</xbrli:identifier></xbrli:entity>
                <xbrli:period><xbrli:startDate>2024-04-01</xbrli:startDate><xbrli:endDate>2025-03-31</xbrli:endDate>
                </xbrli:period></xbrli:context>
                <xbrli:context id="End"><xbrli:entity><xbrli:identifier scheme="x">1</xbrli:identifier></xbrli:entity>
                <xbrli:period><xbrli:instant>2025-03-31</xbrli:instant></xbrli:period></xbrli:context>
                <xbrli:unit id="INR"><xbrli:measure>iso4217:INR</xbrli:measure></xbrli:unit>
                """);
        Map.of("ISIN", "INE000A01010",
                "NatureOfReportStandaloneConsolidated", "Consolidated",
                "LevelOfRounding", "Crores",
                "DescriptionOfPresentationCurrency", "INR")
                .forEach((tag, value) -> fact(xml, tag, "Year", "", value));
        money(xml, "RevenueFromOperations", "Year", 1000);
        money(xml, "OtherIncome", "Year", 200);
        money(xml, "Expenses", "Year", 900);
        money(xml, "FinanceCosts", "Year", 20);
        money(xml, "ProfitBeforeTax", "Year", 300);
        money(xml, "TaxExpense", "Year", 100);
        money(xml, "ProfitLossForPeriod", "Year", 200);
        money(xml, "ProfitOrLossAttributableToOwnersOfParent", "Year", 200);
        money(xml, "Assets", "End", 1000);
        money(xml, "EquityAttributableToOwnersOfParent", "End", 600);
        money(xml, "Liabilities", "End", 400);
        money(xml, "BorrowingsNoncurrent", "End", 100);
        money(xml, "BorrowingsCurrent", "End", 50);
        return xml.append("</xbrli:xbrl>\n").toString();
    }

    private static void money(StringBuilder xml, String tag, String context, long crores) {
        fact(xml, tag, context, " unitRef=\"INR\" decimals=\"-7\"", crores + "0000000");
    }

    private static void fact(StringBuilder xml, String tag, String context, String attributes, String value) {
        xml.append("<in-capmkt:").append(tag).append(" contextRef=\"").append(context).append('"')
                .append(attributes).append('>').append(value).append("</in-capmkt:").append(tag).append(">\n");
    }
}
