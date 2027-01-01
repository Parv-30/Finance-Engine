package com.financeengine.web.internal.interests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.financeengine.interests.api.ActivityKind;
import com.financeengine.interests.api.GraphAdmin;
import com.financeengine.interests.api.GraphOffException;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(OutputCaptureExtension.class)
class InterestsApiTest {

    private static final String INTERESTS = "/api/v1/interests";
    private static final String ID = StandInInterests.COMPANY.toString();
    private static final String TOPICS = "/api/v1/companies/" + ID + "/topics";

    private final StandInInterests standIn = new StandInInterests();
    private final List<String> rebuilt = new ArrayList<>();
    private GraphAdmin graph;

    @Test
    void theProfileHasFlatItemsAndDecimalStrings() throws Exception {
        var response = call(get(INTERESTS));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("{\"topics\":[{\"slug\":\"banking\",\"name\":\"Banking\"}],"
                + "\"learned\":[{\"topic\":\"banking\",\"strength\":\"6.000\",\"share\":\"1\","
                + "\"counts\":{\"HINT\":1,\"OPEN\":3}}],"
                + "\"saved\":[{\"type\":\"FUND\",\"id\":\"101\",\"name\":\"Made-up Fund\"}],"
                + "\"dismissed\":[{\"type\":\"COMPANY\",\"id\":\"" + ID + "\",\"name\":\"Alpha\"}],"
                + "\"graph\":{\"state\":\"OFF\",\"lastSynced\":null}}");

        standIn.lastSynced = Optional.of(Instant.parse("2027-01-01T10:15:30Z"));
        assertThat(call(get(INTERESTS)).getContentAsString())
                .endsWith("\"graph\":{\"state\":\"IN_SYNC\",\"lastSynced\":\"2027-01-01T10:15:30Z\"}}");
    }

    @Test
    void suggestionsSayWhetherFundsAreLoaded() throws Exception {
        var response = call(get("/api/v1/suggestions?type=COMPANY&limit=5"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("{\"method\":\"SIMPLE\",\"untaggedCompanies\":2,"
                + "\"fundsLoaded\":false,\"items\":[{\"type\":\"COMPANY\",\"id\":\"" + ID + "\",\"name\":\"Alpha\","
                + "\"match\":\"0.750\",\"reason\":\"Matches your interest in Banking.\","
                + "\"path\":[{\"kind\":\"INTEREST\",\"label\":\"Banking\"},{\"kind\":\"ITEM\",\"label\":\"Alpha\"}]}]}");
        assertThat(standIn.received).containsExactly(ItemType.COMPANY, 5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?type=company", "?type=SHARE7391", "?type=FUND&limit=21",
            "?type=FUND&limit=many7391"})
    void aSuggestionRequestThatCannotBeReadIsRefused(String query) throws Exception {
        var response = call(get("/api/v1/suggestions" + query));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
    }

    @Test
    void aHintIsMatchedSetAndErased() throws Exception {
        var matched = call(json(post(INTERESTS + "/hint/match"), "{\"text\":\"banks\",\"useModel\":false}"));
        assertThat(matched.getContentAsString()).isEqualTo("{\"topics\":[\"banking\"],\"matchedBy\":\"WORDS\"}");

        assertThat(call(json(put(INTERESTS + "/hint"), "{\"topics\":[\"banking\"]}")).getStatus()).isEqualTo(204);
        assertThat(call(delete(INTERESTS)).getStatus()).isEqualTo(204);

        assertThat(standIn.received).containsExactly("banks", false, List.of("banking"), "reset");
    }

    @Test
    void anActivityIsAccepted() throws Exception {
        var response = call(json(post(INTERESTS + "/activity"),
                "{\"kind\":\"SAVED\",\"type\":\"FUND\",\"id\":\"101\"}"));

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(response.getContentAsString()).isEmpty();
        assertThat(standIn.received).containsExactly(ActivityKind.SAVED, new ItemRef(ItemType.FUND, "101"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "POST|/api/v1/interests/hint/match|{\"text\":7391,\"useModel\":false}",
        "POST|/api/v1/interests/hint/match|{\"text\":\"a\"}",
        "POST|/api/v1/interests/hint/match|{\"text\":\"a\",\"useModel\":\"true\"}",
        "POST|/api/v1/interests/hint/match|{\"text\":\"a\",\"useModel\":false,\"x7391\":1}",
        "POST|/api/v1/interests/hint/match|7391 is not json",
        "PUT|/api/v1/interests/hint|{}",
        "PUT|/api/v1/interests/hint|{\"topics\":\"banking\"}",
        "PUT|/api/v1/interests/hint|{\"topics\":[null]}",
        "POST|/api/v1/interests/activity|{\"kind\":\"BOUGHT7391\",\"type\":\"FUND\",\"id\":\"1\"}",
        "POST|/api/v1/interests/activity|{\"kind\":\"SAVED\",\"type\":\"SIP\",\"id\":\"1\"}",
        "POST|/api/v1/interests/activity|{\"kind\":\"SAVED\",\"type\":\"FUND\",\"id\":1}",
        "PUT|/api/v1/companies/00000000-0000-0000-0000-000000000001/topics|{\"topics\":[1]}",
        "PUT|/api/v1/companies/7391/topics|{\"topics\":[]}"
    })
    void aBadBodyIsRefusedWithoutRepeatingIt(String method, String path, String body) throws Exception {
        var response = call(json("PUT".equals(method) ? put(path) : post(path), body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(standIn.received).isEmpty();
    }

    @Test
    void companyTopicsAreReadAndReplaced() throws Exception {
        assertThat(call(get(TOPICS)).getContentAsString())
                .isEqualTo("[{\"topic\":\"banking\",\"source\":\"OWNER\",\"detail\":\"\"}]");
        assertThat(call(json(put(TOPICS), "{\"topics\":[]}")).getStatus()).isEqualTo(204);

        assertThat(standIn.received)
                .containsExactly(StandInInterests.COMPANY, StandInInterests.COMPANY, List.of());
    }

    @Test
    void anUnknownItemIsNotFoundAndARefusalIsShown() throws Exception {
        standIn.missing();
        assertProblem(call(get(TOPICS)), 404);

        standIn.failure = new InvalidInterestException("A topic is unknown");
        var response = call(json(put(TOPICS), "{\"topics\":[\"x\"]}"));
        assertProblem(response, 400);
        assertThat(response.getContentAsString()).contains("\"detail\":\"A topic is unknown\"");
    }

    @Test
    void anUnexpectedFailureShowsAndLogsNoMessage(CapturedOutput output) throws Exception {
        standIn.failure = new IllegalStateException("secret hint 7391");

        var response = call(json(post(INTERESTS + "/hint/match"), "{\"text\":\"a\",\"useModel\":false}"));

        assertProblem(response, 500);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(output).contains("IllegalStateException").doesNotContain("7391");
    }

    @Test
    void rebuildIsRefusedWhileThereIsNoGraphOrItIsOff() throws Exception {
        assertProblem(call(post(INTERESTS + "/graph/rebuild")), 409);

        graph = () -> {
            throw new GraphOffException("The graph is off");
        };
        assertProblem(call(post(INTERESTS + "/graph/rebuild")), 409);

        graph = () -> rebuilt.add("done");
        assertThat(call(post(INTERESTS + "/graph/rebuild")).getStatus()).isEqualTo(202);
        assertThat(rebuilt).containsExactly("done");
    }

    private static void assertProblem(MockHttpServletResponse response, int status) {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        var beans = new StaticListableBeanFactory();
        if (graph != null) {
            beans.addBean("graph", graph);
        }
        var mvc = MockMvcBuilders
                .standaloneSetup(new InterestsController(standIn), new SuggestionController(standIn),
                        new CompanyTopicsController(standIn),
                        new GraphController(beans.getBeanProvider(GraphAdmin.class)))
                .setControllerAdvice(new InterestsExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
