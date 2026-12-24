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

    @Test
    void readsABankThatPrintsNoTotalOfLiabilitiesOrEquity() throws Exception {
        XbrlStatement read = read(MadeXbrl.bank());

        assertFigure(read, Item.REVENUE, "1000");
        assertFigure(read, Item.TOTAL_EXPENSES, "900");
        assertFigure(read, Item.EXCEPTIONAL_ITEMS, "-20");
        assertFigure(read, Item.PROFIT_BEFORE_TAX, "280");
        assertFigure(read, Item.PROFIT_AFTER_TAX, "210");
        assertFigure(read, Item.PROFIT_OWNERS, "195");
        assertFigure(read, Item.EPS_BASIC, "19.5");
        assertFigure(read, Item.EPS_DILUTED, "19.4");
        assertFigure(read, Item.TOTAL_ASSETS, "5000");
        assertFigure(read, Item.EQUITY, "900");
        assertFigure(read, Item.TOTAL_LIABILITIES, "4100");
        assertFigure(read, Item.ADVANCES, "2000");
        assertFigure(read, Item.INTEREST_EARNED, "1000");
        assertFigure(read, Item.INTEREST_EXPENDED, "500");
        assertThat(read.sources().get(Item.TOTAL_LIABILITIES))
                .isEqualTo(new XbrlSource("Deposits + Borrowings + OtherLiabilitiesAndProvisions", "End"));
        assertThat(read.holds(ReportingKind.BANK, Optional.empty())).isEmpty();
    }

    @Test
    void holdsABankWhosePartsDoNotAddUpToItsAssets() throws Exception {
        MadeXbrl filing = MadeXbrl.bank();
        filing.money("Deposits", "End", 2900);

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKeys(Item.EQUITY, Item.TOTAL_LIABILITIES);
        assertThat(read.holds(ReportingKind.BANK, Optional.empty())).extracting(Hold::check)
                .contains(Check.BALANCE_SHEET);
    }

    @ParameterizedTest
    @CsvSource({"Deposits, TOTAL_LIABILITIES", "Borrowings, TOTAL_LIABILITIES", "ReservesAndSurplus, EQUITY",
            "ProvisionsOtherThanTaxAndContingencies, TOTAL_EXPENSES"})
    void addsUpNoBankTotalWithAPartMissing(String tag, Item total) throws Exception {
        assertThat(read(MadeXbrl.bank().without(tag)).statement().figures()).doesNotContainKey(total);
    }

    @Test
    void addsMinorityInterestToTheBankBalanceSheetCheck() throws Exception {
        MadeXbrl filing = MadeXbrl.bank();
        filing.money("Deposits", "End", 2900);
        filing.money("NonControllingInterest", "End", 100);

        assertFigure(read(filing), Item.TOTAL_LIABILITIES, "4000");
    }

    // Some banks file their reserves with the minority interest inside, and no line for it.
    @ParameterizedTest
    @CsvSource({"700", "900", "0"})
    void leavesBankEquityUnknownWhenTheOwnersReservesDiffer(long ownersReserves) throws Exception {
        MadeXbrl filing = MadeXbrl.bank();
        filing.money("ReserveExcludingRevaluationReserves", "Year", ownersReserves);

        assertEquityNotProven(read(filing));
    }

    @Test
    void leavesBankEquityUnknownWithNothingToProveItBy() throws Exception {
        assertEquityNotProven(read(MadeXbrl.bank().without("ReserveExcludingRevaluationReserves")));
    }

    // A zero line for the minority may be a placeholder.
    @Test
    void takesNoProofFromAZeroMinorityInterest() throws Exception {
        MadeXbrl filing = MadeXbrl.bank().without("ReserveExcludingRevaluationReserves");
        filing.money("MinorityInterest", "End", 0);

        assertEquityNotProven(read(filing));
    }

    private static void assertEquityNotProven(XbrlStatement read) {
        assertThat(read.statement().figures()).doesNotContainKey(Item.EQUITY);
        assertThat(read.sources()).doesNotContainKey(Item.EQUITY);
        assertFigure(read, Item.TOTAL_LIABILITIES, "4100");
        assertThat(read.readHolds()).containsExactly(
                new Hold(Check.MISSING_ITEM, "equity may include minority interest"));
    }

    @Test
    void takesBankEquityWhenTheMinorityInterestStandsOutsideTheReserves() throws Exception {
        MadeXbrl filing = MadeXbrl.bank().without("ReserveExcludingRevaluationReserves");
        filing.money("Deposits", "End", 2900);
        filing.money("NonControllingInterest", "End", 100);

        assertFigure(read(filing), Item.EQUITY, "900");
    }

    @Test
    void takesStandaloneBankEquityWhateverTheRevaluationReserve() throws Exception {
        MadeXbrl filing = MadeXbrl.bank().text("NatureOfReportStandaloneConsolidated", "Standalone");
        filing.money("ReserveExcludingRevaluationReserves", "Year", 700);

        assertFigure(read(filing), Item.EQUITY, "900");
    }

    @Test
    void readsLoansAndInterestIncomeOfANonBankLender() throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated();
        filing.money("Loans", "End", 1500);
        filing.money("InterestIncome", "Year", 700);

        XbrlStatement read = read(filing);

        assertFigure(read, Item.ADVANCES, "1500");
        assertFigure(read, Item.INTEREST_EARNED, "700");
        assertFigure(read, Item.REVENUE, "1000");
    }

    @Test
    void readsNpaRatiosFiledAsFractions() throws Exception {
        XbrlStatement read = read(MadeXbrl.bank());

        assertFigure(read, Item.GROSS_NPA_PERCENT, "1.41");
        assertFigure(read, Item.NET_NPA_PERCENT, "0.37");
    }

    @Test
    void leavesAZeroNpaRatioUnknown() throws Exception {
        XbrlStatement read = read(MadeXbrl.bank().fact("PercentageOfNpa", "Year", "Pure", "0.00"));

        assertThat(read.statement().figures()).doesNotContainKey(Item.NET_NPA_PERCENT);
        assertThat(read.readHolds()).isEmpty();
    }

    // 0.37 here is a percentage, against the taxonomy; the amounts show it.
    @ParameterizedTest
    @CsvSource({"0.37", "1.5", "-0.01"})
    void holdsAnNpaRatioThatIsNotTheFractionTheAmountsShow(String ratio) throws Exception {
        XbrlStatement read = read(MadeXbrl.bank().fact("PercentageOfNpa", "Year", "Pure", ratio));

        assertThat(read.statement().figures()).doesNotContainKey(Item.NET_NPA_PERCENT);
        assertThat(read.readHolds()).extracting(Hold::reason).containsExactly("net_npa_percent is in doubt");
    }

    @Test
    void leavesTheOwnersProfitUnknownWhenEpsDoesNotBearItOut() throws Exception {
        XbrlStatement read = read(MadeXbrl.bank()
                .fact("BasicEarningsPerShareAfterExtraordinaryItems", "Year", "PerShare", "21.00"));

        assertThat(read.statement().figures()).doesNotContainKey(Item.PROFIT_OWNERS);
        assertThat(read.readHolds()).extracting(Hold::reason)
                .containsExactly("profit_owners does not agree with earnings per share");
    }

    @Test
    void leavesTheOwnersProfitUnknownWithoutAShareCount() throws Exception {
        XbrlStatement read = read(MadeXbrl.bank().without("PaidUpValueOfEquityShareCapital"));

        assertThat(read.statement().figures()).doesNotContainKey(Item.PROFIT_OWNERS);
    }

    /** As older files are: the year's context is dated as the quarter, and the real start is a figure in it. */
    private static String olderXml(MadeXbrl filing, String statedEnd) {
        filing.text("DateOfStartOfReportingPeriod", "2024-04-01")
                .text("DateOfEndOfReportingPeriod", statedEnd);
        return filing.xml().replace(MadeXbrl.duration("Year", "2024-04-01", "2025-03-31", ""),
                MadeXbrl.duration("Year", "2025-01-01", "2025-03-31", ""));
    }

    @Test
    void readsAnOlderBankFilingByTheStartDateItStates() throws Exception {
        String xml = olderXml(MadeXbrl.bank(), "2025-03-31")
                .replace("http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt",
                        "http://www.bseindia.com/xbrl/fin/2019-09-30/in-bse-fin")
                .replace("in-capmkt:LevelOfRounding", "in-capmkt:LevelOfRoundingUsedInFinancialStatements");

        List<XbrlStatement> statements = XbrlReader.read(MadeXbrl.stream(xml));

        assertThat(statements).hasSize(1);
        assertFigure(statements.get(0), Item.REVENUE, "1000");
        assertThat(statements.get(0).statement().audited()).isTrue();
    }

    @Test
    void keepsTheContextDatesWhenTheStatedEndDisagrees() {
        assertRefused(MadeXbrl.stream(olderXml(MadeXbrl.consolidated(), "2024-12-31")), "no annual period");
    }

    @Test
    void saysThatContextsAreNeverDeclared() {
        String xml = MadeXbrl.consolidated().xml().replaceAll("(?s)<xbrli:context id=\"Year\">.*?</xbrli:context>", "");

        assertRefused(MadeXbrl.stream(xml), "never declares");
    }

    @Test
    void saysThatATaxonomyIsNotSupported() {
        String xml = MadeXbrl.consolidated().xml()
                .replace("http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt", "http://example.org/other");

        assertRefused(MadeXbrl.stream(xml), "no supported taxonomy");
    }

    /** The filing of {@link MadeXbrl#consolidated()} under the names of the older general layout. */
    private static MadeXbrl oldLayout() {
        MadeXbrl filing = MadeXbrl.consolidated()
                .without("ProfitLossForPeriod")
                .without("ProfitOrLossAttributableToOwnersOfParent")
                .without("ShareOfProfitLossOfAssociatesAndJointVenturesAccountedForUsingEquityMethod")
                .without("DepreciationDepletionAndAmortisationExpense")
                .without("EquityAttributableToOwnersOfParent")
                .without("NonControllingInterest")
                .without("Liabilities")
                .without("BorrowingsNoncurrent")
                .without("BorrowingsCurrent");
        filing.money("DepreciationAndAmortisationExpense", "Year", 30);
        filing.money("ProfitLossForPeriodBeforeMinorityInterest", "Year", 180);
        filing.money("ShareOfProfitLossOfAssociates", "Year", 15);
        filing.money("ProfitLossOfMinorityInterest", "Year", -25);
        // Here this is the owners' share, not the whole profit.
        filing.money("ProfitLossForThePeriod", "Year", 170);
        filing.money("ShareholdersFunds", "End", 900);
        filing.money("MinorityInterest", "End", 100);
        filing.money("CurrentLiabilities", "End", 600);
        filing.money("NoncurrentLiabilities", "End", 400);
        filing.money("LongTermBorrowings", "End", 300);
        filing.money("ShortTermBorrowings", "End", 40);
        return filing;
    }

    @Test
    void readsTheOlderGeneralLayout() throws Exception {
        XbrlStatement read = read(oldLayout());

        assertFigure(read, Item.DEPRECIATION, "30");
        assertFigure(read, Item.OTHER_AFTER_TAX, "15");
        assertFigure(read, Item.PROFIT_AFTER_TAX, "195");
        assertFigure(read, Item.PROFIT_OWNERS, "170");
        assertFigure(read, Item.EQUITY, "900");
        assertFigure(read, Item.MINORITY_INTEREST, "100");
        assertFigure(read, Item.TOTAL_LIABILITIES, "1000");
        assertFigure(read, Item.BORROWINGS_LONG, "300");
        assertFigure(read, Item.BORROWINGS_SHORT, "40");
        assertThat(read.sources().get(Item.PROFIT_AFTER_TAX)).isEqualTo(new XbrlSource(
                "ProfitLossForPeriodBeforeMinorityInterest + ShareOfProfitLossOfAssociates", "Year"));
        assertThat(read.sources().get(Item.PROFIT_OWNERS))
                .isEqualTo(new XbrlSource("ProfitLossForThePeriod", "Year"));
        assertThat(read.sources().get(Item.TOTAL_LIABILITIES))
                .isEqualTo(new XbrlSource("CurrentLiabilities + NoncurrentLiabilities", "End"));
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void takesNeitherProfitWhenTheOlderLinesDoNotAddUp() throws Exception {
        MadeXbrl filing = oldLayout();
        filing.money("ProfitLossForThePeriod", "Year", 150);

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures()).doesNotContainKeys(Item.PROFIT_AFTER_TAX, Item.PROFIT_OWNERS);
        assertThat(read.readHolds()).extracting(Hold::reason)
                .containsExactly("profit_after_tax and profit_owners do not add up");
    }

    @Test
    void addsDiscontinuedOperationsOfTheOlderLayout() throws Exception {
        MadeXbrl filing = oldLayout();
        filing.money("ProfitLossFromDiscontinuingOperationAfterTax", "Year", 5);
        filing.money("ProfitLossForPeriodBeforeMinorityInterest", "Year", 185);
        filing.money("ProfitLossForThePeriod", "Year", 175);

        XbrlStatement read = read(filing);

        assertFigure(read, Item.OTHER_AFTER_TAX, "20");
        assertFigure(read, Item.PROFIT_AFTER_TAX, "200");
        assertThat(holds(read)).isEmpty();
    }

    @Test
    void takesNoOwnersShareFromAStandaloneFilingOfTheOlderLayout() throws Exception {
        MadeXbrl filing = oldLayout().text("NatureOfReportStandaloneConsolidated", "Standalone")
                .without("ProfitLossOfMinorityInterest").without("ShareOfProfitLossOfAssociates")
                .without("MinorityInterest");
        filing.money("ProfitLossForThePeriod", "Year", 180);
        filing.money("NoncurrentLiabilities", "End", 500);

        XbrlStatement read = read(filing);

        assertFigure(read, Item.PROFIT_AFTER_TAX, "180");
        assertThat(read.statement().figures()).doesNotContainKey(Item.PROFIT_OWNERS);
        assertThat(holds(read)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"CurrentLiabilities, NoncurrentLiabilities", "FinancialLiabilities, NonFinancialLiabilities"})
    void addsUpLiabilitiesOnlyWhenTheyAreTheAssetsLessTheEquity(String first, String second) throws Exception {
        MadeXbrl tied = MadeXbrl.consolidated().without("Liabilities");
        tied.money(first, "End", 600);
        tied.money(second, "End", 400);
        MadeXbrl untied = MadeXbrl.consolidated().without("Liabilities");
        untied.money(first, "End", 600);
        untied.money(second, "End", 300);

        assertFigure(read(tied), Item.TOTAL_LIABILITIES, "1000");
        assertThat(read(untied).statement().figures()).doesNotContainKey(Item.TOTAL_LIABILITIES)
                .containsKey(Item.EQUITY);
    }

    @Test
    void takesTotalEquityOnlyWhenNobodyElseOwnsPartOfIt() throws Exception {
        MadeXbrl alone = MadeXbrl.consolidated().without("EquityAttributableToOwnersOfParent")
                .without("NonControllingInterest");
        alone.money("Equity", "End", 1000);
        MadeXbrl shared = MadeXbrl.consolidated().without("EquityAttributableToOwnersOfParent")
                .without("Liabilities");
        shared.money("Equity", "End", 1000);
        shared.money("FinancialLiabilities", "End", 600);
        shared.money("NonFinancialLiabilities", "End", 400);

        assertFigure(read(alone), Item.EQUITY, "1000");
        assertThat(holds(read(alone))).isEmpty();
        XbrlStatement read = read(shared);
        assertThat(read.statement().figures()).doesNotContainKey(Item.EQUITY);
        // The total already holds the other owners' part.
        assertFigure(read, Item.TOTAL_LIABILITIES, "1000");
        assertThat(holds(read)).containsExactly(new Hold(Check.MISSING_ITEM, "equity is missing"));
    }

    // 10 crore shares of 10 rupees; 180 crore of profit is 18 a share.
    @ParameterizedTest
    @CsvSource({"10, 18.00, true", "10, 0, true", "10, 13.00, true", "10, 36.00, false", "10, 9.00, false",
            "10, -18.00, false", "409.41, 18.00, false", "4, 18.00, false"})
    void takesAShareCountOnlyWhenFaceValueAndEarningsBearItOut(String faceValue, String eps, boolean taken)
            throws Exception {
        MadeXbrl filing = MadeXbrl.consolidated()
                .fact("BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations", "Year", "PerShare", eps)
                .fact("DilutedEarningsLossPerShareFromContinuingAndDiscontinuedOperations", "Year", "PerShare", eps)
                .fact("FaceValueOfEquityShareCapital", "Year", "PerShare", faceValue)
                .fact("PaidUpValueOfEquityShareCapital", "Year", "INR",
                        new BigDecimal(faceValue).multiply(BigDecimal.valueOf(100_000_000)).toPlainString());

        XbrlStatement read = read(filing);

        assertThat(read.statement().figures().containsKey(Item.SHARES_OUTSTANDING)).isEqualTo(taken);
        assertThat(holds(read)).isEmpty();
    }

    // The exchange's older layout names no ISIN, only the symbol the company trades under.
    @Test
    void readsAnOlderFilingThatNamesOnlyTheSymbol() throws Exception {
        XbrlStatement read = readOlder(MadeXbrl.consolidated().without("ISIN").text("Symbol", "MADEUP"));

        assertThat(read.statement().isin()).isNull();
        assertThat(read.symbol()).isEqualTo("MADEUP");
        assertFigure(read, Item.REVENUE, "1000");
    }

    @Test
    void takesNoSymbolFromAFilingThatNamesItsIsin() throws Exception {
        assertThat(readOlder(MadeXbrl.consolidated().text("Symbol", "MADEUP")).symbol()).isNull();
    }

    @Test
    void refusesAnOlderFilingThatNamesNeitherOneIsinNorOneSymbol() {
        assertRefused(older(MadeXbrl.consolidated().without("ISIN")), "ISIN");
        assertRefused(older(MadeXbrl.consolidated().without("ISIN").text("Symbol", "MADEUP")
                .with("<in-capmkt:Symbol contextRef=\"Quarter\">OTHER</in-capmkt:Symbol>")), "ISIN");
        assertRefused(MadeXbrl.consolidated().without("ISIN").text("Symbol", "MADEUP").stream(), "ISIN");
    }

    private static InputStream older(MadeXbrl filing) {
        return MadeXbrl.stream(filing.xml().replace("http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt",
                "http://www.bseindia.com/xbrl/fin/2019-09-30/in-bse-fin"));
    }

    private static XbrlStatement readOlder(MadeXbrl filing) throws Exception {
        return XbrlReader.read(MadeXbrl.stream(filing.xml().replace(
                "http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt",
                "http://www.bseindia.com/xbrl/fin/2019-09-30/in-bse-fin"))).get(0);
    }

    private static MadeXbrl bankWithoutUnits() {
        return MadeXbrl.bank()
                .unitless("Assets", "End", "50000000000")
                .unitless("PercentageOfNpa", "Year", "0.0037");
    }

    @Test
    void takesTheUnitThatOlderBankFilingsLeaveOut() throws Exception {
        XbrlStatement read = readOlder(bankWithoutUnits());

        assertFigure(read, Item.TOTAL_ASSETS, "5000");
        assertFigure(read, Item.EQUITY, "900");
        assertFigure(read, Item.TOTAL_LIABILITIES, "4100");
        assertFigure(read, Item.NET_NPA_PERCENT, "0.37");
        assertThat(read.readHolds()).isEmpty();
    }

    @Test
    void allowsNoMissingUnitInTheCurrentTaxonomy() throws Exception {
        XbrlStatement read = read(bankWithoutUnits());

        assertThat(read.statement().figures()).doesNotContainKeys(Item.TOTAL_ASSETS, Item.NET_NPA_PERCENT);
        assertThat(read.readHolds()).extracting(Hold::reason).contains("total_assets is not in the expected unit",
                "net_npa_percent is not in the expected unit");
    }

    @Test
    void allowsNoMissingUnitForOtherTagsOfOlderFilings() throws Exception {
        XbrlStatement read = readOlder(MadeXbrl.bank()
                .unitless("Advances", "End", "20000000000")
                .unitless("PercentageOfGrossNpa", "Year", "0.0141"));

        assertThat(read.statement().figures()).doesNotContainKeys(Item.ADVANCES, Item.GROSS_NPA_PERCENT);
    }

    @Test
    void stillChecksABalanceSheetWhoseAssetsHaveNoUnit() throws Exception {
        XbrlStatement read = readOlder(MadeXbrl.bank().unitless("Assets", "End", "60000000000"));

        assertThat(read.statement().figures()).doesNotContainKeys(Item.EQUITY, Item.TOTAL_LIABILITIES);
    }

    @Test
    void raisesNoHoldForAnUnfilledRatioWithoutAUnit() throws Exception {
        XbrlStatement read = read(MadeXbrl.bank().unitless("PercentageOfNpa", "Year", "0.00"));

        assertThat(read.statement().figures()).doesNotContainKey(Item.NET_NPA_PERCENT);
        assertThat(read.readHolds()).isEmpty();
    }

    // Without the amounts, 0.37 could as well be a percentage as a fraction.
    @ParameterizedTest
    @CsvSource({"NonPerformingAssets", "Advances"})
    void holdsAnNpaRatioThatNothingBearsOut(String missing) throws Exception {
        for (MadeXbrl filing : List.of(MadeXbrl.bank().without(missing),
                MadeXbrl.bank().money(missing, missing.equals("Advances") ? "End" : "Year", 0))) {
            XbrlStatement read = read(filing);

            assertThat(read.statement().figures()).doesNotContainKey(Item.NET_NPA_PERCENT);
            assertThat(read.readHolds()).extracting(Hold::reason).contains("net_npa_percent is in doubt");
        }
    }

    private static void assertRefused(InputStream file, String reason) {
        assertThatThrownBy(() -> XbrlReader.read(file))
                .isInstanceOf(XbrlRejectedException.class)
                .hasMessageContaining(reason)
                .hasMessageNotContaining("INE999A01010");
    }
}
