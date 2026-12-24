package com.financeengine.web.internal.research;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.env.Environment;

/** The requests against the running application, with no companies stored. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ResearchApiIT {

    private static final String RULES = """
            {"industries":["BANK"],"minimumScores":{"QUALITY":"50.5"},\
            "excludedWarnings":["LOSS"],"excludeStale":true}""";

    @Autowired
    private Environment environment;

    private final CookieManager cookies = new CookieManager();
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

    @Test
    void ruleSetsAreKeptAndScreeningNoCompaniesAnswersEmptyLists() throws Exception {
        assertThat(send(request("/api/v1/research/shortlists")).body()).isEqualTo("[]");

        var added = post("/api/v1/research/rule-sets",
                "{\"name\":\"Steady\",\"rules\":" + RULES + "}");
        assertThat(added.statusCode()).isEqualTo(201);
        assertThat(send(request("/api/v1/research/rule-sets")).body())
                .contains("\"name\":\"Steady\"", "\"rules\":" + RULES);

        var screened = post("/api/v1/research/screen",
                "{\"asOf\":\"2026-06-30\",\"rules\":" + RULES + "}");
        assertThat(screened.statusCode()).isEqualTo(200);
        assertThat(screened.body())
                .contains("\"passed\":[]", "\"failed\":[]", "\"notJudged\":[]");
        assertThat(send(request("/api/v1/companies/" + UUID.randomUUID()
                + "/score?asOf=2026-06-30")).statusCode()).isEqualTo(404);
        assertThat(send(request("/api/v1/research/shortlists/" + UUID.randomUUID())).statusCode())
                .isEqualTo(404);
    }

    private HttpRequest.Builder request(String path) {
        String login = "owner:" + DatabaseTest.APP_PASSWORD;
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                        + environment.getProperty("local.server.port") + path))
                .header("Authorization", "Basic " + Base64.getEncoder()
                        .encodeToString(login.getBytes(StandardCharsets.UTF_8)));
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        String token = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                .findFirst().orElseThrow().getValue();
        return send(request(path).header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
