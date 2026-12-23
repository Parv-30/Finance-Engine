package com.financeengine.research.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class ScorecardTest {

    private final Scorecard card = Scorecard.current();

    @Test
    void holdsTheWeightsOfRfc0005() {
        assertThat(card.version()).isEqualTo("1");
        assertThat(List.of(ScoreComponent.values())).map(card::weight).map(BigDecimal::toPlainString)
                .containsExactly("30", "20", "25", "25");
    }

    @Test
    void holdsTheThresholdsOfRfc0005() {
        assertThat(rows(CompanyKind.GENERAL)).containsExactly(
                "QUALITY ROE 8 24", "QUALITY ROCE 10 30",
                "GROWTH REVENUE_CAGR 0 20", "GROWTH PROFIT_CAGR 0 25",
                "RISK DEBT_TO_EQUITY 2.0 0", "RISK INTEREST_COVER 1.5 8",
                "VALUATION PRICE_TO_EARNINGS 40 8", "VALUATION PRICE_TO_BOOK 6.0 1.2");
        List<String> lender = List.of(
                "QUALITY ROA 0.5 2.5", "QUALITY ROE 8 18",
                "GROWTH ADVANCES_CAGR 0 20", "GROWTH PROFIT_CAGR 0 25",
                "RISK NET_NPA 5 0", "RISK CAPITAL_ADEQUACY 11 21",
                "VALUATION PRICE_TO_EARNINGS 40 8", "VALUATION PRICE_TO_BOOK 5 1");
        assertThat(rows(CompanyKind.BANK)).isEqualTo(lender);
        assertThat(rows(CompanyKind.NBFC)).isEqualTo(lender);
        assertThat(rows(CompanyKind.INSURER)).isEmpty();
    }

    @Test
    void refusesAScorecardThatIsIncompleteOrMakesNoSense() {
        Properties missing = new Properties();
        assertThatIllegalStateException().isThrownBy(() -> Scorecard.from(missing));
        assertThatIllegalStateException().isThrownBy(() -> Scorecard.load("0"));
    }

    private List<String> rows(CompanyKind kind) {
        return card.metrics(kind).stream()
                .map(rule -> rule.component() + " " + rule.metric() + " "
                        + rule.zero().toPlainString() + " " + rule.full().toPlainString())
                .toList();
    }
}
