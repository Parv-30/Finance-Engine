package com.financeengine.interests.internal.topics;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.marketdata.api.ListedFund;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ItemTopicsTest {

    private final FundTopics funds = new FundTopics(TopicCatalogue.load());

    @Test
    void aFundIsLinkedByTheWordsOfItsName() {
        assertThat(tags("Made Up Clean Energy Fund", "Equity Scheme - Sectoral/ Thematic"))
                .containsExactly(name("clean-energy", "Clean Energy"));
    }

    @Test
    void aFundIsLinkedByItsCategoryLine() {
        assertThat(tags("Made Up Opportunities Fund", "Equity Scheme - Large Cap Fund"))
                .containsExactly(category("large-companies", "Equity Scheme - Large Cap Fund"));
        assertThat(tags("Made Up Long Term Equity Fund", "Equity Schemes - ELSS- Tax Saver Fund"))
                .containsExactly(category("tax-saving", "Equity Schemes - ELSS- Tax Saver Fund"));
    }

    @Test
    void theNameIsGivenAsTheReasonWhereBothSaySo() {
        assertThat(tags("Made Up Nifty 50 Index Fund", "Other Scheme - Index Funds"))
                .containsExactly(name("index-funds", "Index Fund"));
    }

    @Test
    void aNameMayPointToMoreThanOneTopic() {
        assertThat(tags("Made Up Banking & Financial Services Fund", "Equity Scheme - Sectoral/ Thematic"))
                .extracting(TopicTag::topic).containsExactly("banking", "financial-services");
    }

    @ParameterizedTest
    @CsvSource({
        "Bank of India Flexi Cap Fund, Equity Scheme - Flexi Cap Fund",
        "Made Up Banking and PSU Fund, Debt Scheme - Banking and PSU Fund",
        "Bajaj Finserv Liquid Fund, Debt Scheme - Liquid Fund",
        "Made Up Flexi Cap Fund, Equity Scheme - Flexi Cap Fund"
    })
    void aFundThatOnlySeemsToNameATopicIsLeftOut(String fund, String category) {
        assertThat(links(fund, "Open Ended Schemes(" + category + ")")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "Close Ended Schemes(Equity Scheme - ELSS)",
        "Interval Fund Schemes(Equity Scheme - ELSS)",
        "none"
    })
    void onlyOpenEndedFundsAreUsed(String heading) {
        assertThat(links("Made Up Pharma Fund", heading)).isEmpty();
    }

    private List<FundTopics.Linked> links(String name, String heading) {
        return funds.of(List.of(new ListedFund(1, name, heading)));
    }

    private List<TopicTag> tags(String name, String category) {
        return links(name, "Open Ended Schemes(" + category + ")").getFirst().tags();
    }

    private static TopicTag name(String topic, String words) {
        return new TopicTag(topic, new LinkBasis(LinkSource.FUND_NAME, words));
    }

    private static TopicTag category(String topic, String line) {
        return new TopicTag(topic, new LinkBasis(LinkSource.FUND_CATEGORY, line));
    }
}
