package com.financeengine.web.internal.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.financeengine.research.api.Exclusion;
import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import com.financeengine.research.api.UnknownCategoryException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class FundRankingApiTest {

    private static final String PATH = "/api/v1/research/fund-rankings";

    private final List<String> asked = new ArrayList<>();
    private RuntimeException failure;
    private Ranking answer = new Ranking(RankingState.READY, LocalDate.of(2026, 6, 30), List.of("Large Cap"),
            Map.of(Exclusion.ETF, 3), 2, List.of(new RankedFund(1, 101, "Made-up Fund", "Large Cap", 2, 9,
                    new BigDecimal("85.00"), new BigDecimal("12.50"), new BigDecimal("-1.05"),
                    new BigDecimal("1E+1"), new BigDecimal("100.00"), new BigDecimal("14.44"), new BigDecimal("-2E+1"),
                    new BigDecimal("8.20"), null)));

    private final FundRankings rankings = (group, category, limit) -> {
        if (failure != null) {
            throw failure;
        }
        asked.add(group + " " + category.orElse("-") + " " + limit);
        return answer;
    };

    @Test
    void theRankingWithDecimalsAsStrings() throws Exception {
        var response = call("?group=EQUITY");

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo(
                "{\"state\":\"READY\",\"asOf\":\"2026-06-30\",\"categories\":[\"Large Cap\"],"
                        + "\"excluded\":{\"ETF\":3},\"unclassified\":2,\"funds\":[{\"position\":1,"
                        + "\"schemeCode\":101,\"name\":\"Made-up Fund\",\"category\":\"Large Cap\","
                        + "\"categoryRank\":2,\"categorySize\":9,\"score\":\"85.00\",\"return5y\":\"12.50\","
                        + "\"return3y\":\"-1.05\",\"worstFall\":\"10\",\"completeness\":\"100.00\","
                        + "\"volatility\":\"14.44\",\"lowestYearReturn\":\"-20\",\"middleYearReturn\":\"8.20\","
                        + "\"recoveryDays\":null}]}");
        assertThat(asked).containsExactly("EQUITY - 20");
    }

    @Test
    void historyNotLoadedHasNoDate() throws Exception {
        answer = new Ranking(RankingState.HISTORY_NOT_LOADED, null, List.of(), Map.of(), 0, List.of());

        assertThat(call("?group=DEBT").getContentAsString()).isEqualTo(
                "{\"state\":\"HISTORY_NOT_LOADED\",\"asOf\":null,\"categories\":[],\"excluded\":{},"
                        + "\"unclassified\":0,\"funds\":[]}");
    }

    @Test
    void theCategoryAndLimitArePassedOnAndAnEmptyCategoryMeansAll() throws Exception {
        call("?group=EQUITY&category=Large%20%26%20Mid%20Cap&limit=100");
        call("?group=HYBRID&category=&limit=1");

        assertThat(asked).containsExactly("EQUITY Large & Mid Cap 100", "HYBRID - 1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?group=", "?group=equity", "?group=OTHER", "?group=EQUITY&limit=0",
        "?group=EQUITY&limit=101", "?group=EQUITY&limit=-1", "?group=EQUITY&limit=x"})
    void badInputIsRefused(String query) throws Exception {
        assertThat(call(query).getStatus()).isEqualTo(400);
        assertThat(asked).isEmpty();
    }

    @Test
    void anUnknownCategoryIsBadInput() throws Exception {
        failure = new UnknownCategoryException(FundGroup.EQUITY);

        var response = call("?group=EQUITY&category=Nonsense");

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("category").doesNotContain("Nonsense");
    }

    @Test
    void anUnexpectedFailureSaysNothingAboutTheInside() throws Exception {
        failure = new IllegalStateException("jdbc connection refused");

        var response = call("?group=EQUITY");

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("jdbc", "refused", "Exception");
    }

    private MockHttpServletResponse call(String query) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new FundRankingController(rankings))
                .setControllerAdvice(new FundRankingExceptionHandler())
                .build();
        return mvc.perform(get(URI.create(PATH + query))).andReturn().getResponse();
    }
}
