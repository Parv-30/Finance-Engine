package com.financeengine.web.internal.events;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.support.DatabaseTest;
import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** The dead delivery requests, with the relay running. Closed afterwards, so it stops with this class. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(DeadEventApiIT.Consumers.class)
@TestPropertySource(properties = {
        "finance.engine.relay.enabled=true",
        "finance.engine.relay.poll=20ms",
        "finance.engine.relay.max-attempts=1"})
@DirtiesContext
class DeadEventApiIT {

    private static final String DEAD = "/api/v1/events/dead";
    private static final String CONSUMER = "test.web-consumer";
    private static final String SOME_RETRY = DEAD + "/00000000-0000-0000-0000-000000000001/" + CONSUMER + "/retry";
    private static final String TOKEN = "3f0c2a52-6a1d-4f0e-9a53-0c8f3a1b7d11";

    private static final AtomicBoolean BROKEN = new AtomicBoolean();

    @TestConfiguration(proxyBeanMethods = false)
    static class Consumers {

        @Bean
        EventHandler webConsumer() {
            return new EventHandler() {
                @Override
                public String consumerName() {
                    return CONSUMER;
                }

                @Override
                public String eventType() {
                    return "test.web-event";
                }

                @Override
                public int eventVersion() {
                    return 1;
                }

                @Override
                public void handle(Event event) {
                    if (BROKEN.get()) {
                        throw new IllegalStateException("holding 98765.43");
                    }
                }
            };
        }
    }

    private final HttpClient client = HttpClient.newHttpClient();

    @Autowired
    private Environment environment;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void breakTheConsumer() {
        BROKEN.set(true);
    }

    @ParameterizedTest
    @CsvSource({"GET, " + DEAD, "POST, " + SOME_RETRY})
    void bothRequestsNeedTheLogin(String method, String path) throws Exception {
        var request = withCsrfToken(anonymous(path)).method(method, HttpRequest.BodyPublishers.noBody());

        assertThat(send(request).statusCode()).isEqualTo(401);
    }

    @Test
    void aRetryWithoutACsrfTokenIsForbidden() throws Exception {
        UUID id = deadDelivery();

        var response = send(asOwner(retry(id)).POST(HttpRequest.BodyPublishers.noBody()));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(status(id)).isEqualTo("DEAD");
    }

    @Test
    void aDeadDeliveryIsListedWithoutItsPayloadOrMessageAndRetried() throws Exception {
        UUID id = deadDelivery();

        var listed = get(DEAD);

        assertThat(listed.statusCode()).isEqualTo(200);
        Map<String, Object> row = JsonPath.read(listed.body(), "$[0]");
        assertThat(row).containsOnlyKeys("eventId", "consumer", "eventType", "eventVersion", "attempts",
                        "lastError", "traceId", "occurredAt", "failedAt")
                .containsEntry("eventId", id.toString())
                .containsEntry("consumer", CONSUMER)
                .containsEntry("lastError", IllegalStateException.class.getName());
        assertThat(listed.body()).doesNotContain("98765", "payload", "amount");

        BROKEN.set(false);
        var retried = post(retry(id));

        assertThat(retried.statusCode()).isEqualTo(202);
        assertThat(retried.body()).isEmpty();
        await(() -> status(id).equals("DONE"));
        assertThat(get(DEAD).body()).isEqualTo("[]");
        assertProblem(post(retry(id)), 404);
    }

    @Test
    void anUnknownDeliveryIsNotFound() throws Exception {
        assertProblem(post(SOME_RETRY), 404);
    }

    @Test
    void theListHoldsFiftyUnlessAskedForMore() throws Exception {
        for (int i = 0; i < 51; i++) {
            insertDead();
        }

        assertThat(listed("")).hasSize(50);
        assertThat(listed("?limit=51")).hasSize(51);
        assertThat(listed("?limit=1")).hasSize(1);
        assertThat(listed("?limit=200")).hasSize(51);
    }

    @ParameterizedTest
    @ValueSource(strings = {"limit=0", "limit=201", "limit=-1", "limit=abc", "limit=99999999999"})
    void aLimitOutOfRangeIsRejected(String query) throws Exception {
        assertProblem(get(DEAD + "?" + query), 400);
    }

    @ParameterizedTest
    @ValueSource(strings = {DEAD + "/abc/" + CONSUMER + "/retry",
            DEAD + "/00000000-0000-0000-0000-000000000001/a%20b/retry"})
    void aMalformedRetryPathIsRejected(String path) throws Exception {
        assertProblem(post(path), 400);
    }

    @Test
    void aWrongMethodIsAProblem() throws Exception {
        assertProblem(post(DEAD), 405);
        assertProblem(get(SOME_RETRY), 405);
    }

    private static String retry(UUID eventId) {
        return DEAD + "/" + eventId + "/" + CONSUMER + "/retry";
    }

    /** Written as a step writes it; the running relay fails it once, which is its last attempt. */
    private UUID deadDelivery() throws InterruptedException {
        UUID id = insertEvent("test.web-event", null);
        await(() -> status(id).equals("DEAD"));
        return id;
    }

    private void insertDead() {
        OffsetDateTime now = Instant.now().atOffset(ZoneOffset.UTC);
        UUID id = insertEvent("test.unheard", now);
        jdbc.sql("""
                insert into engine.event_delivery
                    (event_id, consumer, status, attempts, available_at, last_error, finished_at)
                values (?, ?, 'DEAD', 1, ?, 'java.lang.Error', ?)
                """).params(id, CONSUMER, now, now).update();
    }

    private UUID insertEvent(String type, OffsetDateTime publishedAt) {
        UUID id = UUID.randomUUID();
        OffsetDateTime now = Instant.now().atOffset(ZoneOffset.UTC);
        jdbc.sql("""
                insert into engine.outbox
                    (id, event_type, event_version, aggregate_id, payload, trace_id, occurred_at,
                     available_at, attempts, published_at)
                values (?, ?, 1, 'abc', '{"amount":"98765.43"}', 'trace-1', ?, ?, 0,
                        cast(? as timestamptz))
                """).params(id, type, now, now, publishedAt == null ? null : publishedAt.toString()).update();
        return id;
    }

    private String status(UUID eventId) {
        return jdbc.sql("select status from engine.event_delivery where event_id = ?")
                .param(eventId)
                .query(String.class)
                .optional()
                .orElse("none");
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(20);
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("waiting for the relay").isBefore(deadline);
            Thread.sleep(20);
        }
    }

    private List<Object> listed(String query) throws Exception {
        var response = get(DEAD + query);
        assertThat(response.statusCode()).isEqualTo(200);
        return JsonPath.read(response.body(), "$[*]");
    }

    private static void assertProblem(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body()).doesNotContain("Exception", "com.financeengine", "org.springframework",
                "java.", "select ");
    }

    private HttpRequest.Builder anonymous(String path) {
        String base = "http://127.0.0.1:" + environment.getRequiredProperty("local.server.port");
        return HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20));
    }

    private HttpRequest.Builder asOwner(String path) {
        byte[] credentials = ("owner:" + DatabaseTest.APP_PASSWORD).getBytes(StandardCharsets.UTF_8);
        return anonymous(path).header("Authorization", "Basic " + Base64.getEncoder().encodeToString(credentials));
    }

    private static HttpRequest.Builder withCsrfToken(HttpRequest.Builder request) {
        return request.header("Cookie", "XSRF-TOKEN=" + TOKEN).header("X-XSRF-TOKEN", TOKEN);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return send(asOwner(path));
    }

    private HttpResponse<String> post(String path) throws Exception {
        return send(withCsrfToken(asOwner(path)).POST(HttpRequest.BodyPublishers.noBody()));
    }
}
