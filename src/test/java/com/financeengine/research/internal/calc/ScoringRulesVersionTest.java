package com.financeengine.research.internal.calc;

import static com.financeengine.research.internal.calc.FigureItem.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Holds each scorecard version to the rules it was recorded with, so that a changed rule needs a new
 * version: a saved shortlist names the version it was scored with. Made-up companies.
 */
class ScoringRulesVersionTest {

    private static final String WHAT_TO_DO = "A scoring rule changed. Do not edit the recorded file: add the next "
            + "scorecard-N.properties, make it current in Scorecard, and record its files. The actual text is in "
            + "target/";
    private static final LocalDate Y = LocalDate.of(2026, 3, 31);
    private static final LocalDate AS_OF = LocalDate.of(2026, 6, 30);
    private static final StaleLimits LIMITS = new StaleLimits(18, 10);

    @Test
    void theThresholdsOfEveryVersionAreAsRecorded() {
        int current = Integer.parseInt(Scorecard.current().version());

        IntStream.rangeClosed(1, current).mapToObj(String::valueOf).forEach(version ->
                assertRecorded("scorecard-" + version + "-thresholds.txt", thresholds(Scorecard.load(version))));
    }

    @Test
    void theCurrentVersionScoresTheRecordedCompaniesAsRecorded() {
        Scorecard card = Scorecard.current();

        assertRecorded("scorecard-" + card.version() + "-results.txt", results(card));
    }

    private static void assertRecorded(String name, String actual) {
        assertThat(actual).as(WHAT_TO_DO + name).isEqualTo(recorded(name, actual));
    }

    private static String recorded(String name, String actual) {
        try (InputStream stream = ScoringRulesVersionTest.class.getResourceAsStream("/research/" + name)) {
            String text = stream == null ? "" : new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
            if (!text.equals(actual)) {
                Files.writeString(Path.of("target", name), actual);
            }
            return text;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String thresholds(Scorecard card) {
        StringBuilder text = new StringBuilder();
        for (ScoreComponent component : ScoreComponent.values()) {
            text.append("weight ").append(component).append(' ').append(card.weight(component)).append('\n');
        }
        for (CompanyKind kind : CompanyKind.values()) {
            card.metrics(kind).forEach(rule -> text.append(kind).append(' ').append(rule.component()).append(' ')
                    .append(rule.metric()).append(' ').append(rule.zero()).append(' ').append(rule.full())
                    .append('\n'));
        }
        return text.toString();
    }

    private static String results(Scorecard card) {
        StringBuilder text = new StringBuilder();
        cases().forEach((name, input) -> {
            ScoreResult result = CompanyScoring.score(card, LIMITS, input).rounded();
            text.append("## ").append(name).append('\n')
                    .append("basis ").append(result.basis().map(Enum::name).orElse("-")).append('\n');
            result.metrics().forEach(found -> text.append(found.metric())
                    .append(" value ").append(found.value().map(BigDecimal::toPlainString).orElse("-"))
                    .append(" score ").append(found.score().map(BigDecimal::toPlainString).orElse("-"))
                    .append('\n'));
            text.append("components ").append(result.components()).append('\n')
                    .append("overall ").append(result.overall().map(BigDecimal::toPlainString).orElse("-"))
                    .append('\n')
                    .append("warnings ").append(result.warnings()).append('\n')
                    .append("stale ").append(result.staleFigures()).append(' ').append(result.stalePrice())
                    .append(" capitalNotIncluded ").append(result.capitalNotIncluded())
                    .append(" badLoansCompanyAlone ").append(result.badLoansCompanyAlone()).append('\n');
        });
        return text.toString();
    }

    /** Each rule of the code is met by one of these, and each limit from both sides. */
    private static Map<String, ScoringInput> cases() {
        Map<String, ScoringInput> cases = new java.util.LinkedHashMap<>();
        cases.put("general", input(CompanyKind.GENERAL, general()));
        cases.put("insurer", input(CompanyKind.INSURER, general()));
        cases.put("nothing known", input(CompanyKind.GENERAL, new Company()));
        cases.put("debt and cover at the limits", input(CompanyKind.GENERAL, general()
                .set(0, BORROWINGS_LONG, "1200").set(0, BORROWINGS_SHORT, "0")
                .set(0, PROFIT_BEFORE_TAX, "50").set(0, FINANCE_COSTS, "100")));
        cases.put("debt and cover past the limits", input(CompanyKind.GENERAL, general()
                .set(0, BORROWINGS_LONG, "1201").set(0, BORROWINGS_SHORT, "0")
                .set(0, PROFIT_BEFORE_TAX, "49").set(0, FINANCE_COSTS, "100")
                .set(0, OPERATING_CASH_FLOW, "-1").set(0, REVENUE, "1")));
        cases.put("loss and no equity", input(CompanyKind.GENERAL, general()
                .set(0, EQUITY, "0").set(0, PROFIT_AFTER_TAX, "-10").set(0, EPS_BASIC, "-1")
                .set(0, REVENUE, "0").set(0, FINANCE_COSTS, "0")));
        cases.put("profit fell to nothing, group of owners", input(CompanyKind.GENERAL, general()
                .set(0, PROFIT_AFTER_TAX, "0").set(0, MINORITY_INTEREST, "100")
                .set(1, MINORITY_INTEREST, "100").without(0, PROFIT_OWNERS)));
        cases.put("bank without capital, bad loans at the limit", input(CompanyKind.BANK,
                lender().set(0, NET_NPA_PERCENT, "3").without(0, CAPITAL_ADEQUACY_PERCENT)));
        cases.put("bank with bad loans past the limit", input(CompanyKind.BANK,
                lender().set(0, NET_NPA_PERCENT, "3.01")));
        Company group = lender().without(0, NET_NPA_PERCENT);
        cases.put("bank's bad loans from the company alone", new ScoringInput(CompanyKind.BANK, group.statements(),
                lender().statements(), price(AS_OF, "1"), true, true, AS_OF));
        cases.put("nbfc", input(CompanyKind.NBFC, lender()));
        cases.put("figures and price just in date", new ScoringInput(CompanyKind.GENERAL, List.of(),
                general().statements(), price(Y.plusMonths(18).minusDays(10), "1"), false, false,
                Y.plusMonths(18)));
        cases.put("figures and price too old", new ScoringInput(CompanyKind.GENERAL, List.of(),
                general().statements(), price(Y.plusMonths(18).minusDays(10), "1"), false, false,
                Y.plusMonths(18).plusDays(1)));
        for (int months : new int[] {5, 7}) {
            LocalDate action = Y.plusMonths(months);
            cases.put("unpublished day, action " + months + " months after", new ScoringInput(CompanyKind.GENERAL,
                    List.of(), general().statements(),
                    Optional.of(new MarketPrice(LocalDate.of(2026, 12, 31), new BigDecimal("200"),
                            from -> Optional.of(from.isBefore(action) ? new BigDecimal("0.5") : BigDecimal.ONE))),
                    false, false, LocalDate.of(2026, 12, 31)));
        }
        return cases;
    }

    private static ScoringInput input(CompanyKind kind, Company company) {
        return new ScoringInput(kind, List.of(), company.statements(), price(AS_OF, "1"), false, false, AS_OF);
    }

    private static Optional<MarketPrice> price(LocalDate date, String factor) {
        return Optional.of(new MarketPrice(date, new BigDecimal("200"), from -> Optional.of(new BigDecimal(factor))));
    }

    private static Company general() {
        Company company = new Company();
        for (int before = 0; before <= 3; before++) {
            company.set(before, REVENUE, String.valueOf(1000 - 100 * before))
                    .set(before, PROFIT_AFTER_TAX, String.valueOf(100 - 10 * before))
                    .set(before, PROFIT_OWNERS, String.valueOf(90 - 10 * before))
                    .set(before, PROFIT_BEFORE_TAX, "130")
                    .set(before, FINANCE_COSTS, "30")
                    .set(before, EQUITY, "600")
                    .set(before, BORROWINGS_LONG, "200")
                    .set(before, BORROWINGS_SHORT, "100")
                    .set(before, OPERATING_CASH_FLOW, "80")
                    .set(before, EPS_BASIC, "10")
                    .set(before, SHARES_OUTSTANDING, "60000000");
        }
        return company;
    }

    private static Company lender() {
        Company company = general();
        for (int before = 0; before <= 3; before++) {
            company.set(before, TOTAL_ASSETS, "7000")
                    .set(before, ADVANCES, String.valueOf(5000 - 500 * before))
                    .set(before, NET_NPA_PERCENT, "1.5")
                    .set(before, CAPITAL_ADEQUACY_PERCENT, "17");
        }
        return company;
    }

    private static final class Company {
        private final Map<Integer, Map<FigureItem, BigDecimal>> years = new java.util.TreeMap<>();

        Company set(int before, FigureItem item, String value) {
            boolean unscaled = item == EPS_BASIC || item == SHARES_OUTSTANDING
                    || item == NET_NPA_PERCENT || item == CAPITAL_ADEQUACY_PERCENT;
            BigDecimal number = new BigDecimal(value);
            years.computeIfAbsent(before, key -> new EnumMap<>(FigureItem.class))
                    .put(item, unscaled ? number : number.movePointRight(7));
            return this;
        }

        Company without(int before, FigureItem item) {
            years.get(before).remove(item);
            return this;
        }

        List<AnnualFigures> statements() {
            List<AnnualFigures> statements = new ArrayList<>();
            years.forEach((before, values) -> statements.add(
                    new AnnualFigures(Y.minusYears(before), Optional.empty(), values)));
            return statements;
        }
    }
}
