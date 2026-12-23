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

/** The requests against the running application and its real list of companies. Made-up values. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class CompanyApiIT {

    private static final String COMPANIES = "/api/v1/companies";
    private static final String TOKEN = "made-up-token";
    private static final String ALPHA = """
            {"name":"Alpha","industry":"GENERAL","status":"LISTED","symbol":null,"note":null,
             "isins":[{"isin":"XX0000000001","fromDate":null}]}""";

    @Autowired
    private Environment environment;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void aCompanyIsAddedListedChangedAndItsIsinIsNotGivenTwice() throws Exception {
        HttpResponse<String> added = send("POST", COMPANIES, ALPHA);
        assertThat(added.statusCode()).isEqualTo(201);
        assertThat(send("GET", COMPANIES + "?limit=500", null).body()).isEqualTo("[" + added.body() + "]");

        String id = added.body().split("\"id\":\"")[1].split("\"")[0];
        assertThat(send("PUT", COMPANIES + "/" + id, ALPHA.replace("Alpha", "Beta")).body())
                .contains("\"name\":\"Beta\"");
        HttpResponse<String> taken = send("POST", COMPANIES, ALPHA);
        assertThat(taken.statusCode()).isEqualTo(409);
        assertThat(taken.body()).contains("XX0000000001");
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
