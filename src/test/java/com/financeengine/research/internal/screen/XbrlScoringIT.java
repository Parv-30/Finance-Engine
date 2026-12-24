package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.screen.MadeUp.AS_OF;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.NewCorporateAction;
import com.financeengine.marketdata.api.PriceAdmin;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.FiguresBasis;
import com.financeengine.research.api.MetricValue;
import com.financeengine.research.api.ScoreMetric;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** Invented XBRL filings, read and stored, then scored with stored prices and actions. */
@DatabaseTest
@TestPropertySource(properties = {"finance.filings.data-dir=target/xbrl-it",
        "finance.marketdata.price.inbox-dir=target/xbrl-it/prices"})
class XbrlScoringIT {

    private static final Path DATA = Path.of("target/xbrl-it");
    private static final Path PRICES = DATA.resolve("prices");
    private static final String ISIN = "INE000A01010";

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private StatementReview review;

    @Autowired
    private Financials financials;

    @Autowired
    private PriceAdmin priceAdmin;

    @Autowired
    private CompanyScores scores;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aGeneralCompanyIsScoredFromItsXbrlFilings() throws IOException {
        UUID company = company(Industry.GENERAL);
        List<StatementRecord> stored = readGeneralFilings(company);
        prices("2026-06-30,345.60");

        CompanyScore score = scores.score(company, AS_OF).orElseThrow();

        assertThat(stored).hasSize(3).allSatisfy(statement -> {
            assertThat(statement.holdReasons()).isEmpty();
            assertThat(statement.status()).isEqualTo(StatementStatus.ACCEPTED);
            assertThat(statement.origin()).isEqualTo(StatementOrigin.XBRL);
        });
        assertThat(score.basis()).contains(FiguresBasis.CONSOLIDATED);
        assertThat(score.statementIds()).containsExactlyElementsOf(stored.stream().map(StatementRecord::id).toList());
        assertComponents(score, "75.00", "65.00", "93.75", "53.75");
        assertThat(score.overall()).contains(new BigDecimal("72.38"));
    }

    @Test
    void aStoredSplitChangesPriceToEarnings() throws IOException {
        UUID company = company(Industry.GENERAL);
        readGeneralFilings(company);
        prices("2026-06-12,345.60", "2026-06-30,172.80");

        CompanyScore before = scores.score(company, AS_OF).orElseThrow();
        priceAdmin.addAction(new NewCorporateAction(ISIN, LocalDate.of(2026, 6, 15), ActionKind.SPLIT,
                new BigDecimal("10"), new BigDecimal("5"), null, null, "https://exchange.example/notice"));
        CompanyScore after = scores.score(company, AS_OF).orElseThrow();

        assertThat(metric(before, ScoreMetric.PRICE_TO_EARNINGS)).isEqualByComparingTo("10.00");
        assertThat(before.warnings()).contains(CompanyWarning.POSSIBLE_MISSING_ACTION);
        assertThat(metric(after, ScoreMetric.PRICE_TO_EARNINGS)).isEqualByComparingTo("20.00");
        assertThat(after.warnings()).doesNotContain(CompanyWarning.POSSIBLE_MISSING_ACTION);
        assertThat(after.overall()).contains(new BigDecimal("72.38"));
    }

    @Test
    void aBankTakesInterestEarnedAsRevenueAndItsOwnBadLoanRatio() throws IOException {
        UUID company = company(Industry.BANK);
        List<StatementRecord> stored = new ArrayList<>();
        stored.addAll(read(company, "2023-05-30", year3().xml("Consolidated")));
        stored.addAll(read(company, "2025-05-30", year1().xml("Consolidated")));
        stored.addAll(read(company, "2026-05-30", latest().xml("Consolidated")));
        StatementRecord alone = read(company, "2026-05-30", latest()
                .fact("PercentageOfNpa", "Year", "Pure", "0.01")
                .money("NonPerformingAssets", "Year", "13.31")
                .xml("Standalone")).get(0);
        stored.add(alone);
        prices("2026-06-30,345.60");

        CompanyScore score = scores.score(company, AS_OF).orElseThrow();

        assertThat(stored).hasSize(4).allSatisfy(statement -> {
            assertThat(statement.holdReasons()).isEmpty();
            assertThat(statement.status()).isEqualTo(StatementStatus.ACCEPTED);
        });
        assertThat(financials.annual(company, Basis.CONSOLIDATED, AS_OF))
                .extracting(statement -> statement.rupees().get(Item.REVENUE).movePointLeft(7).intValueExact())
                .containsExactly(700, 1000, 900);
        assertThat(financials.annual(company, Basis.CONSOLIDATED, AS_OF))
                .extracting(Statement::rupees)
                .noneMatch(rupees -> rupees.containsKey(Item.NET_NPA_PERCENT));
        assertThat(score.basis()).contains(FiguresBasis.CONSOLIDATED);
        assertThat(score.warnings()).containsExactly(CompanyWarning.REVENUE_DOWN);
        assertThat(metric(score, ScoreMetric.NET_NPA)).isEqualByComparingTo("1.00");
        assertThat(score.badLoansStatementId()).contains(alone.id());
        assertThat(score.statementIds()).hasSize(3).doesNotContain(alone.id());
        assertThat(score.capitalNotIncluded()).isTrue();
        assertComponents(score, "45.00", "65.00", "80.00", "63.75");
        assertThat(score.overall()).contains(new BigDecimal("62.44"));
    }

    private static void assertComponents(CompanyScore score, String quality, String growth, String risk,
            String valuation) {
        assertThat(score.components().get(Component.QUALITY)).isEqualByComparingTo(quality);
        assertThat(score.components().get(Component.GROWTH)).isEqualByComparingTo(growth);
        assertThat(score.components().get(Component.RISK)).isEqualByComparingTo(risk);
        assertThat(score.components().get(Component.VALUATION)).isEqualByComparingTo(valuation);
    }

    private static BigDecimal metric(CompanyScore score, ScoreMetric wanted) {
        return score.metrics().stream()
                .filter(found -> found.metric() == wanted)
                .findFirst()
                .flatMap(MetricValue::value)
                .orElseThrow();
    }

    private UUID company(Industry industry) {
        return companies.add(new CompanyDraft("Made Up", industry, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin(ISIN, null)))).id();
    }

    /** The general example of RFC 0005, one filing a year. */
    private List<StatementRecord> readGeneralFilings(UUID company) throws IOException {
        List<StatementRecord> stored = new ArrayList<>();
        stored.addAll(read(company, "2023-05-30",
                general(2023, "1000", "860", "20", "140", "40", "100", "1200", "720", "480", "120", "60")
                        .xml("Consolidated")));
        stored.addAll(read(company, "2025-05-30",
                general(2025, "1200", "1000", "24", "200", "56", "144", "1380", "828", "552", "150", "57")
                        .xml("Consolidated")));
        stored.addAll(read(company, "2026-05-30",
                general(2026, "1331", "1088", "27", "243", "70.2", "172.8", "1500", "900", "600", "200", "25")
                        .money("CashFlowsFromUsedInOperatingActivities", "Year", "150")
                        .money("PaidUpValueOfEquityShareCapital", "Year", "100")
                        .fact("FaceValueOfEquityShareCapital", "Year", "PerShare", "10")
                        .fact("BasicEarningsLossPerShareFromContinuingAndDiscontinuedOperations", "Year",
                                "PerShare", "17.28")
                        .xml("Consolidated")));
        return stored;
    }

    private static Filing general(int year, String revenue, String expenses, String financeCosts,
            String beforeTax, String tax, String profit, String assets, String equity, String liabilities,
            String longDebt, String shortDebt) {
        return new Filing(year)
                .money("RevenueFromOperations", "Year", revenue)
                .money("OtherIncome", "Year", "0")
                .money("Expenses", "Year", expenses)
                .money("FinanceCosts", "Year", financeCosts)
                .money("ProfitBeforeTax", "Year", beforeTax)
                .money("TaxExpense", "Year", tax)
                .money("ProfitLossForPeriod", "Year", profit)
                .money("ProfitOrLossAttributableToOwnersOfParent", "Year", profit)
                .money("Assets", "End", assets)
                .money("EquityAttributableToOwnersOfParent", "End", equity)
                .money("Liabilities", "End", liabilities)
                .money("BorrowingsNoncurrent", "End", longDebt)
                .money("BorrowingsCurrent", "End", shortDebt);
    }

    private static Filing year3() {
        return bank(2023, "700", "620", "40", "140", "40", "100", "10.00")
                .balance("900", "6000", "600", "400", "1000", "8000");
    }

    private static Filing year1() {
        return bank(2025, "1000", "850", "50", "200", "56", "144", "14.40")
                .balance("1340", "8000", "1000", "600", "1200", "11040");
    }

    private static Filing latest() {
        return bank(2026, "900", "700", "60", "240", "67.2", "172.8", "17.28")
                .balance("1340", "9000", "1000", "560", "1331", "12000");
    }

    /** The banking layout: no revenue from operations, and no totals of equity or liabilities. */
    private static Filing bank(int year, String interest, String spent, String provisions, String beforeTax,
            String tax, String profit, String perShare) {
        return new Filing(year)
                .money("InterestEarned", "Year", interest)
                .money("OtherIncome", "Year", "100")
                .money("ExpenditureExcludingProvisionsAndContingencies", "Year", spent)
                .money("ProvisionsOtherThanTaxAndContingencies", "Year", provisions)
                .money("ProfitLossFromOrdinaryActivitiesBeforeTax", "Year", beforeTax)
                .money("TaxExpense", "Year", tax)
                .money("ProfitLossForThePeriod", "Year", profit)
                .money("ProfitLossAfterTaxesMinorityInterestAndShareOfProfitLossOfAssociates", "Year", profit)
                .money("PaidUpValueOfEquityShareCapital", "Year", "100")
                .fact("FaceValueOfEquityShareCapital", "Year", "PerShare", "10")
                .fact("BasicEarningsPerShareAfterExtraordinaryItems", "Year", "PerShare", perShare);
    }

    /** Stores the file as a downloaded document published on the day, and reads it. */
    private List<StatementRecord> read(UUID company, String publishedOn, String xml) throws IOException {
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        String sha256 = sha256(bytes);
        Files.createDirectories(DATA);
        Files.write(DATA.resolve(sha256), bytes);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into filings.document
                    (id, company_id, sha256, source, url, original_name, kind, status, published_on,
                     first_seen_at, stored_at)
                values (?, ?, ?, 'SITE', ?, 'results.xml', 'FINANCIAL_RESULTS', 'STORED', ?::date,
                    now(), now())
                """)
                .params(id, company, sha256, "https://investor.example/" + id, publishedOn)
                .update();
        return review.readXbrl(id);
    }

    private void prices(String... dateAndClose) throws IOException {
        StringBuilder csv = new StringBuilder("isin,trade_date,close,source\n");
        for (String price : dateAndClose) {
            csv.append(ISIN).append(',').append(price).append(",x\n");
        }
        Files.createDirectories(PRICES);
        Files.writeString(PRICES.resolve("prices.csv"), csv);
        priceAdmin.importInbox();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** An invented filing for one year to 31 March, with money given in crores. */
    private static final class Filing {

        private final int year;
        private final StringBuilder facts = new StringBuilder();

        Filing(int year) {
            this.year = year;
        }

        Filing money(String tag, String context, String crores) {
            return fact(tag, context, "INR", new BigDecimal(crores).movePointRight(7).toPlainString());
        }

        Filing balance(String reserves, String deposits, String borrowings, String other, String advances,
                String assets) {
            return money("Capital", "End", "100")
                    .money("ReservesAndSurplus", "End", reserves)
                    // Equal to the reserves above: they hold nothing but the owners' share.
                    .money("ReserveExcludingRevaluationReserves", "Year", reserves)
                    .money("Deposits", "End", deposits)
                    .money("Borrowings", "End", borrowings)
                    .money("OtherLiabilitiesAndProvisions", "End", other)
                    .money("Advances", "End", advances)
                    .money("Assets", "End", assets);
        }

        Filing fact(String tag, String context, String unit, String value) {
            element(tag, context, " unitRef=\"" + unit + "\" decimals=\"-5\"", value);
            return this;
        }

        private void element(String tag, String context, String attributes, String value) {
            facts.append("<in-capmkt:").append(tag).append(" contextRef=\"").append(context).append('"')
                    .append(attributes).append('>').append(value).append("</in-capmkt:").append(tag).append(">\n");
        }

        String xml(String nature) {
            element("ISIN", "Year", "", ISIN);
            element("NatureOfReportStandaloneConsolidated", "Year", "", nature);
            element("LevelOfRounding", "Year", "", "Crores");
            element("DescriptionOfPresentationCurrency", "Year", "", "INR");
            return """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <xbrli:xbrl xmlns:xbrli="http://www.xbrl.org/2003/instance"
                        xmlns:iso4217="http://www.xbrl.org/2003/iso4217"
                        xmlns:in-capmkt="http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt">
                    <xbrli:context id="Year"><xbrli:entity><xbrli:identifier scheme="x">1</xbrli:identifier>
                    </xbrli:entity><xbrli:period><xbrli:startDate>%d-04-01</xbrli:startDate>
                    <xbrli:endDate>%d-03-31</xbrli:endDate></xbrli:period></xbrli:context>
                    <xbrli:context id="End"><xbrli:entity><xbrli:identifier scheme="x">1</xbrli:identifier>
                    </xbrli:entity><xbrli:period><xbrli:instant>%d-03-31</xbrli:instant></xbrli:period>
                    </xbrli:context>
                    <xbrli:unit id="INR"><xbrli:measure>iso4217:INR</xbrli:measure></xbrli:unit>
                    <xbrli:unit id="Pure"><xbrli:measure>xbrli:pure</xbrli:measure></xbrli:unit>
                    <xbrli:unit id="PerShare"><xbrli:divide><xbrli:unitNumerator>
                    <xbrli:measure>iso4217:INR</xbrli:measure></xbrli:unitNumerator><xbrli:unitDenominator>
                    <xbrli:measure>xbrli:shares</xbrli:measure></xbrli:unitDenominator></xbrli:divide></xbrli:unit>
                    """.formatted(year - 1, year, year) + facts + "</xbrli:xbrl>\n";
        }
    }
}
