package com.financeengine.web.internal.portfolio;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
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
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * scripts/portfolio.ps1 in Windows PowerShell. Windows reads a hidden prompt from the console only, so
 * a stand-in for {@code Read-Host} hands the script the password; the rest runs as it is.
 */
@EnabledOnOs(OS.WINDOWS)
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class PortfolioScriptIT {

    private static final Logger log = LoggerFactory.getLogger(PortfolioScriptIT.class);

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

    private static final String[] ADD_SIP = {"add-sip", "-SchemeCode", "101", "-Amount", "7391.50",
        "-DayOfMonth", "1", "-StartDate", "2021-01-01", "-EndDate", "2021-01-31"};

    private record Outcome(int exitCode, String output) {
    }

    @Autowired
    private Environment environment;

    @Autowired
    private JdbcClient jdbc;

    @TempDir
    private Path temp;

    private String port;

    @BeforeEach
    void seed() {
        port = environment.getRequiredProperty("local.server.port");
        MadeUpFund.store(jdbc);
    }

    @Test
    void addsASipWithoutPrintingItsAmount() throws Exception {
        Outcome added = script(DatabaseTest.APP_PASSWORD, ADD_SIP);

        assertThat(added.exitCode()).as(added.output()).isZero();
        String id = jdbc.sql("select id::text from portfolio.sip where amount = 7391.50 and end_date = "
                + "'2021-01-31'").query(String.class).single();
        assertThat(added.output()).contains("Added SIP " + id).doesNotContain("7391");
    }

    @Test
    void theServersReasonForARefusalIsShown() throws Exception {
        Outcome refused = script(DatabaseTest.APP_PASSWORD, "add-sip", "-SchemeCode", "999",
                "-Amount", "7391", "-DayOfMonth", "1", "-StartDate", "2021-01-01");

        assertThat(refused.exitCode()).as(refused.output()).isEqualTo(1);
        assertThat(refused.output()).contains("400", "There is no such fund").doesNotContain("7391");
    }

    @Test
    void aSipWithAPartMissingAsksForNothing() throws Exception {
        Outcome refused = script(DatabaseTest.APP_PASSWORD, "add-sip", "-SchemeCode", "101");

        assertThat(refused.exitCode()).as(refused.output()).isEqualTo(1);
        assertThat(refused.output()).contains("add-sip needs").doesNotContain("Password:");
    }

    @Test
    void aWrongPasswordIsRefusedWithoutBeingShown() throws Exception {
        Outcome refused = script("not-the-password-7391", ADD_SIP);

        assertThat(refused.exitCode()).as(refused.output()).isEqualTo(1);
        assertThat(refused.output()).contains("401");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "backfill | 202 | {\"jobId\":\"made-up-job\"} | 0 | Started backfill made-up-job",
        "backfill | 409 | {\"detail\":\"There is no SIP\"} | 1 | 409 There is no SIP",
        "backfill | 404 | {} | 1 | cannot backfill yet",
        "download-funds | 202 | {\"jobId\":\"made-up-job\"} | 0 | Started backfill made-up-job",
        "download-funds | 409 | {\"detail\":\"A job is unfinished\"} | 1 | 409 A job is unfinished"
    })
    void startsABackfillWithTheCsrfToken(String action, int status, String body, int exitCode, String message)
            throws Exception {
        List<String> posted = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            boolean loggedIn = exchange.getRequestHeaders().containsKey("Authorization");
            int code = loggedIn ? 200 : 401;
            String answer = "[]";
            if (exchange.getRequestMethod().equals("POST")) {
                posted.add(exchange.getRequestURI().getPath() + " "
                        + exchange.getRequestHeaders().getFirst("X-XSRF-TOKEN") + " "
                        + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                code = status;
                answer = body;
            }
            exchange.getResponseHeaders().add("X-Trace-Id", "made-up");
            exchange.getResponseHeaders().add("Set-Cookie", "XSRF-TOKEN=made-up-token; Path=/");
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            byte[] bytes = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(code, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            port = Integer.toString(server.getAddress().getPort());

            Outcome outcome = script(DatabaseTest.APP_PASSWORD, action);

            assertThat(outcome.exitCode()).as(outcome.output()).isEqualTo(exitCode);
            assertThat(outcome.output()).contains(message);
            String scope = action.equals("download-funds") ? ",\"scope\":\"DIRECT_GROWTH\"" : "";
            assertThat(posted).containsExactly(
                    "/api/v1/marketdata/nav-jobs made-up-token {\"kind\":\"BACKFILL\"" + scope + "}");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void thePasswordIsNotAskedForWhenNothingLikeTheApplicationListens() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            port = Integer.toString(server.getAddress().getPort());

            Outcome refused = script(DatabaseTest.APP_PASSWORD, "backfill");

            assertThat(refused.exitCode()).as(refused.output()).isEqualTo(1);
            assertThat(refused.output()).contains("finance-engine is not on port " + port)
                    .doesNotContain("Password:");
        } finally {
            server.stop(0);
        }
    }

    private Outcome script(String password, String... arguments) throws IOException, InterruptedException {
        Path script = Path.of("scripts", "portfolio.ps1").toAbsolutePath();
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
        log.info("portfolio.ps1 {} exited {}", arguments[0], process.exitValue());
        return new Outcome(process.exitValue(), text);
    }
}
