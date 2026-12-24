package com.financeengine.filings.internal.extract;

import static com.financeengine.filings.internal.extract.MadePages.COMPANY;
import static com.financeengine.filings.internal.extract.MadeStatements.balanceSheet;
import static com.financeengine.filings.internal.extract.MadeStatements.pages;
import static com.financeengine.filings.internal.extract.MadeStatements.profitAndLoss;
import static com.financeengine.filings.internal.pdf.StatementPart.BALANCE_SHEET;
import static com.financeengine.filings.internal.pdf.StatementPart.PROFIT_AND_LOSS;
import static com.financeengine.filings.internal.statement.Item.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.StatementChecks;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class StatementReaderTest {

    private static final LocalDate YEAR_END = LocalDate.of(2025, 3, 31);

    private final StatementReader reader = new StatementReader(ReaderRules.load());

    @Test
    void readsBothYearsOfAGeneralCompanyAsPrinted() {
        Reading reading = read(pages(balanceSheet(), profitAndLoss()));

        assertThat(reading.problems()).isEmpty();
        assertThat(reading.unitScale()).isEqualByComparingTo("10000000");
        assertValue(reading, REVENUE, "1000", "900");
        assertValue(reading, OTHER_INCOME, "50", "40");
        assertValue(reading, TOTAL_EXPENSES, "800", "730");
        assertValue(reading, FINANCE_COSTS, "20", "18");
        assertValue(reading, PROFIT_BEFORE_TAX, "250", "210");
        assertValue(reading, TAX, "65", "48");
        assertValue(reading, PROFIT_AFTER_TAX, "185", "162");
        assertValue(reading, EPS_BASIC, "18.50", "16.20");
        assertValue(reading, EPS_DILUTED, "18.40", "16.10");
        assertValue(reading, TOTAL_ASSETS, "900", "800");
        assertValue(reading, EQUITY, "500", "450");
        assertValue(reading, TOTAL_LIABILITIES, "400", "350");
        assertValue(reading, BORROWINGS_LONG, "150", "140");
        assertValue(reading, BORROWINGS_SHORT, "50", "60");
        assertValue(reading, CASH, "100", "80");
        assertThat(reading.agreed()).containsExactlyInAnyOrderElementsOf(reading.figures().keySet());
        assertThat(StatementChecks.check(ReportingKind.GENERAL, Basis.STANDALONE, reading.amounts(),
                Optional.empty())).isEmpty();
    }

    @Test
    void keepsThePageAndPrintedLineOfEveryFigure() {
        Reading reading = read(pages(balanceSheet(), profitAndLoss()));

        assertThat(reading.figures().get(EQUITY).sources())
                .extracting(SourceLine::page, SourceLine::component, SourceLine::currentToken,
                        SourceLine::previousToken)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(4, "capital", "100.00", "100.00"),
                        org.assertj.core.groups.Tuple.tuple(4, "reserves", "400.00", "350.00"));
        assertThat(reading.figures().get(REVENUE).sources().getFirst().text())
                .isEqualTo("I. Revenue from operations 11 1,000.00 900.00");
        assertThat(reading.unmatched()).extracting(SourceLine::text)
                .contains("Inventories 5 200.00 180.00");
    }

    @Test
    void saysWhichFiguresAreInsideASumThatHolds() {
        Reading reading = read(pages(balanceSheet(), profitAndLoss()));

        assertThat(reading.summed())
                .contains(TOTAL_ASSETS, EQUITY, TOTAL_LIABILITIES, BORROWINGS_LONG, BORROWINGS_SHORT, CASH)
                .doesNotContain(REVENUE);
    }

    @Test
    void reportsASectionThatDoesNotAddUp() {
        MadePages sheet = balanceSheetWith("Inventories", "210.00", "180.00");

        Reading reading = read(pages(sheet, profitAndLoss()));

        assertThat(reading.problems()).extracting(Problem::kind).contains(Problem.Kind.SECTION_SUM);
        assertThat(reading.summed()).doesNotContain(CASH);
    }

    @Test
    void aSectionSumOneUnitOutIsAllowedButWitnessesNothing() {
        Reading reading = read(pages(balanceSheetWith("Inventories", "201.00", "180.00"),
                profitAndLoss()));

        assertThat(reading.summed()).doesNotContain(CASH);
    }

    @Test
    void allowsRoundingOfTwoUnitsInASectionSum() {
        Reading reading = read(pages(balanceSheetWith("Inventories", "202.00", "180.00"), profitAndLoss()));

        assertThat(reading.problems()).isEmpty();
    }

    @Test
    void aDashIsUnknownAndNeverZero() {
        MadePages loss = MadePages.profitAndLossHeading()
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Finance costs", "-", "18.00")
                .row("Other income", "", "40.00")
                .row("Profit before tax", "(250.00)", "210.00");

        Reading reading = read(List.of(loss.page(5, PROFIT_AND_LOSS)));

        assertThat(reading.figures()).doesNotContainKeys(FINANCE_COSTS, OTHER_INCOME);
        assertThat(reading.figures().get(PROFIT_BEFORE_TAX).value()).isEqualByComparingTo("-250");
    }

    @Test
    void readsNothingWithoutAUnit() {
        MadePages page = MadePages.titled()
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "50.00", "40.00")
                .row("Total expenses", "800.00", "730.00");

        assertNothingRead(read(List.of(page.page(5, PROFIT_AND_LOSS))), Problem.Kind.UNIT);
    }

    @Test
    void readsNothingWithTwoUnits() {
        MadePages page = profitAndLoss().text("Segment figures in lakhs");

        assertNothingRead(read(pages(balanceSheet(), page)), Problem.Kind.UNIT);
    }

    @Test
    void readsNothingWhenTheStatementsDifferInUnit() {
        MadePages lakhs = MadePages.titled()
                .text("(Rs. in lakhs)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "50.00", "40.00")
                .row("Total expenses", "800.00", "730.00");

        assertNothingRead(read(pages(balanceSheet(), lakhs)), Problem.Kind.UNIT);
    }

    @Test
    void readsNothingWhenNoColumnIsHeadedByThePeriodAsked() {
        Reading reading = reader.read(ReportingKind.GENERAL, LocalDate.of(2023, 3, 31), COMPANY,
                pages(balanceSheet(), profitAndLoss()));

        assertNothingRead(reading, Problem.Kind.YEAR_HEADING);
    }

    @Test
    void readsNothingWhenTwoColumnsAreHeadedByThePeriod() {
        MadePages page = MadePages.titled()
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2025")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "50.00", "40.00")
                .row("Total expenses", "800.00", "730.00");

        assertNothingRead(read(List.of(page.page(5, PROFIT_AND_LOSS))), Problem.Kind.YEAR_HEADING);
    }

    @Test
    void choosesTheColumnByItsHeadingWhicheverSideItIsOn() {
        MadePages page = MadePages.titled()
                .text("(₹ in crore)")
                .header("Particulars", "31.03.2024", "31.03.2025")
                .row("Revenue from operations", "900.00", "1,000.00")
                .row("Other income", "40.00", "150.00")
                .row("Total expenses", "730.00", "800.00");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertValue(reading, REVENUE, "1000", "900");
        assertThat(reading.agreed()).contains(REVENUE);
    }

    @Test
    void readsAHeadingWrappedOverTwoLines() {
        MadePages page = MadePages.titled()
                .text("(₹ in crore)")
                .header("Particulars", "March 31,", "March 31,")
                .row("", "2025", "2024")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "150.00", "140.00")
                .row("Total expenses", "800.00", "730.00");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertValue(reading, REVENUE, "1000", "900");
        assertThat(reading.agreed()).contains(REVENUE);
    }

    @Test
    void leavesAnItemUnreadWhenTwoRowsMatchIt() {
        MadePages page = profitAndLoss().row("Total expenses", "801.00", "731.00");

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.figures()).doesNotContainKey(TOTAL_EXPENSES);
        assertProblem(reading, Problem.Kind.LABEL_TWICE, TOTAL_EXPENSES);
    }

    @Test
    void leavesAnItemUnreadWhenAPartIsMissing() {
        MadePages sheet = balanceSheet().fileLine("Other equity", "Reserves kept 400.00 350.00");
        MadePages renamed = MadePages.balanceSheetHeading()
                .text("Equity")
                .row("Equity share capital", "100.00", "100.00")
                .row("Reserves kept", "400.00", "350.00")
                .row("Total equity", "500.00", "450.00");

        assertThat(read(pages(sheet, profitAndLoss())).agreed()).doesNotContain(EQUITY);
        Reading reading = read(List.of(renamed.page(4, BALANCE_SHEET)));
        assertThat(reading.figures()).doesNotContainKey(EQUITY);
        assertProblem(reading, Problem.Kind.PART_MISSING, EQUITY);
    }

    @Test
    void doesNotGuessAtALabelThatIsOnlyClose() {
        MadePages page = profitAndLoss().row("Profit before exceptional items and tax", "7.00", "8.00")
                .row("Total expenses of the segment", "1.00", "1.00");

        Reading reading = read(pages(balanceSheet(), page));

        assertValue(reading, TOTAL_EXPENSES, "800", "730");
        assertValue(reading, PROFIT_BEFORE_TAX, "250", "210");
    }

    @Test
    void holdsAFigureTheTwoReadingsDisagreeOn() {
        MadePages page = profitAndLoss()
                .fileLine("Total expenses", "Total expenses 880.00 730.00");

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.figures().get(TOTAL_EXPENSES).value()).isEqualByComparingTo("800");
        assertThat(reading.agreed()).doesNotContain(TOTAL_EXPENSES).contains(REVENUE);
        assertProblem(reading, Problem.Kind.READINGS_DIFFER, TOTAL_EXPENSES);
    }

    @Test
    void theSecondReadingDoesNotTakeANoteNumberForAFigure() {
        MadePages page = profitAndLoss().fileLine("Finance costs", "Finance costs 13 18.00");

        Reading reading = read(pages(balanceSheet(), page));

        assertProblem(reading, Problem.Kind.READINGS_DIFFER, FINANCE_COSTS);
        assertThat(reading.agreed()).doesNotContain(FINANCE_COSTS);
    }

    @Test
    void reportsNumbersItCannotRead() {
        MadePages page = profitAndLoss().row("Exceptional items", "1,23,45", "1.00");

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.figures()).doesNotContainKey(EXCEPTIONAL_ITEMS);
        assertProblem(reading, Problem.Kind.NUMBER, EXCEPTIONAL_ITEMS);
    }

    @Test
    void combinesABanksEquityLiabilitiesAndExpenses() {
        MadePages sheet = MadePages.balanceSheetHeading()
                .text("CAPITAL AND LIABILITIES")
                .row("Capital", "1", "100.00", "100.00")
                .row("Reserves and surplus", "2", "900.00", "800.00")
                .row("Deposits", "3", "7,000.00", "6,000.00")
                .row("Borrowings", "4", "1,500.00", "1,400.00")
                .row("Other liabilities and provisions", "5", "500.00", "400.00")
                .row("Total", "10,000.00", "8,700.00")
                .text("ASSETS")
                .row("Cash and balances with Reserve Bank of India", "6", "600.00", "500.00")
                .row("Advances", "7", "9,400.00", "8,200.00")
                .row("Total", "10,000.00", "8,700.00");
        MadePages income = MadePages.profitAndLossHeading()
                .text("INCOME")
                .row("Interest earned", "800.00", "700.00")
                .row("Other income", "200.00", "180.00")
                .row("Total", "1,000.00", "880.00")
                .text("EXPENDITURE")
                .row("Interest expended", "400.00", "350.00")
                .row("Operating expenses", "200.00", "180.00")
                .row("Provisions (other than tax) and contingencies", "100.00", "110.00")
                .row("Total", "700.00", "640.00");

        Reading reading = reader.read(ReportingKind.BANK, YEAR_END, COMPANY, pages(sheet, income));

        assertValue(reading, EQUITY, "1000", "900");
        assertValue(reading, TOTAL_LIABILITIES, "9000", "7800");
        assertValue(reading, TOTAL_ASSETS, "10000", "8700");
        assertValue(reading, TOTAL_EXPENSES, "700", "640");
        assertValue(reading, REVENUE, "800", "700");
        assertValue(reading, INTEREST_EARNED, "800", "700");
        assertValue(reading, INTEREST_EXPENDED, "400", "350");
        assertValue(reading, ADVANCES, "9400", "8200");
        assertThat(reading.summed()).contains(EQUITY, ADVANCES, TOTAL_ASSETS);
        assertThat(reading.figures()).doesNotContainKeys(BORROWINGS_LONG, BORROWINGS_SHORT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Employees stock options outstanding", "Employees stock options/units outstanding",
            "Employee stock options/units outstanding"})
    void addsTheStockOptionsToABanksEquity(String options) {
        Reading reading = readBank(bankSheet("Capital", options, "Reserves and surplus", "Deposits"));

        assertValue(reading, EQUITY, "1050", "940");
    }

    // Left out, the sum would be too small and nothing would say so.
    @ParameterizedTest
    @CsvSource({"Capital, Options granted to staff, Reserves and surplus, Deposits",
            "Capital, Reserves and surplus, Options granted to staff, Deposits"})
    void leavesABanksEquityUnknownWithALineAmongItsPartsUnmatched(String first, String second, String third,
            String fourth) {
        Reading reading = readBank(bankSheet(first, second, third, fourth));

        assertThat(reading.figures()).doesNotContainKey(EQUITY);
        assertProblem(reading, Problem.Kind.PART_MISSING, EQUITY);
    }

    // A bank's appropriations end in a "TOTAL" too, which is no expense.
    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
            "TOTAL EXPENDITURE, III. PROFIT/(LOSS), IV. APPROPRIATIONS/TRANSFERS",
            "TOTAL EXPENDITURE, none, none",
            "none, III. PROFIT/(LOSS), none",
            "none, none, IV. APPROPRIATIONS/TRANSFERS"})
    void takesNoBankExpensesFromTheAppropriations(String total, String profit, String appropriations) {
        MadePages income = MadePages.profitAndLossHeading()
                .text("II. EXPENDITURE")
                .row("Interest expended", "400.00", "350.00")
                .row("Operating expenses", "200.00", "180.00")
                .row("Provisions and contingencies", "100.00", "110.00");
        if (total != null) {
            income.row(total, "700.00", "640.00");
        }
        if (profit != null) {
            income.text(profit);
        }
        income.row("Net profit for the year", "300.00", "240.00")
                .row("Profit brought forward", "500.00", "400.00");
        if (appropriations != null) {
            income.text(appropriations);
        }
        income.row("TOTAL", "800.00", "640.00");

        Reading reading = reader.read(ReportingKind.BANK, YEAR_END, COMPANY,
                List.of(income.page(5, PROFIT_AND_LOSS)));

        assertThat(reading.figures()).containsKey(INTEREST_EXPENDED).doesNotContainKey(TOTAL_EXPENSES);
    }

    // Left out, the liabilities would be too small and nothing would say so.
    @ParameterizedTest
    @ValueSource(strings = {
            "Capital|Reserves and surplus|Deposits|Borrowings|Policyholders' funds|Other liabilities and provisions",
            "Capital|Reserves and surplus|Deposits|Borrowings|Other liabilities and provisions|Policyholders' funds",
            "Capital|Reserves and surplus|Policyholders' funds|Deposits|Borrowings|Other liabilities and provisions",
            "Capital|Reserves and surplus|Policyholders' funds|Minority interest|Deposits|Borrowings"
                    + "|Other liabilities and provisions",
            "Capital|Reserves and surplus|Minority interest 2A|Deposits|Borrowings|Other liabilities and provisions"})
    void leavesABanksLiabilitiesUnknownWithALineAmongThemUnmatched(String lines) {
        Reading reading = readBank(liabilities(lines));

        assertThat(reading.figures()).doesNotContainKey(TOTAL_LIABILITIES);
        assertProblem(reading, Problem.Kind.PART_MISSING, TOTAL_LIABILITIES);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Capital|Options granted to staff|Reserves and surplus|Deposits|Borrowings|Other liabilities and provisions",
            "Capital|Reserves and surplus|Minority interest|Deposits|Borrowings|Other liabilities and provisions"})
    void readsABanksLiabilitiesWithNoLineAmongThemUnmatched(String lines) {
        Reading reading = readBank(liabilities(lines));

        assertValue(reading, TOTAL_LIABILITIES, "300", "270");
    }

    private static MadePages liabilities(String lines) {
        MadePages sheet = MadePages.balanceSheetHeading().text("CAPITAL AND LIABILITIES");
        for (String line : lines.split("\\|")) {
            sheet.row(line, "100.00", "90.00");
        }
        return sheet.row("TOTAL", "700.00", "630.00")
                .text("ASSETS")
                .row("Investments", "700.00", "630.00")
                .row("TOTAL", "700.00", "630.00");
    }

    private Reading readBank(MadePages sheet) {
        return reader.read(ReportingKind.BANK, YEAR_END, COMPANY, pages(sheet, profitAndLoss()));
    }

    private static MadePages bankSheet(String... lines) {
        MadePages sheet = MadePages.balanceSheetHeading().text("CAPITAL AND LIABILITIES");
        for (String line : lines) {
            String current = switch (line) {
                case "Capital" -> "100.00";
                case "Reserves and surplus" -> "900.00";
                case "Deposits" -> "8,950.00";
                default -> "50.00";
            };
            String previous = switch (line) {
                case "Capital" -> "100.00";
                case "Reserves and surplus" -> "800.00";
                case "Deposits" -> "7,760.00";
                default -> "40.00";
            };
            sheet.row(line, current, previous);
        }
        return sheet.row("Total", "10,000.00", "8,700.00");
    }

    @Test
    void checksEarningsPerShareAgainstTheShareCount() {
        MadePages right = profitAndLoss().row("Number of equity shares outstanding (in crore)", "10.00", "10.00");
        MadePages wrong = profitAndLoss().row("Number of equity shares outstanding (in lakhs)", "10.00", "10.00");

        Reading good = read(pages(balanceSheet(), right));
        Reading bad = read(pages(balanceSheet(), wrong));

        assertThat(good.figures().get(SHARES_OUTSTANDING).value()).isEqualByComparingTo("100000000");
        assertThat(good.problems()).isEmpty();
        assertProblem(bad, Problem.Kind.EPS_SHARES, EPS_BASIC);
    }

    @Test
    void readsNothingForAnInsurerAsNoLabelsExist() {
        Reading reading = reader.read(ReportingKind.INSURER, YEAR_END, COMPANY, pages(balanceSheet(), profitAndLoss()));

        assertThat(reading.figures()).isEmpty();
    }

    @Test
    void readsTheUnitFromACaptionThatAlsoSpeaksOfShares() {
        MadePages page = MadePages.titled()
                .text("(Rs. in crore, except shares and per share data)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "150.00", "140.00")
                .row("Total expenses", "800.00", "730.00");

        assertValue(read(List.of(page.page(5, PROFIT_AND_LOSS))), REVENUE, "1000", "900");
    }

    @Test
    void agreesOnNothingWhenTheSecondReadingFindsNoHeadings() {
        MadePages page = profitAndLoss().fileLine("Particulars", "Particulars");
        page.fileLine("Standalone", "Statement of Profit and Loss");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertValue(reading, REVENUE, "1000", "900");
        assertThat(reading.agreed()).isEmpty();
        assertThat(reading.problems()).extracting(Problem::kind).contains(Problem.Kind.READINGS_DIFFER);
    }

    @Test
    void doesNotTakeTheEndOfAWrappedLabelForAWholeOne() {
        MadePages page = profitAndLossWithout("Total tax expense", "Current tax", "Deferred tax")
                .text("Profit before share of associates and")
                .row("tax expense", "7.00", "8.00");

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.figures()).doesNotContainKey(TAX);
        assertProblem(reading, Problem.Kind.WRAPPED_LABEL, TAX);
    }

    @Test
    void readsLowerCaseLabelsDirectlyUnderASectionHeading() {
        MadePages page = MadePages.profitAndLossHeading()
                .row("Revenue from operations", "1,000.00", "900.00")
                .text("Earnings per share")
                .row("(a) basic", "18.50", "16.20");

        assertValue(read(List.of(page.page(5, PROFIT_AND_LOSS))), EPS_BASIC, "18.50", "16.20");
    }

    @Test
    void readsNothingFromQuarterlyOrPartYearColumns() {
        for (String heading : List.of("Quarter ended", "Nine months ended", "Half year ended",
                "Half-yearly results", "3 months ended")) {
            MadePages page = MadePages.titled()
                    .text("(₹ in crore)")
                    .text(heading)
                    .header("Particulars", "31 March 2025", "31 March 2024")
                    .row("Revenue from operations", "1,000.00", "900.00")
                    .row("Other income", "50.00", "40.00");

            assertNothingRead(read(List.of(page.page(5, PROFIT_AND_LOSS))), Problem.Kind.YEAR_HEADING);
        }
    }

    @Test
    void leavesAnItemUnreadWhenItsTotalAndItsPartsDiffer() {
        MadePages sheet = MadePages.balanceSheetHeading()
                .row("Total non-current liabilities", "150.00", "140.00")
                .row("Total current liabilities", "250.00", "210.00")
                .row("Total liabilities", "410.00", "350.00");

        Reading reading = read(List.of(sheet.page(4, BALANCE_SHEET)));

        assertThat(reading.figures()).doesNotContainKey(TOTAL_LIABILITIES);
        assertProblem(reading, Problem.Kind.ALTERNATIVES_DIFFER, TOTAL_LIABILITIES);
    }

    @Test
    void joinsBracketsPrintedApartFromTheirNumber() {
        MadePages page = MadePages.profitAndLossHeading()
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Profit before tax", "250.00", "210.00")
                .piece("(", 385, 388)
                .piece(")", 420.5f, 423.5f)
                .fileLine("Profit before tax", "Profit before tax ( 250.00 ) 210.00");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertValue(reading, PROFIT_BEFORE_TAX, "-250", "210");
        assertThat(reading.agreed()).contains(PROFIT_BEFORE_TAX);
    }

    @Test
    void aDashDirectlyBeforeAFigureIsUnreadable() {
        for (String dash : List.of("-", "\u2013", "\u2212")) {
            MadePages apart = MadePages.profitAndLossHeading()
                    .row("Revenue from operations", "1,000.00", "900.00")
                    .row("Profit before tax", "250.00", "210.00")
                    .piece(dash, 384, 388);
            MadePages attached = MadePages.profitAndLossHeading()
                    .row("Revenue from operations", "1,000.00", "900.00")
                    .row("Profit before tax", dash + "250.00", "210.00");

            for (MadePages page : List.of(apart, attached)) {
                Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

                assertThat(reading.figures()).containsKey(REVENUE).doesNotContainKey(PROFIT_BEFORE_TAX);
                assertProblem(reading, Problem.Kind.NUMBER, PROFIT_BEFORE_TAX);
            }
        }
    }

    @Test
    void takesAShareCountInPlainNumbers() {
        MadePages page = profitAndLoss()
                .row("Number of equity shares outstanding (Nos.)", "10,00,00,000", "10,00,00,000");

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.figures().get(SHARES_OUTSTANDING).value()).isEqualByComparingTo("100000000");
        assertThat(reading.figures().get(SHARES_OUTSTANDING).unitScale()).isEqualByComparingTo("1");
        assertThat(reading.problems()).isEmpty();
    }

    @Test
    void leavesAShareCountWithoutAUnitUnread() {
        MadePages page = profitAndLoss().row("Number of equity shares outstanding", "10.00", "10.00");

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.figures()).doesNotContainKey(SHARES_OUTSTANDING);
        assertProblem(reading, Problem.Kind.UNIT, SHARES_OUTSTANDING);
    }

    @Test
    void readsAnNbfcsLoansLiabilitiesAndMinorityInterest() {
        MadePages sheet = MadePages.balanceSheetHeading()
                .row("Loans", "700.00", "600.00")
                .row("Equity share capital", "100.00", "100.00")
                .row("Other equity", "400.00", "350.00")
                .row("Non-controlling interests", "30.00", "20.00")
                .row("Total financial liabilities", "300.00", "280.00")
                .row("Total non-financial liabilities", "70.00", "50.00");

        Reading reading = reader.read(ReportingKind.NBFC, YEAR_END, COMPANY, List.of(sheet.page(4, BALANCE_SHEET)));

        assertValue(reading, ADVANCES, "700", "600");
        assertValue(reading, EQUITY, "500", "450");
        assertValue(reading, MINORITY_INTEREST, "30", "20");
        assertValue(reading, TOTAL_LIABILITIES, "370", "330");
    }

    @Test
    void holdsTaxWhenTheBlockHasATaxLineThatMatchesNothing() {
        for (String label : List.of("Short provision of tax for earlier years", "MAT credit entitlement")) {
            MadePages page = profitAndLossWithTaxBlock(label);

            Reading reading = read(pages(balanceSheet(), page));

            assertThat(reading.figures()).containsKey(PROFIT_AFTER_TAX).doesNotContainKey(TAX);
            assertProblem(reading, Problem.Kind.TAX_LINE, TAX);
        }
    }

    @Test
    void anyUnmatchedLineUnderATaxHeadingHoldsTax() {
        MadePages page = MadePages.profitAndLossHeading()
                .row("Profit before tax", "250.00", "210.00")
                .text("Tax expense:")
                .row("Current tax", "60.00", "50.00")
                .row("Adjustment for earlier years", "1.00", "1.00")
                .row("Deferred tax", "5.00", "2.00")
                .row("Profit for the year", "184.00", "157.00");

        assertThat(read(List.of(page.page(5, PROFIT_AND_LOSS))).figures()).doesNotContainKey(TAX);
    }

    @Test
    void taxLinesOfOtherBlocksDoNotHoldTax() {
        MadePages page = profitAndLoss().row("Income tax on other comprehensive income", "1.00", "1.00");

        assertValue(read(pages(balanceSheet(), page)), TAX, "65", "48");
    }

    @Test
    void doesNotFileCurrentBorrowingsAsLongTermUnderAnUnknownHeading() {
        for (List<String> heading : List.of(List.of("Current", "liabilities"), List.of("Short-term liabilities"),
                List.of("Current liabilities and provisions"), List.of("Amounts due within a year"))) {
            MadePages sheet = MadePages.balanceSheetHeading()
                    .text("Non-current liabilities")
                    .row("Provisions", "150.00", "140.00")
                    .row("Total non-current liabilities", "150.00", "140.00");
            heading.forEach(sheet::text);
            sheet.row("Borrowings", "50.00", "60.00");

            Reading reading = read(List.of(sheet.page(4, BALANCE_SHEET)));

            assertThat(reading.figures()).as(heading.toString())
                    .doesNotContainKeys(BORROWINGS_LONG, BORROWINGS_SHORT);
        }
    }

    @Test
    void readsNoBorrowingsUnlessBothLiabilityHeadingsAreFound() {
        MadePages sheet = MadePages.balanceSheetHeading()
                .text("Non-current liabilities")
                .row("Provisions", "150.00", "140.00")
                .text("Payable later")
                .row("Borrowings", "50.00", "60.00");

        Reading reading = read(List.of(sheet.page(4, BALANCE_SHEET)));

        assertThat(reading.figures()).doesNotContainKey(BORROWINGS_LONG);
        assertProblem(reading, Problem.Kind.HEADING, BORROWINGS_LONG);
    }

    @Test
    void readsBorrowingsBelowTheFinancialLiabilitiesSubheading() {
        MadePages sheet = MadePages.balanceSheetHeading()
                .text("Non-current liabilities")
                .text("(a) Financial liabilities")
                .row("(i) Borrowings", "150.00", "140.00")
                .text("Current liabilities")
                .text("(a) Financial liabilities")
                .row("(i) Borrowings", "50.00", "60.00");

        Reading reading = read(List.of(sheet.page(4, BALANCE_SHEET)));

        assertValue(reading, BORROWINGS_LONG, "150", "140");
        assertValue(reading, BORROWINGS_SHORT, "50", "60");
    }

    @Test
    void readsNothingUnderAUnitCaptionItDoesNotKnow() {
        for (String caption : List.of("(₹ in hundreds)", "(Rs. in lakh crore)", "Rupees in '00,000")) {
            MadePages page = profitAndLoss().text(caption);

            assertNothingRead(read(pages(balanceSheet(), page)), Problem.Kind.UNIT);
        }
    }

    @Test
    void knowsTheShortFormsOfCroreAndMillion() {
        for (List<String> unit : List.of(List.of("(₹ in Cr.)", "10000000"), List.of("(Rs. Mn)", "1000000"))) {
            MadePages page = MadePages.titled()
                    .text(unit.get(0))
                    .header("Particulars", "31 March 2025", "31 March 2024")
                    .row("Revenue from operations", "1,000.00", "900.00")
                    .row("Other income", "50.00", "40.00");

            assertThat(read(List.of(page.page(5, PROFIT_AND_LOSS))).unitScale())
                    .isEqualByComparingTo(unit.get(1));
        }
    }

    @Test
    void theVersionChangesWithTheRules() {
        assertThat(read(pages(balanceSheet(), profitAndLoss())).readerVersion())
                .matches("6-[0-9a-f]{12}");
    }

    @Test
    void readsColumnsHeadedByFinancialYears() {
        MadePages page = financialYearColumns("2024-25", "2023-24");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertValue(reading, REVENUE, "1000", "900");
        assertThat(reading.agreed()).contains(REVENUE);
    }

    @Test
    void readsNoFinancialYearColumnsForAYearNotEndingInMarch() {
        MadePages page = financialYearColumns("2024-25", "2023-24");

        Reading reading = reader.read(ReportingKind.GENERAL, LocalDate.of(2024, 12, 31), COMPANY,
                List.of(page.page(5, PROFIT_AND_LOSS)));

        assertNothingRead(reading, Problem.Kind.YEAR_HEADING);
    }

    @Test
    void identifiersInASignatureBlockMakeNoColumn() {
        MadePages page = profitAndLoss().identifiers(MadePages.CURRENT + 30);

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.problems()).isEmpty();
        assertValue(reading, REVENUE, "1000", "900");
    }

    @Test
    void aRunningFooterDrawnFirstIsNotTheFirstDataRow() {
        for (String footer : List.of("Annual Report 113", "Integrated Annual Report 2024-25 113")) {
            MadePages page = profitAndLoss().footer(footer, 0);

            Reading reading = read(pages(balanceSheet(), page));

            assertThat(reading.problems()).as(footer).isEmpty();
            assertThat(reading.agreed()).as(footer).contains(REVENUE, PROFIT_AFTER_TAX);
        }
    }

    @Test
    void aYearInAFooterAmongTheHeadingsDoesNotSwapTheColumns() {
        MadePages page = profitAndLoss().footer("Annual Report 2023-24", 4);

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.problems()).isEmpty();
        assertThat(reading.agreed()).contains(REVENUE);
    }

    @Test
    void holdsEverythingFromAPageTitledByAnotherCompany() {
        MadePages other = MadePages.untitled()
                .text("Acme Retail Limited")
                .text("Consolidated Statement of Profit and Loss")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "10.00", "9.00")
                .row("Other income", "5.00", "4.00")
                .text("Acme Widgets Limited");

        assertNothingRead(read(List.of(other.page(5, PROFIT_AND_LOSS))), Problem.Kind.ENTITY);
    }

    @Test
    void holdsAPageWhoseCompanyIsUnknown() {
        MadePages unnamed = MadePages.untitled()
                .text("Consolidated Statement of Profit and Loss")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "10.00", "9.00")
                .row("Other income", "5.00", "4.00");

        assertNothingRead(read(List.of(unnamed.page(5, PROFIT_AND_LOSS))), Problem.Kind.ENTITY);
    }

    @Test
    void holdsAPageWithAnUnreadableTitleThoughItsFooterNamesTheCompany() {
        MadePages garbled = MadePages.untitled()
                .text("CAolimdea tFedin ancial")
                .text("Consolidated Statement of Profit and Loss")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "10.00", "9.00")
                .row("Other income", "5.00", "4.00")
                .text("286 Acme Widgets Limited");

        assertNothingRead(read(List.of(garbled.page(5, PROFIT_AND_LOSS))), Problem.Kind.ENTITY);
    }

    @Test
    void takesTheCompanyFromARunningFooterAndForTheContinuationPage() {
        MadePages first = MadePages.untitled()
                .text("Consolidated Financial Statements")
                .text("Consolidated Statement of Profit and Loss")
                .text("For the year ended 31st March, 2025")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "50.00", "40.00")
                .text("196 Acme Widgets Limited");
        MadePages second = MadePages.untitled()
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Profit before tax", "250.00", "210.00")
                .row("Total expenses", "800.00", "730.00");

        Reading reading = read(List.of(first.page(5, PROFIT_AND_LOSS), second.page(6, PROFIT_AND_LOSS)));

        assertValue(reading, REVENUE, "1000", "900");
        assertValue(reading, PROFIT_BEFORE_TAX, "250", "210");
        assertNothingRead(read(List.of(first.page(5, PROFIT_AND_LOSS), second.page(9, PROFIT_AND_LOSS))),
                Problem.Kind.ENTITY);
    }

    private static final String REPORT_FOOTER = "Integrated Annual Report 2024-25 113";
    private static final String COMPANY_FOOTER = "114 " + MadePages.COMPANY;

    @Test
    void takesTheCompanyFromTheFacingFooterOfTheStatementsNextPage() {
        for (List<String> footers : List.of(List.of(REPORT_FOOTER, COMPANY_FOOTER),
                List.of("113 Annual Report 2024-25", MadePages.COMPANY + " 114"))) {
            Reading reading = read(spread(footers.get(0), carriedOn(footers.get(1))));

            assertValue(reading, REVENUE, "1000", "900");
            assertValue(reading, PROFIT_BEFORE_TAX, "250", "210");
        }
    }

    @Test
    void takesNoFacingFooterUnlessThePageEndsInTheReportsOwn() {
        for (String footer : List.of("(₹ in crore)", "113", "Annual Report 2024-25",
                "113 Acme Retail Limited", "Acme Retail Annual Report 2024-25 113")) {
            assertNothingRead(read(spread(footer, carriedOn(COMPANY_FOOTER))), Problem.Kind.ENTITY);
        }
    }

    @Test
    void takesNoFacingFooterThatIsNotTheCompanysNextPage() {
        for (String footer : List.of("112 " + MadePages.COMPANY, "116 " + MadePages.COMPANY,
                MadePages.COMPANY, "114 Acme Retail Limited", "Integrated Annual Report 2024-25 114")) {
            assertNothingRead(read(spread(REPORT_FOOTER, carriedOn(footer))), Problem.Kind.ENTITY);
        }
    }

    @Test
    void takesNoFacingFooterWithAnotherCompanysNameBesideIt() {
        for (String other : List.of("Acme Retail Limited", "113 Acme Retail Ltd.", "Acme Retail LLC",
                "Acme Retail Private Limited (formerly " + MadePages.COMPANY + ")")) {
            MadePages first = firstSide(other).text(REPORT_FOOTER);
            MadePages second = carriedOn(other).text(COMPANY_FOOTER);

            assertNothingRead(read(List.of(first.page(5, PROFIT_AND_LOSS),
                    carriedOn(COMPANY_FOOTER).page(6, PROFIT_AND_LOSS))), Problem.Kind.ENTITY);
            assertNothingRead(read(spread(REPORT_FOOTER, second)), Problem.Kind.ENTITY);
        }
    }

    @Test
    void anAuditorsOrTheCompanysOwnSignatureBesideTheFooterIsNoOtherCompany() {
        MadePages first = firstSide("For Made Up Auditors LLP").text(MadePages.COMPANY).text(REPORT_FOOTER);

        Reading reading = read(List.of(first.page(5, PROFIT_AND_LOSS),
                carriedOn(COMPANY_FOOTER).page(6, PROFIT_AND_LOSS)));

        assertValue(reading, REVENUE, "1000", "900");
    }

    @Test
    void takesNoYearForAPageNumber() {
        for (String footer : List.of("Annual Report 2024", "Integrated Annual Report 2024")) {
            assertNothingRead(read(spread(footer, carriedOn("2025 " + MadePages.COMPANY))),
                    Problem.Kind.ENTITY);
        }
    }

    @Test
    void takesNoFooterFromAPageThatDoesNotCarryTheStatementOn() {
        MadePages titled = MadePages.profitAndLossHeading()
                .row("Profit before tax", "250.00", "210.00")
                .row("Current tax", "60.00", "50.00")
                .text(COMPANY_FOOTER);
        PageText first = firstSide(REPORT_FOOTER).page(5, PROFIT_AND_LOSS);

        assertNothingRead(read(List.of(first, titled.page(6, PROFIT_AND_LOSS))), Problem.Kind.ENTITY);
        assertNothingRead(read(List.of(first, carriedOn(COMPANY_FOOTER).page(7, PROFIT_AND_LOSS))),
                Problem.Kind.ENTITY);
        assertNothingRead(read(List.of(first, carriedOn(COMPANY_FOOTER).page(6, BALANCE_SHEET))),
                Problem.Kind.ENTITY);
    }

    @Test
    void takesNoFacingFooterForASubsidiarysPage() {
        MadePages subsidiary = MadePages.untitled()
                .text("Consolidated Financial Statements")
                .text("Acme Retail Limited")
                .text("Consolidated Statement of Profit and Loss")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "50.00", "40.00")
                .text(REPORT_FOOTER);

        assertNothingRead(read(List.of(subsidiary.page(5, PROFIT_AND_LOSS),
                carriedOn(COMPANY_FOOTER).page(6, PROFIT_AND_LOSS))), Problem.Kind.ENTITY);
    }

    private static MadePages firstSide(String footer) {
        return MadePages.untitled()
                .text("Consolidated Financial Statements")
                .text("Consolidated Statement of Profit and Loss")
                .text("For the year ended 31st March, 2025")
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "50.00", "40.00")
                .text(footer);
    }

    private static MadePages carriedOn(String footer) {
        return MadePages.untitled()
                .text("(₹ in crore)")
                .header("Particulars", "31 March 2025", "31 March 2024")
                .row("Profit before tax", "250.00", "210.00")
                .row("Current tax", "60.00", "50.00")
                .text(footer);
    }

    private static List<PageText> spread(String firstFooter, MadePages second) {
        return List.of(firstSide(firstFooter).page(5, PROFIT_AND_LOSS), second.page(6, PROFIT_AND_LOSS));
    }

    @Test
    void holdsEverythingWhenNoCompanyIsGiven() {
        Reading reading = reader.read(ReportingKind.GENERAL, YEAR_END, " ",
                pages(balanceSheet(), profitAndLoss()));

        assertNothingRead(reading, Problem.Kind.ENTITY);
    }

    @Test
    void holdsASubsidiarysPageThoughItNamesItsParent() {
        List<List<String>> titles = List.of(
                List.of("Acme Retail LLC"), List.of("Acme Retail Inc."), List.of("Acme Retail GmbH"),
                List.of("Acme Retail LLP"), List.of("Acme Retail"),
                List.of("Acme Retail Private Limited (formerly " + COMPANY + ")"),
                List.of("Acme Retail Limited | 285"),
                List.of("(a wholly owned subsidiary of", COMPANY),
                List.of(COMPANY, "Balance Sheet of Acme Retail Limited as at 31 March 2025"),
                List.of("Consolidated Financial Statements", "Statement of Profit and Loss - Acme Retail"),
                List.of("Consolidated Financial Statements", "Statement of Profit and Loss (Acme Retail)"));
        for (List<String> title : titles) {
            MadePages page = MadePages.untitled();
            title.forEach(page::text);
            page.text("Consolidated Statement of Profit and Loss")
                    .text("(₹ in crore)")
                    .header("Particulars", "31 March 2025", "31 March 2024")
                    .row("Revenue from operations", "10.00", "9.00")
                    .row("Other income", "5.00", "4.00")
                    .text("286 " + COMPANY);

            assertNothingRead(read(List.of(page.page(5, PROFIT_AND_LOSS))), Problem.Kind.ENTITY);
        }
    }

    @Test
    void takesNoNotesPageForAContinuationOfAStatement() {
        for (String opening : List.of("Notes to the Standalone Financial Statements",
                "Consolidated Financial Statements", "Loans repayable between 2025 and 2026")) {
            MadePages notes = MadePages.untitled()
                    .text(opening)
                    .text("(₹ in crore)")
                    .header("Particulars", "31 March 2025", "31 March 2024")
                    .row("Other income", "5.00", "4.00")
                    .row("Total expenses", "800.00", "730.00");

            Reading reading = read(List.of(profitAndLoss().page(5, PROFIT_AND_LOSS),
                    notes.page(6, PROFIT_AND_LOSS)));

            assertNothingRead(reading, Problem.Kind.ENTITY);
        }
    }

    @Test
    void holdsTheProfitWhenAnUnmatchedShareOfProfitFollowsIt() {
        MadePages page = MadePages.profitAndLossHeading()
                .row("Profit before tax", "120.00", "100.00")
                .row("Current tax", "25.00", "23.00")
                .row("Profit after tax", "95.00", "77.00")
                .row("Add: Share of profit of joint ventures (net)", "4.00", "3.00")
                .row("Net result", "99.00", "80.00");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertThat(reading.figures()).doesNotContainKey(PROFIT_AFTER_TAX);
        assertProblem(reading, Problem.Kind.SHARE_AFTER_PROFIT, PROFIT_AFTER_TAX);
    }

    @Test
    void numbersInASignatureBlockMakeNoColumn() {
        MadePages page = profitAndLoss().signatures(MadePages.CURRENT + 30);

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.problems()).isEmpty();
        assertValue(reading, REVENUE, "1000", "900");
    }

    @Test
    void membershipNumbersAloneMakeNoColumn() {
        MadePages page = profitAndLoss().membershipNumbers(MadePages.CURRENT + 30);

        Reading reading = read(pages(balanceSheet(), page));

        assertThat(reading.problems()).isEmpty();
        assertValue(reading, REVENUE, "1000", "900");
    }

    @Test
    void readsAProfitWithTheShareOfAssociatesBelowTheTax() {
        MadePages page = associates("95.00", "99.00");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertValue(reading, PROFIT_BEFORE_TAX, "120", "100");
        assertValue(reading, OTHER_AFTER_TAX, "4", "3");
        assertValue(reading, PROFIT_AFTER_TAX, "99", "80");
        assertThat(reading.problems()).isEmpty();
    }

    @Test
    void holdsTheProfitWhenTheShareOfAssociatesDoesNotExplainTheTwoProfits() {
        MadePages page = associates("95.00", "110.00");

        Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

        assertThat(reading.figures()).doesNotContainKey(PROFIT_AFTER_TAX);
        assertProblem(reading, Problem.Kind.LABEL_TWICE, PROFIT_AFTER_TAX);
    }

    @Test
    void takesNoShareOfAssociatesPrintedAboveTheTax() {
        MadePages page = MadePages.profitAndLossHeading()
                .row("Share of profit / (loss) of associates and joint ventures", "4.00", "3.00")
                .row("Profit before tax", "124.00", "103.00")
                .row("Current tax", "25.00", "23.00")
                .row("Profit for the year", "99.00", "80.00");

        assertThat(read(List.of(page.page(5, PROFIT_AND_LOSS))).figures()).doesNotContainKey(OTHER_AFTER_TAX);
    }

    @Test
    void readsTheDepletionWordingAndEarningsPerShareUnderAFaceValueHeading() {
        for (String glyph : List.of("\u20b9", "H", "I", "K")) {
            MadePages page = MadePages.profitAndLossHeading()
                    .row("Depreciation / Amortisation and Depletion Expense", "17.00", "18.00")
                    .text("Earnings per equity share of face value of " + glyph + " 10 each")
                    .row("Basic (in " + glyph + ")", "32.40", "26.06")
                    .row("Diluted (in " + glyph + ")", "32.30", "26.00");

            Reading reading = read(List.of(page.page(5, PROFIT_AND_LOSS)));

            assertValue(reading, DEPRECIATION, "17", "18");
            assertValue(reading, EPS_BASIC, "32.40", "26.06");
            assertValue(reading, EPS_DILUTED, "32.30", "26.00");
        }
    }

    private static MadePages associates(String afterTax, String forTheYear) {
        return MadePages.profitAndLossHeading()
                .row("Profit Before Share of Profit / (Loss) of Associates / Joint Ventures and Tax",
                        "120.00", "100.00")
                .row("Current tax", "20.00", "18.00")
                .row("Deferred tax", "5.00", "5.00")
                .row("Profit After Tax", afterTax, "77.00")
                .row("Share of Profit / (Loss) of Associate and Joint Ventures", "4.00", "3.00")
                .row("Profit for the year", forTheYear, "80.00");
    }

    private static MadePages financialYearColumns(String current, String previous) {
        return MadePages.titled()
                .text("(₹ in crore)")
                .header("Particulars", current, previous)
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Other income", "50.00", "40.00")
                .row("Total expenses", "800.00", "730.00");
    }

    private static MadePages profitAndLossWithout(String... labels) {
        MadePages page = profitAndLoss();
        for (String label : labels) {
            page.without(label);
        }
        return page;
    }

    /** A tax block with no printed total. */
    private static MadePages profitAndLossWithTaxBlock(String extra) {
        return MadePages.profitAndLossHeading()
                .row("Revenue from operations", "1,000.00", "900.00")
                .row("Profit before tax", "250.00", "210.00")
                .row("Current tax", "60.00", "50.00")
                .row(extra, "1.00", "1.00")
                .row("Deferred tax", "5.00", "2.00")
                .row("Profit for the year", "184.00", "157.00");
    }

    private MadePages balanceSheetWith(String label, String current, String previous) {
        MadePages sheet = MadePages.balanceSheetHeading()
                .text("Current assets")
                .row(label, current, previous)
                .row("Cash and cash equivalents", "100.00", "80.00")
                .row("Total current assets", "300.00", "260.00");
        return sheet;
    }

    private Reading read(List<PageText> pages) {
        return reader.read(ReportingKind.GENERAL, YEAR_END, COMPANY, pages);
    }

    private static void assertValue(Reading reading, Item item, String current, String previous) {
        ReadFigure figure = reading.figures().get(item);
        assertThat(figure).as(item.code()).isNotNull();
        assertThat(figure.value()).as(item.code()).isEqualByComparingTo(new BigDecimal(current));
        assertThat(figure.previous()).as(item.code()).isEqualByComparingTo(new BigDecimal(previous));
    }

    private static void assertProblem(Reading reading, Problem.Kind kind, Item item) {
        assertThat(reading.problems()).anyMatch(p -> p.kind() == kind && p.item() == item);
    }

    private static void assertNothingRead(Reading reading, Problem.Kind kind) {
        assertThat(reading.figures()).isEmpty();
        assertThat(reading.problems()).extracting(Problem::kind).contains(kind);
    }
}
