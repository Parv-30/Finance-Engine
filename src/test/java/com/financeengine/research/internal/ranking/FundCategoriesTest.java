package com.financeengine.research.internal.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.research.api.FundGroup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FundCategoriesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
        "Equity Scheme - Large Cap Fund | EQUITY | Large Cap",
        "Equity Schemes - Large & Mid Cap Fund | EQUITY | Large & Mid Cap",
        "Equity Schemes - ELSS- Tax Saver Fund | EQUITY | ELSS",
        "Equity Scheme - Sectoral/ Thematic | EQUITY | Sectoral and Thematic",
        "Equity Schemes - Thematic Fund | EQUITY | Sectoral and Thematic",
        "Hybrid Scheme - Arbitrage Fund | HYBRID | Arbitrage",
        "Hybrid Schemes - Balanced Advantage Fund/ Dynamic Asset Allocation | HYBRID | Balanced Advantage",
        "Hybrid Scheme - Equity Savings | HYBRID | Equity Savings",
        "Debt Scheme - Dynamic Bond | DEBT | Dynamic",
        "Income/Debt Oriented Schemes - Ultra Short to Short Term Fund | DEBT | Low Duration",
        "Debt Scheme - Banking and PSU Fund | DEBT | Banking and PSU",
        "Income/Debt Oriented Schemes - Banking and PSU Debt Fund | DEBT | Banking and PSU",
        "Income/Debt Oriented Schemes - Sectoral Fund | DEBT | Sectoral Debt",
        "Index Funds - Hybrid Fund | INDEX_AND_OTHER | Index Funds",
        "Fund of Funds Scheme (Domestic) - Fund of Funds Scheme (Domestic) | INDEX_AND_OTHER | Fund of Funds (Domestic)",
        "Solution Oriented Schemes ** - Retirement Fund | INDEX_AND_OTHER | Retirement",
        "Life Cycle Funds - Life Cycle Fund with Maturity of 15 Years | INDEX_AND_OTHER | Life Cycle 15 Years"
    })
    void aHeadingBelongsToOneCategory(String heading, FundGroup group, String name) {
        assertThat(FundCategories.of("Open Ended Schemes(" + heading + ")"))
                .contains(new FundCategories.Category(group, name));
    }

    @Test
    void childrensFundsHaveACurlyApostropheInTheHeading() {
        var children = new FundCategories.Category(FundGroup.INDEX_AND_OTHER, "Children\u2019s");

        assertThat(FundCategories.of("Open Ended Schemes(Solution Oriented Scheme - Children\u2019s Fund)"))
                .contains(children);
        assertThat(FundCategories.of("Open Ended Schemes(Children\u2019s Fund - Childrens' Fund)")).contains(children);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Open Ended Schemes(Income)", "Open Ended Schemes(Equity Scheme - large cap fund)",
        "Equity Scheme - Large Cap Fund", "Open Ended Schemes(Equity Scheme - Large Cap Fund",
        "Close Ended Schemes(Equity Scheme - Large Cap Fund)", "Open Ended Schemes", ""})
    void anyOtherHeadingIsInNone(String heading) {
        assertThat(FundCategories.of(heading)).isEmpty();
    }

    @Test
    void namesOfAGroupInTheOrderOfTheRfc() {
        assertThat(FundCategories.names(FundGroup.EQUITY)).hasSize(12)
                .startsWith("Large Cap").endsWith("ELSS", "Sectoral and Thematic");
        assertThat(FundCategories.names(FundGroup.HYBRID)).hasSize(7);
        assertThat(FundCategories.names(FundGroup.DEBT)).hasSize(17);
        assertThat(FundCategories.names(FundGroup.INDEX_AND_OTHER)).hasSize(9);
    }
}
