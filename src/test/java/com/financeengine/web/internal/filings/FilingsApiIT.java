package com.financeengine.web.internal.filings;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.env.Environment;

/** The requests against the running application and its real filings. Made-up values. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class FilingsApiIT {

    private static final String COMPANIES = "/api/v1/companies";
    private static final String TOKEN = "made-up-token";
    private static final String ALPHA = """
            {"name":"Alpha","industry":"GENERAL","status":"LISTED","symbol":null,"note":null,
             "isins":[{"isin":"XX0000000001","fromDate":null}]}""";

    private static final String SITE = """
            {"listingUrl":"https://example.test/investors","documentHosts":[],"termsUrl":null,"termsReadOn":null,
             "termsNote":null,"verdict":null,"riskAcceptedOn":null}""";

    @Autowired
    private Environment environment;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void aSiteIsEnteredButNotCollectedAndTheListsAreEmpty() throws Exception {
        String id = send("POST", COMPANIES, ALPHA).body().split("\"id\":\"")[1].split("\"")[0];
        String company = COMPANIES + "/" + id;
        assertThat(send("GET", company + "/site", null).statusCode()).isEqualTo(404);
        assertThat(send("PUT", company + "/site", SITE).statusCode()).isEqualTo(200);
        assertThat(send("GET", company + "/site", null).body()).contains("https://example.test/investors");
        // No verdict, so nothing is fetched.
        assertThat(send("POST", company + "/site/collect", null).statusCode()).isEqualTo(409);
        assertThat(send("GET", company + "/documents", null).body()).isEqualTo("[]");
        assertThat(send("GET", company + "/statements", null).body()).isEqualTo("[]");
        assertThat(send("GET", "/api/v1/statements/held", null).body()).isEqualTo("[]");
    }

    @Test
    void whatDoesNotExistIsNotFound() throws Exception {
        String missing = "00000000-0000-0000-0000-000000000009";

        assertThat(send("GET", COMPANIES + "/" + missing + "/documents", null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/api/v1/documents/" + missing + "/content", null).statusCode()).isEqualTo(404);
        assertThat(send("POST", "/api/v1/documents/" + missing + "/read-xbrl", null).statusCode()).isEqualTo(404);
        assertThat(send("POST", "/api/v1/statements/" + missing + "/reject", null).statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + environment.getRequiredProperty("local.server.port") + path))
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                        ("owner:" + DatabaseTest.APP_PASSWORD).getBytes(StandardCharsets.UTF_8)))
                .header("Cookie", "XSRF-TOKEN=" + TOKEN)
                .header("X-XSRF-TOKEN", TOKEN)
                .header("Content-Type", "application/json")
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
