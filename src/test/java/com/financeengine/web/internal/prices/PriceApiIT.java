package com.financeengine.web.internal.prices;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The requests against the running application and its real price tables. Made-up values. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class PriceApiIT {

    private static final String TOKEN = "made-up-token";
    private static final String HEADER = "isin,trade_date,close,source\n";
    private static final String COMPANY = """
            {"name":"Alpha","industry":"GENERAL","status":"LISTED","symbol":null,"note":null,
             "isins":[{"isin":"INE000A01010","fromDate":null}]}""";
    private static final String SPLIT = """
            {"isin":"INE000A01010","exDate":"2025-01-02","kind":"SPLIT","ratioFrom":"10","ratioTo":"2",
             "sourceUrl":"https://example.test/notice"}""";

    @TempDir
    private static Path inbox;

    @DynamicPropertySource
    static void inbox(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.price.inbox-dir", () -> inbox.toString());
    }

    @Autowired
    private Environment environment;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void pricesAreImportedCorrectedAndAdjusted() throws Exception {
        String added = send("POST", "/api/v1/companies", COMPANY).body();
        String company = "/api/v1/companies/" + added.split("\"id\":\"")[1].split("\"")[0];
        file("a.csv", "INE000A01010,2025-01-01,100,x\n");
        assertThat(send("POST", "/api/v1/prices/import", null).body()).contains("\"stored\":1");
        file("b.csv", "INE000A01010,2025-01-01,110,x\n");
        assertThat(send("POST", "/api/v1/prices/import", null).body()).contains("\"held\":1");

        String held = send("GET", "/api/v1/prices/held", null).body();
        String row = "/api/v1/prices/held/" + held.split("\"id\":")[1].split(",")[0];
        assertThat(send("POST", row + "/accept", null).statusCode()).isEqualTo(204);
        assertThat(send("POST", row + "/reject", null).statusCode()).isEqualTo(409);

        HttpResponse<String> action = send("POST", company + "/actions", SPLIT);
        assertThat(action.statusCode()).isEqualTo(201);
        String series = company + "/prices?from=2025-01-01&to=2025-01-31";
        assertThat(send("GET", series, null).body()).contains("\"close\":\"110", "\"adjustedClose\":\"22");
        assertThat(send("GET", company + "/actions", null).body()).startsWith("[{\"id\":");

        String id = action.body().split("\"id\":")[1].split(",")[0];
        assertThat(send("POST", "/api/v1/actions/" + id + "/cancel", null).body())
                .doesNotContain("\"cancelledAt\":null");
        assertThat(send("POST", "/api/v1/actions/999999/cancel", null).statusCode()).isEqualTo(404);
    }

    private static void file(String name, String lines) throws IOException {
        Files.writeString(inbox.resolve(name), HEADER + lines);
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
