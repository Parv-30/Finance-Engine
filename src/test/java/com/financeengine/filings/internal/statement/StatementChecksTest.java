package com.financeengine.filings.internal.statement;

import static com.financeengine.filings.internal.statement.StatementSheetTest.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class StatementChecksTest {

    private static final BigDecimal CRORE = new BigDecimal("10000000");

    @ParameterizedTest
    @CsvSource({"general-example.csv,GENERAL", "bank-example.csv,BANK", "bank-example.csv,NBFC"})
    void theWorkedExamplesPassEveryCheckYearAfterYear(String file, ReportingKind kind) throws IOException {
        Optional<Amounts> previous = Optional.empty();
        for (SheetStatement statement : fixture(file)) {
            assertThat(StatementChecks.check(kind, statement.basis(), statement.amounts(), previous)).isEmpty();
            previous = Optional.of(statement.amounts());
        }
    }

    @Test
    void theUnbalancedFixtureIsHeld() throws IOException {
        SheetStatement statement = fixture("unbalanced-balance-sheet.csv").get(0);

        assertThat(StatementChecks.check(
                ReportingKind.GENERAL, statement.basis(), statement.amounts(), Optional.empty()))
                .extracting(Hold::check).containsExactly(Check.BALANCE_SHEET);
    }

    @ParameterizedTest
    @CsvSource({
            "TOTAL_ASSETS, BALANCE_SHEET",
            "REVENUE, PROFIT_BEFORE_TAX",
            "PROFIT_AFTER_TAX, PROFIT_AFTER_TAX"})
    void aSumMayBeOutByTwoReportedUnitsAndNoMore(Item item, Check check) {
        for (String off : List.of("2", "-2")) {
            assertThat(check(with(item, sound().get(item).add(new BigDecimal(off))))).isEmpty();
        }
        for (String off : List.of("2.01", "-2.01")) {
            assertThat(check(with(item, sound().get(item).add(new BigDecimal(off)))))
                    .extracting(Hold::check).containsExactly(check);
        }
    }

    @Test
    void theOptionalTermsCountInTheSumsWhenPresent() {
        Map<Item, BigDecimal> values = sound();
        values.put(Item.MINORITY_INTEREST, new BigDecimal("50"));
        values.put(Item.TOTAL_LIABILITIES, new BigDecimal("350"));
        values.put(Item.EXCEPTIONAL_ITEMS, new BigDecimal("-30"));
        values.put(Item.PROFIT_BEFORE_TAX, new BigDecimal("170"));
        values.put(Item.OTHER_AFTER_TAX, new BigDecimal("10"));
        values.put(Item.PROFIT_AFTER_TAX, new BigDecimal("130"));

        assertThat(check(values)).isEmpty();
    }

    @Test
    void aBanksMinorityInterestMaySitInsideItsLiabilities() {
        Map<Item, BigDecimal> values = sound();
        values.put(Item.MINORITY_INTEREST, new BigDecimal("50"));

        assertThat(StatementChecks.check(
                ReportingKind.BANK, Basis.CONSOLIDATED, amounts(values), Optional.empty())).isEmpty();
        // Only a bank prints it that way.
        for (ReportingKind kind : List.of(ReportingKind.GENERAL, ReportingKind.NBFC, ReportingKind.INSURER)) {
            assertThat(StatementChecks.check(kind, Basis.CONSOLIDATED, amounts(values), Optional.empty()))
                    .extracting(Hold::check).containsExactly(Check.BALANCE_SHEET);
        }
        values.put(Item.TOTAL_LIABILITIES, new BigDecimal("320"));
        assertThat(StatementChecks.check(
                ReportingKind.BANK, Basis.CONSOLIDATED, amounts(values), Optional.empty()))
                .extracting(Hold::check).containsExactly(Check.BALANCE_SHEET);
    }

    @ParameterizedTest
    @EnumSource(ReportingKind.class)
    void eachMissingRequiredItemHoldsAndIsNotReadAsZero(ReportingKind kind) {
        for (Item item : kind.requiredItems(Basis.CONSOLIDATED)) {
            Map<Item, BigDecimal> values = sound();
            values.remove(item);

            assertThat(StatementChecks.check(
                    kind, Basis.CONSOLIDATED, amounts(values), Optional.empty()))
                    .containsExactly(new Hold(Check.MISSING_ITEM, item.code() + " is missing"));
        }
    }

    @Test
    void theRequiredItemsByKindAndBasis() {
        Item[] common = {Item.REVENUE, Item.OTHER_INCOME, Item.TOTAL_EXPENSES, Item.PROFIT_BEFORE_TAX,
                Item.TAX, Item.PROFIT_AFTER_TAX, Item.TOTAL_ASSETS, Item.EQUITY, Item.TOTAL_LIABILITIES};

        assertThat(ReportingKind.INSURER.requiredItems(Basis.STANDALONE)).containsExactlyInAnyOrder(common);
        assertThat(ReportingKind.GENERAL.requiredItems(Basis.STANDALONE)).contains(common)
                .contains(Item.FINANCE_COSTS, Item.BORROWINGS_LONG, Item.BORROWINGS_SHORT)
                .hasSize(common.length + 3);
        for (ReportingKind lender : List.of(ReportingKind.BANK, ReportingKind.NBFC)) {
            assertThat(lender.requiredItems(Basis.STANDALONE)).contains(common)
                    .contains(Item.ADVANCES).hasSize(common.length + 1);
        }
        assertThat(ReportingKind.INSURER.requiredItems(Basis.CONSOLIDATED))
                .contains(Item.PROFIT_OWNERS).hasSize(common.length + 1);
    }

    @ParameterizedTest
    @CsvSource({
            "20,    1000,    false",
            "20,    1000.01, true",
            "1000,  20,      false",
            "1000,  19.99,   true",
            "20,    -1001,   true",
            "-20,   1000,    false",
            "0,     1000,    false",
            "1000,  0,       false"})
    void aMoneyItemFiftyTimesAwayFromTheYearBeforeIsHeld(String before, String now, boolean held) {
        Map<Item, BigDecimal> previous = sound();
        previous.put(Item.CASH, new BigDecimal(before));
        Map<Item, BigDecimal> current = sound();
        current.put(Item.CASH, new BigDecimal(now));

        List<Hold> holds = StatementChecks.check(ReportingKind.GENERAL, Basis.CONSOLIDATED,
                amounts(current), Optional.of(amounts(previous)));

        assertThat(holds).extracting(Hold::check)
                .containsExactlyElementsOf(held ? List.of(Check.SCALE_JUMP) : List.of());
    }

    @Test
    void theYearBeforeIsComparedInRupeesSoAChangeOfUnitIsNoJump() {
        Map<Item, BigDecimal> lakhs = sound();
        lakhs.replaceAll((item, value) -> value.multiply(new BigDecimal("100")));

        assertThat(StatementChecks.check(ReportingKind.GENERAL, Basis.CONSOLIDATED, amounts(sound()),
                Optional.of(new Amounts(new BigDecimal("100000"), lakhs)))).isEmpty();
    }

    @Test
    void aWrongUnitHoldsTheStatement() {
        assertThat(StatementChecks.check(ReportingKind.GENERAL, Basis.CONSOLIDATED,
                new Amounts(new BigDecimal("100000"), sound()), Optional.of(amounts(sound()))))
                .isNotEmpty()
                .allSatisfy(hold -> assertThat(hold.check()).isEqualTo(Check.SCALE_JUMP));
    }

    @Test
    void figuresThatAreNotMoneyAreNotComparedWithTheYearBefore() {
        Map<Item, BigDecimal> previous = sound();
        previous.put(Item.EPS_BASIC, new BigDecimal("0.1"));
        previous.put(Item.SHARES_OUTSTANDING, new BigDecimal("1000"));
        previous.put(Item.NET_NPA_PERCENT, new BigDecimal("0.01"));
        Map<Item, BigDecimal> current = sound();
        current.put(Item.EPS_BASIC, new BigDecimal("100"));
        current.put(Item.SHARES_OUTSTANDING, new BigDecimal("1000000"));
        current.put(Item.NET_NPA_PERCENT, new BigDecimal("5"));

        assertThat(StatementChecks.check(ReportingKind.GENERAL, Basis.CONSOLIDATED,
                amounts(current), Optional.of(amounts(previous)))).isEmpty();
    }

    private static List<Hold> check(Map<Item, BigDecimal> values) {
        return StatementChecks.check(
                ReportingKind.GENERAL, Basis.CONSOLIDATED, amounts(values), Optional.empty());
    }

    private static Amounts amounts(Map<Item, BigDecimal> values) {
        return new Amounts(CRORE, values);
    }

    private static Map<Item, BigDecimal> with(Item item, BigDecimal value) {
        Map<Item, BigDecimal> values = sound();
        values.put(item, value);
        return values;
    }

    /** Every item any kind requires, with all three sums exact. */
    private static Map<Item, BigDecimal> sound() {
        Map<Item, BigDecimal> values = new EnumMap<>(Item.class);
        put(values, Item.REVENUE, "1000");
        put(values, Item.OTHER_INCOME, "100");
        put(values, Item.TOTAL_EXPENSES, "900");
        put(values, Item.PROFIT_BEFORE_TAX, "200");
        put(values, Item.TAX, "50");
        put(values, Item.PROFIT_AFTER_TAX, "150");
        put(values, Item.PROFIT_OWNERS, "150");
        put(values, Item.FINANCE_COSTS, "20");
        put(values, Item.TOTAL_ASSETS, "1000");
        put(values, Item.EQUITY, "600");
        put(values, Item.TOTAL_LIABILITIES, "400");
        put(values, Item.BORROWINGS_LONG, "100");
        put(values, Item.BORROWINGS_SHORT, "50");
        put(values, Item.ADVANCES, "500");
        return values;
    }

    private static void put(Map<Item, BigDecimal> values, Item item, String value) {
        values.put(item, new BigDecimal(value));
    }
}
