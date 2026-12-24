package com.financeengine.filings.internal.xbrl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.Check;
import com.financeengine.filings.internal.statement.Hold;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.SheetStatement;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class XbrlReaderTest {

    private static XbrlStatement read(MadeXbrl filing) throws IOException {
        List<XbrlStatement> statements = XbrlReader.read(filing.stream());
        assertThat(statements).hasSize(1);
        return statements.get(0);
    }

    private static List<Hold> holds(XbrlStatement statement) {
        return statement.holds(ReportingKind.GENERAL, Optional.empty());
    }

    private static void assertFigure(XbrlStatement statement, Item item, String expected) {
        assertThat(statement.statement().figures()).containsKey(item);
        assertThat(statement.statement().figures().get(item).value())
                .as(item.code())
                .isEqualByComparingTo(new BigDecimal(expected));
    }

    @Test
    void readsTheYearOfAConsolidatedFiling() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated();

        XbrlStatement read = read(filing);

        SheetStatement statement = read.statement();
        assertThat(statement.isin()).isEqualTo(MadeXbrl.ISIN);
        assertThat(statement.periodEnd()).isEqualTo(LocalDate.of(2025, 3, 31));
        assertThat(statement.basis()).isEqualTo(Basis.CONSOLIDATED);
        assertThat(statement.audited()).isTrue();
        assertThat(statement.unitScale()).isEqualByComparingTo("10000000");
        assertThat(statement.publishedOn()).isNull();
        assertThat(statement.documentSha256()).isEqualTo(HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(filing.stream().readAllBytes())));
        assertFigure(read, Item.REVENUE, "1000");
        assertFigure(read, Item.OTHER_INCOME, "50");
        assertFigure(read, Item.TOTAL_EXPENSES, "800");
        assertFigure(read, Item.FINANCE_COSTS, "20");
        assertFigure(read, Item.DEPRECIATION, "30");
        assertFigure(read, Item.EXCEPTIONAL_ITEMS, "-10");
        assertFigure(read, Item.PROFIT_BEFORE_TAX, "240");
        assertFigure(read, Item.TAX, "60");
        assertFigure(read, Item.OTHER_AFTER_TAX, "15");
        assertFigure(read, Item.PROFIT_AFTER_TAX, "195");
        assertFigure(read, Item.PROFIT_OWNERS, "180");
        assertFigure(read, Item.EPS_BASIC, "18");
        assertFigure(read, Item.EPS_DILUTED, "17.9");
        assertFigure(read, Item.FACE_VALUE, "10");
        assertFigure(read, Item.OPERATING_CASH_FLOW, "210");
        assertFigure(read, Item.TOTAL_ASSETS, "2000");
        assertFigure(read, Item.EQUITY, "900");
        assertFigure(read, Item.MINORITY_INTEREST, "100");
        assertFigure(read, Item.TOTAL_LIABILITIES, "1000");
        assertFigure(read, Item.BORROWINGS_LONG, "300");
        assertFigure(read, Item.BORROWINGS_SHORT, "40");
        assertFigure(read, Item.CASH, "120");
        assertThat(statement.figures()).doesNotContainKey(Item.SHARES_OUTSTANDING);
        assertThat(read.sources().get(Item.REVENUE))
                .isEqualTo(new XbrlSource("RevenueFromOperations", "Year"));
        assertThat(read.sources().get(Item.TOTAL_ASSETS)).isEqualTo(new XbrlSource("Assets", "End"));
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void addsUpEveryItemAfterTaxThatIsThere() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated();
        filing.money("ProfitLossFromDiscontinuedOperationsAfterTax", "Year", 5);
        filing.money("ProfitLossForPeriod", "Year", 200);

        XbrlStatement read = read(filing);

        assertFigure(read, Item.OTHER_AFTER_TAX, "20");
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void leavesAnAbsentFigureUnknownAndHoldsForARequiredOne() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated().without("BorrowingsCurrent").without("CashAndCashEquivalents");

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKeys(Item.BORROWINGS_SHORT, Item.CASH);
        assertThat(holds(read)).containsExactly(new Hold(Check.MISSING_ITEM, "borrowings_short is missing"));
    }

    @Test
    void holdsABalanceSheetThatDoesNotAddUp() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated().without("NonControllingInterest");

        assertThat(holds(read(filing))).extracting(Hold::check).containsExactly(Check.BALANCE_SHEET);
    }

    @Test
    void holdsWhenTwoContextsGiveDifferentValues() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .with(MadeXbrl.duration("Again", "2024-04-01", "2025-03-31", ""));
        filing.money("ExceptionalItemsBeforeTax", "Again", -11);

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKey(Item.EXCEPTIONAL_ITEMS);
        assertThat(holds(read)).contains(
                new Hold(Check.MISSING_ITEM, "exceptional_items has more than one value"));
    }

    @Test
    void takesTheSameValueGivenTwiceAndIgnoresDimensionsAndOtherPeriods() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .with(MadeXbrl.duration("Again", "2024-04-01", "2025-03-31", ""));
        filing.money("RevenueFromOperations", "Again", 1000);
        filing.money("RevenueFromOperations", "Segment", 400);
        filing.money("Assets", "Start", 1500);

        XbrlStatement read = read(filing);

        assertFigure(read, Item.REVENUE, "1000");
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void holdsAFigureInAnotherCurrencyOrNotANumber() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .fact("RevenueFromOperations", "Year", "USD", "10")
                .fact("OtherIncome", "Year", "INR", "1E99999999");

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKeys(Item.REVENUE, Item.OTHER_INCOME);
        assertThat(holds(read)).extracting(Hold::reason).contains(
                "revenue is not in the expected unit", "other_income is not a plain number");
    }

    @Test
    void readsNoOwnersShareFromAStandaloneFiling() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .text("NatureOfReportStandaloneConsolidated", "Standalone")
                .without("NonControllingInterest");
        filing.money("ProfitOrLossAttributableToOwnersOfParent", "Year", 0);
        filing.money("Liabilities", "End", 1100);

        XbrlStatement read = read(filing);

        assertThat(read.statement().basis()).isEqualTo(Basis.STANDALONE);
        assertThat(read.statement().figures()).doesNotContainKeys(Item.PROFIT_OWNERS, Item.MINORITY_INTEREST);
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void holdsAZeroOwnersShareOfAProfit() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated();
        filing.money("ProfitOrLossAttributableToOwnersOfParent", "Year", 0);

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKey(Item.PROFIT_OWNERS);
        assertThat(holds(read)).extracting(Hold::reason)
                .contains("profit_owners is zero while profit_after_tax is not");
    }

    @Test
    void worksOutTheSharesFromPaidUpCapitalAndFaceValue() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated();
        filing.money("PaidUpValueOfEquityShareCapital", "Year", 100);

        XbrlStatement read = read(filing);

        assertFigure(read, Item.SHARES_OUTSTANDING, "100000000");
        assertThat(read.sources().get(Item.SHARES_OUTSTANDING)).isEqualTo(new XbrlSource(
                "PaidUpValueOfEquityShareCapital / FaceValueOfEquityShareCapital", "Year"));
        assertThat(holds(read)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"1000000000, 3", "1000000000, 0", "0, 10", "-1000000000, 10", "1000000000, -10"})
    void leavesTheSharesUnknownUnlessTheyAreAPositiveWholeNumber(String paidUp, String faceValue)
            throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .fact("PaidUpValueOfEquityShareCapital", "Year", "INR", paidUp)
                .fact("FaceValueOfEquityShareCapital", "Year", "PerShare", faceValue);

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKey(Item.SHARES_OUTSTANDING);
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void leavesTheSharesUnknownWhenTheTwoFiguresAreInDifferentContexts() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .with(MadeXbrl.duration("Again", "2024-04-01", "2025-03-31", ""));
        filing.money("PaidUpValueOfEquityShareCapital", "Again", 100);

        assertThat(read(filing).statement().figures()).doesNotContainKey(Item.SHARES_OUTSTANDING);
    }

    @Test
    void holdsWhenPaidUpCapitalHasTwoValues() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .with(MadeXbrl.duration("Again", "2024-04-01", "2025-03-31", ""));
        filing.money("PaidUpValueOfEquityShareCapital", "Year", 100);
        filing.money("PaidUpValueOfEquityShareCapital", "Again", 101);

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKey(Item.SHARES_OUTSTANDING);
        assertThat(holds(read)).extracting(Hold::reason).containsExactly("shares_outstanding has more than one value");
    }

    @ParameterizedTest
    @CsvSource({"Lakhs, 100000, 100000", "Millions, 1000000, 10000", "Actual, 1, 10000000000"})
    void scalesMoneyByTheLevelOfRounding(String level, String unitScale, String revenue) throws Exception {
        XbrlStatement read = read(MadeXbrl.consolidated().text("LevelOfRounding", level));

        assertThat(read.statement().unitScale()).isEqualByComparingTo(unitScale);
        assertFigure(read, Item.REVENUE, revenue);
        assertFigure(read, Item.EPS_BASIC, "18");
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void saysWhetherTheYearIsAuditedOnlyWhenTheFileDoes() throws Exception {
        String tag = "WhetherResultsAreAuditedOrUnaudited";

        assertThat(read(MadeXbrl.consolidated().text(tag, "Unaudited")).statement().audited()).isFalse();
        assertThat(read(MadeXbrl.consolidated().text(tag, "Not known")).statement().audited()).isNull();
        assertThat(read(MadeXbrl.consolidated().without(tag)).statement().audited()).isNull();
    }

    @Test
    void fetchesNothingForADoctype() throws IOException {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/x.dtd";
            String xml = MadeXbrl.consolidated().xml()
                    .replace("?>\n", "?>\n<!DOCTYPE xbrli:xbrl SYSTEM \"" + url + "\">\n");

            assertRefused(MadeXbrl.stream(xml), "DOCTYPE");
            assertThat(requests).hasValue(0);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void refusesAFilingWithNoFullYear() {
        String xml = MadeXbrl.consolidated().xml().replace("2024-04-01", "2024-10-01");

        assertRefused(MadeXbrl.stream(xml), "no annual period");
    }

    @Test
    void refusesAFilingThatDoesNotSayWhatItIs() {
        assertRefused(MadeXbrl.consolidated().without("ISIN").stream(), "ISIN");
        assertRefused(MadeXbrl.consolidated().without("NatureOfReportStandaloneConsolidated").stream(),
                "standalone or consolidated");
        assertRefused(MadeXbrl.consolidated().without("LevelOfRounding").stream(), "level of rounding");
        assertRefused(MadeXbrl.consolidated().text("DescriptionOfPresentationCurrency", "USD").stream(), "INR");
        assertRefused(MadeXbrl.consolidated()
                .with("<in-capmkt:ISIN contextRef=\"Quarter\">INE000A01028</in-capmkt:ISIN>").stream(), "ISIN");
    }

    @Test
    void refusesADoctype(@TempDir Path directory) throws IOException {
        Path secret = Files.writeString(directory.resolve("secret.txt"), "INE999A01010");
        String xml = MadeXbrl.consolidated().xml()
                .replace("?>\n", "?>\n<!DOCTYPE x [<!ENTITY e SYSTEM \"" + secret.toUri() + "\">]>\n")
                .replace(">" + MadeXbrl.ISIN + "<", ">&e;<");

        assertRefused(MadeXbrl.stream(xml), "");
        assertRefused(MadeXbrl.stream(MadeXbrl.consolidated().xml()
                .replace("?>\n", "?>\n<!DOCTYPE x>\n")), "DOCTYPE");
    }

    @Test
    void refusesWhatIsNotAnXbrlInstance() {
        assertRefused(MadeXbrl.stream("<html/>"), "not an XBRL instance");
        assertRefused(MadeXbrl.stream("<a><b></a>"), "");
        assertRefused(MadeXbrl.stream(" ".repeat(XbrlReader.MAX_BYTES + 1)), "larger than");
    }

    private static void assertRefused(InputStream file, String reason) {
        assertThatThrownBy(() -> XbrlReader.read(file))
                .isInstanceOf(XbrlRejectedException.class)
                .hasMessageContaining(reason)
                .hasMessageNotContaining("INE999A01010");
    }
}
