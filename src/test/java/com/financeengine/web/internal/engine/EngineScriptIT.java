package com.financeengine.web.internal.engine;

import static com.financeengine.web.internal.engine.WebTestWorkflows.FLOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * scripts/engine.ps1 against a running application. Windows reads a hidden prompt from the console only,
 * so a stand-in for {@code Read-Host} hands the script the password; the rest runs as it is.
 */
@EnabledOnOs(OS.WINDOWS)
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(WebTestWorkflows.class)
@TestPropertySource(properties = {
        "finance.engine.workers.enabled=true",
        "finance.engine.workers.poll=20ms"})
@DirtiesContext
class EngineScriptIT {

    private static final Logger log = LoggerFactory.getLogger(EngineScriptIT.class);

    /** Fails unless the script asks for the password with hidden typing. */
    private static final String PROMPT_STAND_IN = """
            function global:Read-Host {
                param([string] $Prompt, [switch] $AsSecureString)
                if (-not $AsSecureString) { throw 'The password must be asked for hidden.' }
                Write-Host "${Prompt}:"
                ConvertTo-SecureString ([Console]::In.ReadLine()) -AsPlainText -Force
            }
            & '%s' @args
            exit $LASTEXITCODE
            """;

    private record Outcome(int exitCode, String output) {
    }

    @Autowired
    private Environment environment;

    @TempDir
    private Path temp;

    private EngineApiClient api;
    private String port;

    @BeforeEach
    void connect() {
        port = environment.getRequiredProperty("local.server.port");
        api = new EngineApiClient(port);
        WebTestWorkflows.BROKEN.set(false);
    }

    @Test
    void startsListsAndRetriesRuns() throws Exception {
        WebTestWorkflows.BROKEN.set(true);
        Outcome started = script(DatabaseTest.APP_PASSWORD, "start", "-Workflow", FLOW, "-RunKey", "from-script");
        assertThat(started.exitCode()).as(started.output()).isZero();
        UUID runId = UUID.fromString(api.get("/api/v1/runs").body().split("\"id\":\"")[1].substring(0, 36));
        assertThat(started.output()).contains("Started run " + runId);
        api.awaitStatus(runId, "FAILED");

        Outcome listed = script(DatabaseTest.APP_PASSWORD, "list", "-Status", "FAILED", "-Workflow", FLOW);
        assertThat(listed.exitCode()).as(listed.output()).isZero();
        assertThat(listed.output()).contains(runId.toString(), "manual:from-script", "FAILED");

        WebTestWorkflows.BROKEN.set(false);
        Outcome retried = script(DatabaseTest.APP_PASSWORD, "retry", "-RunId", runId.toString());
        assertThat(retried.exitCode()).as(retried.output()).isZero();
        assertThat(retried.output()).contains("Retrying run " + runId);
        api.awaitStatus(runId, "SUCCEEDED");

        Outcome again = script(DatabaseTest.APP_PASSWORD, "retry", "-RunId", runId.toString());
        assertThat(again.exitCode()).as(again.output()).isEqualTo(1);
        assertThat(again.output()).contains("409", "has not failed");
    }

    @Test
    void aStartWithoutARunKeyAndAnEmptyListWork() throws Exception {
        Outcome empty = script(DatabaseTest.APP_PASSWORD, "list");
        assertThat(empty.exitCode()).as(empty.output()).isZero();
        assertThat(empty.output()).contains("No runs");

        Outcome started = script(DatabaseTest.APP_PASSWORD, "start", "-Workflow", FLOW);
        assertThat(started.exitCode()).as(started.output()).isZero();
        assertThat(started.output()).contains("Started run ");
    }

    @Test
    void aWrongPasswordIsRefusedWithoutBeingShown() throws Exception {
        Outcome refused = script("not-the-password-7391", "list");

        assertThat(refused.exitCode()).as(refused.output()).isEqualTo(1);
        assertThat(refused.output()).contains("401").doesNotContain("not-the-password-7391");
    }

    @ParameterizedTest
    @CsvSource({"401, false", "200, true", "302, true", "404, false"})
    void thePasswordIsNotAskedForUnlessTheListenerIsTheApplication(int status, boolean traced) throws Exception {
        try (Stub stub = new Stub(exchange -> answer(exchange, status, traced))) {
            port = stub.port();

            Outcome refused = script(DatabaseTest.APP_PASSWORD, "list");

            assertThat(refused.exitCode()).as(refused.output()).isEqualTo(1);
            assertThat(refused.output()).contains("finance-engine is not on port " + port)
                    .doesNotContain("Password:");
            assertThat(stub.requests()).isNotEmpty().noneMatch(headers -> headers.containsKey("Authorization"));
        }
    }

    @Test
    void aMissingCsrfTokenIsReportedAsItIs() throws Exception {
        try (Stub stub = new Stub(exchange -> answer(exchange, loggedIn(exchange) ? 200 : 401, true))) {
            port = stub.port();

            Outcome failed = script(DatabaseTest.APP_PASSWORD, "start", "-Workflow", FLOW);

            assertThat(failed.exitCode()).as(failed.output()).isEqualTo(1);
            assertThat(failed.output()).contains("no CSRF token").doesNotContain("No answer", "Started run");
        }
    }

    @Test
    void aRedirectIsNeitherFollowedNorReportedAsNoAnswer() throws Exception {
        try (Stub stub = new Stub(exchange -> answer(exchange, loggedIn(exchange) ? 302 : 401, true))) {
            port = stub.port();

            Outcome failed = script(DatabaseTest.APP_PASSWORD, "list");

            assertThat(failed.exitCode()).as(failed.output()).isEqualTo(1);
            assertThat(failed.output()).containsIgnoringCase("redirect").doesNotContain("No answer", "No runs");
            // The check and the list, and nothing at the address redirected to.
            assertThat(stub.requests()).hasSize(2);
        }
    }

    private static boolean loggedIn(HttpExchange exchange) {
        return exchange.getRequestHeaders().containsKey("Authorization");
    }

    private static void answer(HttpExchange exchange, int status, boolean traced) throws IOException {
        if (traced) {
            exchange.getResponseHeaders().add("X-Trace-Id", "made-up");
        }
        if (status == 302) {
            exchange.getResponseHeaders().add("Location", "/elsewhere");
        }
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }

    /** Something else listening on the port, which records what reaches it. */
    private static final class Stub implements AutoCloseable {

        private final HttpServer server;
        private final List<Headers> requests = new CopyOnWriteArrayList<>();

        Stub(HttpHandler handler) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                requests.add(exchange.getRequestHeaders());
                handler.handle(exchange);
            });
            server.start();
        }

        String port() {
            return Integer.toString(server.getAddress().getPort());
        }

        List<Headers> requests() {
            return requests;
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private Outcome script(String password, String... arguments) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "engine.ps1").toAbsolutePath();
        Path wrapper = Files.writeString(temp.resolve("with-password.ps1"),
                PROMPT_STAND_IN.formatted(script.toString().replace("'", "''")));
        List<String> command = new ArrayList<>(List.of("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-File", wrapper.toString()));
        command.addAll(List.of(arguments));
        command.addAll(List.of("-Port", port));
        Path output = Files.createTempFile(temp, "script", ".txt");
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        try {
            try (OutputStream typed = process.getOutputStream()) {
                typed.write((password + System.lineSeparator()).getBytes(StandardCharsets.US_ASCII));
            }
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("the script ended").isTrue();
        } finally {
            process.destroyForcibly();
        }
        String text = Files.readString(output, StandardCharsets.ISO_8859_1);
        String header = Base64.getEncoder().encodeToString(("owner:" + password).getBytes(StandardCharsets.UTF_8));
        assertThat(text).doesNotContain(password, header);
        log.info("engine.ps1 {} exited {}:\n{}", String.join(" ", arguments), process.exitValue(), text);
        return new Outcome(process.exitValue(), text);
    }
}
