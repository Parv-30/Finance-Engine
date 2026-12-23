package com.financeengine.filings.internal.extract;

import static com.financeengine.filings.internal.pdf.StatementPart.BALANCE_SHEET;
import static com.financeengine.filings.internal.pdf.StatementPart.PROFIT_AND_LOSS;

import java.util.List;

/** A hand-worked general company, in crore. Every sum in it adds up. */
final class MadeStatements {

    private MadeStatements() {
    }

    static MadePages balanceSheet() {
        return MadePages.balanceSheetHeading()
                .text("ASSETS")
                .text("Non-current assets")
                .row("(a) Property, plant and equipment", "3", "500.00", "450.00")
                .row("(b) Other non-current assets", "4", "100.00", "90.00")
                .row("Total non-current assets", "600.00", "540.00")
                .text("Current assets")
                .row("Inventories", "5", "200.00", "180.00")
                .row("Cash and cash equivalents", "6", "100.00", "80.00")
                .row("Total current assets", "300.00", "260.00")
                .row("Total assets", "900.00", "800.00")
                .text("EQUITY AND LIABILITIES")
                .text("Equity")
                .row("Equity share capital", "7", "100.00", "100.00")
                .row("Other equity", "8", "400.00", "350.00")
                .row("Total equity", "500.00", "450.00")
                .text("Liabilities")
                .text("Non-current liabilities")
                .row("Borrowings", "9", "150.00", "140.00")
                .row("Total non-current liabilities", "150.00", "140.00")
                .text("Current liabilities")
                .row("Borrowings", "10", "50.00", "60.00")
                .row("Total outstanding dues of micro enterprises", "20.00", "20.00")
                .row("Total outstanding dues of other creditors", "180.00", "130.00")
                .row("Total current liabilities", "250.00", "210.00")
                .row("Total liabilities", "400.00", "350.00")
                .row("Total equity and liabilities", "900.00", "800.00");
    }

    static MadePages profitAndLoss() {
        return MadePages.profitAndLossHeading()
                .row("I. Revenue from operations", "11", "1,000.00", "900.00")
                .row("II. Other income", "12", "50.00", "40.00")
                .row("III. Total income (I + II)", "1,050.00", "940.00")
                .row("Finance costs", "13", "20.00", "18.00")
                .row("Other expenses", "14", "780.00", "712.00")
                .row("Total expenses", "800.00", "730.00")
                .row("Profit before tax", "250.00", "210.00")
                .row("Current tax", "60.00", "50.00")
                .row("Deferred tax", "5.00", "(2.00)")
                .row("Total tax expense", "65.00", "48.00")
                .row("Profit for the year", "185.00", "162.00")
                .text("Earnings per equity share (face value of ₹10 each)")
                .row("(a) Basic (₹)", "18.50", "16.20")
                .row("(b) Diluted (₹)", "18.40", "16.10");
    }

    static List<PageText> pages(MadePages balanceSheet, MadePages profitAndLoss) {
        return List.of(balanceSheet.page(4, BALANCE_SHEET), profitAndLoss.page(5, PROFIT_AND_LOSS));
    }
}
