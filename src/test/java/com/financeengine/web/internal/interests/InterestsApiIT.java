package com.financeengine.web.internal.interests;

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

/** The requests against the running application, with no companies or funds stored. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class InterestsApiIT {

    @Autowired
    private Environment environment;

    private final CookieManager cookies = new CookieManager();
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

    @Test
    void aHintIsKeptUntilErasedAndTheGraphShowsAsOff() throws Exception {
        assertThat(get("/api/v1/interests").body())
                .contains("\"learned\":[]", "\"graph\":{\"state\":\"OFF\",\"lastSynced\":null}");

        assertThat(send("PUT", "/api/v1/interests/hint", "{\"topics\":[\"banking\"]}").statusCode()).isEqualTo(204);
        assertThat(get("/api/v1/suggestions?type=COMPANY&limit=20").body())
                .contains("\"method\":\"SIMPLE\"", "\"fundsLoaded\":false", "\"items\":[]");
        assertThat(send("POST", "/api/v1/interests/activity",
                "{\"kind\":\"OPENED\",\"type\":\"COMPANY\",\"id\":\"" + UUID.randomUUID() + "\"}").statusCode())
                .isEqualTo(404);
        assertThat(get("/api/v1/companies/" + UUID.randomUUID() + "/topics").statusCode()).isEqualTo(404);
        assertThat(send("POST", "/api/v1/interests/graph/rebuild", "").statusCode()).isEqualTo(409);
        assertThat(send("DELETE", "/api/v1/interests", "").statusCode()).isEqualTo(204);
    }

    private HttpRequest.Builder request(String path) {
        String login = "owner:" + DatabaseTest.APP_PASSWORD;
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"
                        + environment.getProperty("local.server.port") + path))
                .header("Authorization", "Basic " + Base64.getEncoder()
                        .encodeToString(login.getBytes(StandardCharsets.UTF_8)));
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(request(path).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        String token = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                .findFirst().orElseThrow().getValue();
        return client.send(request(path).header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", token)
                .method(method, HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }
}
