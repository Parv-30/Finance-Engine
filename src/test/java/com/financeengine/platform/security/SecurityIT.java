package com.financeengine.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Over a real server, because error pages are rendered by a second dispatch that MockMvc skips. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
@Import(SecurityIT.StateChangingEndpoint.class)
class SecurityIT {

    @TestConfiguration(proxyBeanMethods = false)
    @RestController
    static class StateChangingEndpoint {

        @PostMapping("/test/change")
        String change() {
            return "changed";
        }
    }

    private final HttpClient client = HttpClient.newHttpClient();

    @Autowired
    private Environment environment;

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health/liveness", "/actuator/health/readiness"})
    void probesAreOpenAndShowOnlyTheStatus(String path) throws Exception {
        var response = send(request(path));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    void healthIsOpenAndShowsNoDetails() throws Exception {
        var response = send(request("/actuator/health"));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"")
                .doesNotContain("components", "details", "db");
    }

    @Test
    void readinessIncludesTheDatabase(@Autowired HealthEndpointGroups groups) {
        assertThat(groups.get("readiness").isMember("db")).isTrue();
        assertThat(groups.get("liveness").isMember("db")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/actuator", "/actuator/info", "/actuator/metrics", "/actuator/health/db", "/error"})
    void everythingElseNeedsLogin(String path) throws Exception {
        assertThat(send(request(path)).statusCode()).isEqualTo(401);
    }

    @Test
    void wrongPasswordOrUserIsRefused() throws Exception {
        assertThat(send(login(request("/actuator/info"), "owner", "wrong")).statusCode()).isEqualTo(401);
        assertThat(send(login(request("/actuator/info"), "user", DatabaseTest.APP_PASSWORD)).statusCode())
                .isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/info", "/actuator/metrics"})
    void ownerPasswordIsAcceptedWithoutASession(String path) throws Exception {
        var response = send(asOwner(request(path)));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().allValues("set-cookie")).noneMatch(cookie -> cookie.startsWith("JSESSIONID"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/logout"})
    void nothingElseIsExposed(String path) throws Exception {
        assertThat(send(asOwner(request(path))).statusCode()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/actuator/health", "/no-such-page"})
    void aRefusedOrOpenResponseCarriesTheContentSecurityPolicy(String path) throws Exception {
        assertThat(send(request(path)).headers().allValues("content-security-policy"))
                .containsExactly("default-src 'self'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", "/actuator/info"})
    void theOwnersResponsesCarryTheContentSecurityPolicy(String path) throws Exception {
        assertThat(send(asOwner(request(path))).headers().allValues("content-security-policy"))
                .containsExactly("default-src 'self'");
    }

    @Test
    void theBrowserIsAskedForThePasswordOfTheSite() throws Exception {
        assertThat(send(request("/")).headers().firstValue("www-authenticate"))
                .hasValueSatisfying(challenge -> assertThat(challenge).startsWith("Basic"));
    }

    @Test
    void changeWithoutACsrfTokenIsForbidden() throws Exception {
        var response = send(asOwner(request("/test/change")).POST(HttpRequest.BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(403);
    }

    @Test
    void changeWithTheTokenFromTheCookieIsAccepted() throws Exception {
        String cookie = send(asOwner(request("/actuator/info"))).headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("XSRF-TOKEN="))
                .findFirst()
                .orElseThrow();
        assertThat(cookie).doesNotContainIgnoringCase("HttpOnly");
        String token = cookie.substring("XSRF-TOKEN=".length(), cookie.indexOf(';'));

        var response = send(asOwner(request("/test/change"))
                .header("Cookie", "XSRF-TOKEN=" + token)
                .header("X-XSRF-TOKEN", token)
                .POST(HttpRequest.BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("changed");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/info", "/no-such-page"})
    void responseTraceIdIsTheOneInTheLog(String path, CapturedOutput output) throws Exception {
        var response = send(request(path).header("X-Trace-Id", "chosen-by-the-caller"));

        String traceId = response.headers().firstValue("X-Trace-Id").orElseThrow();
        assertThat(traceId).matches("[0-9a-f]{32}");
        assertThat(output.getOut()).containsPattern("\\[" + traceId + "\\].* GET " + path + " ");
    }

    @Test
    void forbiddenResponseHasATraceId() throws Exception {
        var response = send(request("/test/change").POST(HttpRequest.BodyPublishers.noBody()));

        assertThat(response.headers().firstValue("X-Trace-Id")).isPresent();
    }

    /** A user built from APP_PASSWORD makes Spring Boot drop its own user with a generated password. */
    @Test
    void theOwnerIsTheOnlyUserAndThePasswordIsHashed(@Autowired UserDetailsService users,
            @Autowired PasswordEncoder encoder) {
        String stored = users.loadUserByUsername("owner").getPassword();

        assertThat(stored).startsWith("$2").doesNotContain(DatabaseTest.APP_PASSWORD);
        assertThat(encoder.matches(DatabaseTest.APP_PASSWORD, stored)).isTrue();
    }

    @Test
    void shutdownIsGracefulAndTheServerIsLocalOnly() {
        assertThat(environment.getProperty("server.shutdown")).isEqualTo("graceful");
        assertThat(environment.getProperty("spring.lifecycle.timeout-per-shutdown-phase")).isEqualTo("30s");
        assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
    }

    private HttpRequest.Builder request(String path) {
        String port = environment.getRequiredProperty("local.server.port");
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    private static HttpRequest.Builder asOwner(HttpRequest.Builder request) {
        return login(request, "owner", DatabaseTest.APP_PASSWORD);
    }

    private static HttpRequest.Builder login(HttpRequest.Builder request, String user, String password) {
        byte[] credentials = (user + ":" + password).getBytes(StandardCharsets.UTF_8);
        return request.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
