package com.financeengine.web.internal.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** The requests against the running application, with the hand-worked example's made-up prices. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "finance.portfolio.stamp-duty-percent=0")
@ExtendWith(OutputCaptureExtension.class)
class PortfolioApiIT {

    private static final String SIPS = "/api/v1/portfolio/sips";
    private static final String TRANSACTIONS = "/api/v1/portfolio/transactions";
    private static final String TOKEN = "made-up-token";

    @Autowired
    private Environment environment;

    @Autowired
    private JdbcClient jdbc;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void seed() {
        MadeUpFund.store(jdbc);
    }

    @ParameterizedTest
    @CsvSource({
        "GET, /api/v1/portfolio/sips", "GET, /api/v1/portfolio/transactions",
        "GET, /api/v1/portfolio/summary", "GET, /api/v1/portfolio/history"
    })
    void readingNeedsTheLogin(String method, String path) throws Exception {
        assertThat(send(request(method, path, null)).statusCode()).isEqualTo(401);
        assertThat(send(loggedIn(request(method, path, null))).statusCode()).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /api/v1/portfolio/sips", "PUT, /api/v1/portfolio/sips/00000000-0000-0000-0000-000000000001",
        "POST, /api/v1/portfolio/transactions", "POST, /api/v1/portfolio/transactions/confirm",
        "PUT, /api/v1/portfolio/transactions/00000000-0000-0000-0000-000000000001",
        "DELETE, /api/v1/portfolio/transactions/00000000-0000-0000-0000-000000000001"
    })
    void aChangeNeedsTheLoginAndTheCsrfToken(String method, String path) throws Exception {
        assertThat(send(withToken(request(method, path, "{}"))).statusCode()).isEqualTo(401);
        assertThat(send(loggedIn(request(method, path, "{}"))).statusCode()).isEqualTo(403);
        assertThat(send(withToken(loggedIn(request(method, path, "{}")))).statusCode()).isIn(400, 404);
        assertThat(jdbc.sql("select count(*) from portfolio.txn").query(Integer.class).single()).isZero();
    }

    @Test
    void theHandWorkedExampleThroughTheRequestsLogsNoAmount(CapturedOutput output) throws Exception {
        buy("2021-01-01");
        HttpResponse<String> second = buy("2022-01-01");

        assertThat(second.body()).contains("\"units\":\"80.000\"", "\"status\":\"ALLOTTED\"");
        assertThat(get("/api/v1/portfolio/summary").body()).contains("\"invested\":\"20000.00\"",
                "\"value\":\"22464.00\"", "\"gain\":\"2464.00\"", "\"xirrPercent\":\"8.00\"");
        assertThat(get("/api/v1/portfolio/history").body())
                .contains("{\"date\":\"2022-01-01\",\"invested\":\"20000.00\",\"value\":\"22500.00\"}");
        assertThat(output.getAll()).contains("POST " + TRANSACTIONS + " 201")
                .doesNotContain("10000", "22464", "2464.00");
    }

    @Test
    void refusalsAreBadRequestNotFoundOrConflictAndChangeNothing(CapturedOutput output) throws Exception {
        String unknownFund = change("POST", TRANSACTIONS, transaction("999", "BUY", "2021-01-01", null))
                .statusCode() + "";
        assertThat(unknownFund).isEqualTo("400");
        assertThat(change("POST", TRANSACTIONS, transaction("101", "BUY", "9999-01-01", null)).statusCode())
                .isEqualTo(400);
        String missing = UUID.randomUUID().toString();
        assertThat(change("PUT", SIPS + "/" + missing, "{\"amount\":\"7391\",\"endDate\":null}").statusCode())
                .isEqualTo(404);
        assertThat(change("PUT", TRANSACTIONS + "/" + missing, "{\"amount\":\"7391\"}").statusCode())
                .isEqualTo(404);
        assertThat(change("DELETE", TRANSACTIONS + "/" + missing, "{}").statusCode()).isEqualTo(404);
        HttpResponse<String> oversold =
                change("POST", TRANSACTIONS, transaction("101", "SELL", "2021-01-01", "7391"));
        assertThat(oversold.statusCode()).isEqualTo(409);
        assertThat(oversold.body()).contains("exceed the units held").doesNotContain("7391");
        assertThat(get(TRANSACTIONS).body()).isEqualTo("[]");
        assertThat(output.getAll()).doesNotContain("7391");
    }

    @Test
    void aSipIsAddedChangedAndItsRowsAreSkippedNotDeleted() throws Exception {
        HttpResponse<String> added = change("POST", SIPS, """
                {"schemeCode":101,"amount":"1000","dayOfMonth":1,"startDate":"2021-01-01",
                 "endDate":"2021-01-31"}""");
        assertThat(added.statusCode()).isEqualTo(201);
        String sip = id(added.body());
        String row = id(get(TRANSACTIONS).body());

        assertThat(change("PUT", SIPS + "/" + sip, "{\"amount\":\"2000\",\"endDate\":\"2021-01-31\"}").body())
                .contains("\"amount\":\"2000\"");
        assertThat(change("DELETE", TRANSACTIONS + "/" + row, "{}").statusCode()).isEqualTo(409);
        assertThat(change("PUT", TRANSACTIONS + "/" + row, "{\"skipped\":true}").body())
                .contains("\"status\":\"SKIPPED\"");
        assertThat(get(SIPS).body()).contains(sip);
    }

    @Test
    void theUnconfirmedPaymentsInTheSummaryAreConfirmedInOneRequest() throws Exception {
        assertThat(change("POST", SIPS, """
                {"schemeCode":101,"amount":"1000","dayOfMonth":1,"startDate":"2021-01-01",
                 "endDate":"2021-01-31"}""").statusCode()).isEqualTo(201);
        String row = id(get(TRANSACTIONS).body());
        assertThat(get("/api/v1/portfolio/summary").body())
                .contains("\"unconfirmed\":{\"count\":1,\"amount\":\"1000.00\",\"ids\":[\"" + row + "\"]}");

        String both = "{\"ids\":[\"" + row + "\",\"" + UUID.randomUUID() + "\"]}";
        assertThat(change("POST", TRANSACTIONS + "/confirm", both).statusCode()).isEqualTo(404);
        assertThat(get(TRANSACTIONS).body()).contains("\"payment\":null");

        String one = "{\"ids\":[\"" + row + "\"]}";
        assertThat(change("POST", TRANSACTIONS + "/confirm", one).statusCode()).isEqualTo(204);
        assertThat(change("POST", TRANSACTIONS + "/confirm", one).statusCode()).isEqualTo(204);
        assertThat(get(TRANSACTIONS).body()).contains("\"payment\":\"CONFIRMED\"");
        assertThat(get("/api/v1/portfolio/summary").body()).contains("\"count\":0");
    }

    @Test
    void aDatabaseFailureShowsAndLogsNoAmount(CapturedOutput output) throws Exception {
        jdbc.sql("alter table portfolio.txn add constraint made_up_refusal check (amount <> 7391)").update();
        try {
            HttpResponse<String> failed =
                    change("POST", TRANSACTIONS, transaction("101", "BUY", "2021-01-01", null)
                            .replace("10000", "7391"));

            assertThat(failed.statusCode()).isEqualTo(500);
            assertThat(failed.body()).doesNotContain("7391", "made_up_refusal");
            assertThat(output.getAll()).contains("DataIntegrityViolationException")
                    .doesNotContain("7391", "made_up_refusal");
        } finally {
            jdbc.sql("alter table portfolio.txn drop constraint made_up_refusal").update();
        }
    }

    private static String transaction(String fund, String kind, String date, String units) {
        return "{\"schemeCode\":" + fund + ",\"kind\":\"" + kind + "\",\"tradeDate\":\"" + date
                + "\",\"amount\":\"10000\"" + (units == null ? "" : ",\"units\":\"" + units + "\"") + "}";
    }

    private HttpResponse<String> buy(String date) throws Exception {
        HttpResponse<String> added = change("POST", TRANSACTIONS, transaction("101", "BUY", date, null));
        assertThat(added.statusCode()).isEqualTo(201);
        return added;
    }

    private static String id(String body) {
        var found = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(body);
        assertThat(found.find()).isTrue();
        return found.group(1);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return send(loggedIn(request("GET", path, null)));
    }

    private HttpResponse<String> change(String method, String path, String body) throws Exception {
        return send(withToken(loggedIn(request(method, path, body))));
    }

    private HttpRequest.Builder request(String method, String path, String body) {
        var request = HttpRequest.newBuilder(URI.create(
                "http://127.0.0.1:" + environment.getRequiredProperty("local.server.port") + path));
        if (body == null) {
            return request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return request.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
    }

    private static HttpRequest.Builder loggedIn(HttpRequest.Builder request) {
        return request.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                ("owner:" + DatabaseTest.APP_PASSWORD).getBytes(StandardCharsets.UTF_8)));
    }

    private static HttpRequest.Builder withToken(HttpRequest.Builder request) {
        return request.header("Cookie", "XSRF-TOKEN=" + TOKEN).header("X-XSRF-TOKEN", TOKEN);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
