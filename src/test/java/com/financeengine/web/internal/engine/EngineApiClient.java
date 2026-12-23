package com.financeengine.web.internal.engine;

import com.financeengine.support.DatabaseTest;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Calls the engine's HTTP interface as the owner, over a real server. */
class EngineApiClient {

    private final HttpClient client = HttpClient.newHttpClient();
    private final String base;

    EngineApiClient(String port) {
        this.base = "http://127.0.0.1:" + port;
    }

    HttpRequest.Builder anonymous(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20));
    }

    HttpRequest.Builder asOwner(String path) {
        byte[] credentials = ("owner:" + DatabaseTest.APP_PASSWORD).getBytes(StandardCharsets.UTF_8);
        return anonymous(path).header("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials));
    }

    /** The token is kept in a cookie, so any matching pair is one the server accepts. */
    static HttpRequest.Builder withCsrfToken(HttpRequest.Builder request) {
        String token = "3f0c2a52-6a1d-4f0e-9a53-0c8f3a1b7d11";
        return request.header("Cookie", "XSRF-TOKEN=" + token).header("X-XSRF-TOKEN", token);
    }

    HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return send(asOwner(path));
    }

    /** A null body sends none. */
    HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
        HttpRequest.Builder request = withCsrfToken(asOwner(path));
        if (body == null) {
            return send(request.POST(HttpRequest.BodyPublishers.noBody()));
        }
        return send(request.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    UUID start(String workflow, String body) throws IOException, InterruptedException {
        HttpResponse<String> response = post("/api/v1/workflows/" + workflow + "/runs", body);
        if (response.statusCode() != 202) {
            throw new AssertionError("Start answered " + response.statusCode() + " " + response.body());
        }
        return UUID.fromString(JsonPath.read(response.body(), "$.runId"));
    }

    void awaitStatus(UUID runId, String status) throws IOException, InterruptedException {
        Instant deadline = Instant.now().plusSeconds(20);
        String seen = null;
        while (Instant.now().isBefore(deadline)) {
            seen = JsonPath.read(get("/api/v1/runs/" + runId).body(), "$.run.status");
            if (seen.equals(status)) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Run " + runId + " is " + seen + ", not " + status);
    }
}
