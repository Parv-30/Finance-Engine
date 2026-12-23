package com.financeengine.web.internal.marketdata;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.env.Environment;

@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class NavApiIT {

    @Autowired
    private Environment environment;

    private final HttpClient client = HttpClient.newHttpClient();

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/marketdata/navs/summary", "/api/v1/marketdata/navs/held",
            "/api/v1/marketdata/schemes?q=made", "/api/v1/marketdata/nav-jobs",
            "/api/v1/marketdata/navs?scheme=1&from=2026-01-01&to=2026-01-31"})
    void needsTheLogin(String path) throws Exception {
        String credentials = Base64.getEncoder().encodeToString(
                ("owner:" + DatabaseTest.APP_PASSWORD).getBytes(StandardCharsets.UTF_8));

        assertThat(send(request(path)).statusCode()).isEqualTo(401);
        assertThat(send(request(path).header("Authorization", "Basic " + credentials)).statusCode())
                .isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"accept", "reject"})
    void aDecisionNeedsTheLoginAndTheCsrfToken(String decision) throws Exception {
        String path = "/api/v1/marketdata/navs/held/999999/" + decision;
        String credentials = Base64.getEncoder().encodeToString(
                ("owner:" + DatabaseTest.APP_PASSWORD).getBytes(StandardCharsets.UTF_8));
        var token = "made-up-token";

        assertThat(send(post(path).header("Cookie", "XSRF-TOKEN=" + token).header("X-XSRF-TOKEN", token))
                .statusCode()).isEqualTo(401);
        assertThat(send(post(path).header("Authorization", "Basic " + credentials)).statusCode()).isEqualTo(403);
        assertThat(send(post(path).header("Authorization", "Basic " + credentials)
                .header("Cookie", "XSRF-TOKEN=" + token).header("X-XSRF-TOKEN", token))
                .statusCode()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/marketdata/nav-jobs",
            "/api/v1/marketdata/nav-jobs/00000000-0000-0000-0000-000000000000/cancel"})
    void aJobRequestNeedsTheLoginAndTheCsrfToken(String path) throws Exception {
        String credentials = Base64.getEncoder().encodeToString(
                ("owner:" + DatabaseTest.APP_PASSWORD).getBytes(StandardCharsets.UTF_8));
        var token = "made-up-token";

        assertThat(send(post(path).header("Cookie", "XSRF-TOKEN=" + token).header("X-XSRF-TOKEN", token))
                .statusCode()).isEqualTo(401);
        assertThat(send(post(path).header("Authorization", "Basic " + credentials)).statusCode()).isEqualTo(403);
    }

    private HttpRequest.Builder post(String path) {
        return request(path).POST(HttpRequest.BodyPublishers.noBody());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(
                "http://127.0.0.1:" + environment.getRequiredProperty("local.server.port") + path));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
