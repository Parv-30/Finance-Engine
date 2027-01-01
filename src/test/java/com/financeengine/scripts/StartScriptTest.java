package com.financeengine.scripts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs a copy of scripts/start.ps1 in a made-up project, with stand-ins for Neo4j, npm and the Maven wrapper,
 * so nothing real is started.
 */
@EnabledOnOs(OS.WINDOWS)
class StartScriptTest {

    @TempDir
    Path temp;

    private Path project;
    private Path tools;
    private Path log;

    private record Run(int exit, String output, List<String> calls) {
    }

    @BeforeEach
    void aProjectWithStandIns() throws IOException {
        // A space in the path, as a user's folder may have one.
        project = Files.createDirectories(temp.resolve("a project"));
        tools = Files.createDirectories(temp.resolve("neo4j tools"));
        log = temp.resolve("calls.log");
        Files.createDirectories(project.resolve("scripts"));
        Files.copy(Path.of("scripts", "start.ps1"), project.resolve("scripts").resolve("start.ps1"));
        standIn(project.resolve("mvnw.cmd"), "mvnw", "graph=[%FINANCE_INTERESTS_GRAPH_ENABLED%] in=[%CD%]");
        standIn(Files.createDirectories(temp.resolve("path")).resolve("npm.cmd"), "npm", "");
    }

    @Test
    void itStartsNeo4jThenBuildsTheSiteAndRunsTheApplication() throws Exception {
        Path home = neo4j(tools.resolve("neo4j-community-5.26.35"), "newest");

        Run run = start(freePort());

        assertThat(run.exit()).as(run.output()).isZero();
        assertThat(neo4jCalls()).contains("newest console home=[" + home + "]");
        assertThat(run.calls()).hasSize(2);
        assertThat(run.calls().get(0)).startsWith("npm --prefix web-ui run build");
        assertThat(run.calls().get(1)).startsWith("mvnw spring-boot:run graph=[true] in=[" + project + "]");
    }

    @Test
    void theNewestVersionIsTakenByNumber() throws Exception {
        neo4j(tools.resolve("neo4j-community-5.9.0"), "older");
        neo4j(tools.resolve("neo4j-community-5.26.35"), "newer");

        start(freePort(), "-SkipWebBuild");

        assertThat(neo4jCalls()).startsWith("newer ");
    }

    @Test
    void theParameterComesBeforeNeo4jHomeWhichComesBeforeTheFolder() throws Exception {
        neo4j(tools.resolve("neo4j-community-9.0.0"), "folder");
        Path variable = neo4j(temp.resolve("from variable"), "variable");
        Path parameter = neo4j(temp.resolve("from parameter"), "parameter");

        start(Map.of("NEO4J_HOME", variable.toString()), freePort(), "-SkipWebBuild", "-Neo4jHome",
                parameter.toString());
        assertThat(neo4jCalls()).startsWith("parameter console home=[" + parameter + "]");

        Files.delete(temp.resolve("neo4j.log"));
        start(Map.of("NEO4J_HOME", variable.toString()), freePort(), "-SkipWebBuild");
        assertThat(neo4jCalls()).startsWith("variable console home=[" + variable + "]");
    }

    @Test
    void aRunningNeo4jIsNotStartedAgain() throws Exception {
        neo4j(tools.resolve("neo4j-community-5.26.35"), "newest");

        try (ServerSocket listening = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Run run = start(listening.getLocalPort(), "-SkipWebBuild");

            assertThat(run.exit()).as(run.output()).isZero();
            assertThat(run.output()).contains("already");
            assertThat(run.calls()).singleElement().asString().contains("graph=[true]");
        }
        assertNeo4jNotStarted();
    }

    @Test
    void theApplicationStartsWithoutNeo4jWhenItIsNotFound() throws Exception {
        Run run = start(freePort(), "-SkipWebBuild");

        assertThat(run.exit()).as(run.output()).isZero();
        assertThat(run.output()).contains("Neo4j was not found");
        assertThat(run.calls()).singleElement().asString().startsWith("mvnw spring-boot:run graph=[]");
    }

    @Test
    void neo4jCanBeSkipped() throws Exception {
        neo4j(tools.resolve("neo4j-community-5.26.35"), "newest");

        Run run = start(freePort(), "-SkipNeo4j", "-SkipWebBuild");

        assertThat(run.exit()).as(run.output()).isZero();
        assertThat(run.calls()).singleElement().asString().startsWith("mvnw spring-boot:run graph=[]");
        assertNeo4jNotStarted();
    }

    @Test
    void aGraphSettingAlreadyInTheEnvironmentIsKept() throws Exception {
        neo4j(tools.resolve("neo4j-community-5.26.35"), "newest");

        Run run = start(Map.of("FINANCE_INTERESTS_GRAPH_ENABLED", "false"), freePort(), "-SkipWebBuild");

        assertThat(run.calls()).singleElement().asString().contains("graph=[false]");
        assertThat(neo4jCalls()).startsWith("newest ");
    }

    @Test
    void aFailedSiteBuildStopsBeforeTheApplication() throws Exception {
        Files.writeString(temp.resolve("path").resolve("npm.cmd"), "@exit /b 3\r\n");

        Run run = start(freePort(), "-SkipNeo4j");

        assertThat(run.exit()).isEqualTo(3);
        assertThat(run.calls()).isEmpty();
    }

    private void standIn(Path file, String name, String more) throws IOException {
        Files.writeString(file, "@>>\"" + log + "\" echo " + name + " %* " + more + "\r\n@exit /b 0\r\n");
    }

    private Path neo4j(Path home, String name) throws IOException {
        Path bat = Files.createDirectories(home.resolve("bin")).resolve("neo4j.bat");
        Files.writeString(bat, "@>\"" + temp.resolve("neo4j.log") + "\" echo " + name
                + " %* home=[%NEO4J_HOME%]\r\n");
        return home;
    }

    // Neo4j runs in its own window, so its log may appear after the script has ended.
    private String neo4jCalls() throws Exception {
        Path file = temp.resolve("neo4j.log");
        for (int i = 0; i < 100 && (!Files.exists(file) || Files.size(file) == 0); i++) {
            Thread.sleep(100);
        }
        // Let the window close, so that its folder can be deleted.
        Thread.sleep(500);
        return Files.readString(file).strip();
    }

    private void assertNeo4jNotStarted() throws InterruptedException {
        Thread.sleep(1000);
        assertThat(temp.resolve("neo4j.log")).doesNotExist();
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
    }

    private Run start(int port, String... extra) throws Exception {
        return start(Map.of(), port, extra);
    }

    private Run start(Map<String, String> variables, int port, String... extra) throws Exception {
        Files.deleteIfExists(log);
        List<String> command = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-NonInteractive",
                "-ExecutionPolicy", "Bypass", "-File", project.resolve("scripts").resolve("start.ps1").toString(),
                "-Neo4jPort", Integer.toString(port), "-Neo4jTools", tools.toString()));
        command.addAll(List.of(extra));
        Path output = Files.createTempFile(temp, "output", ".txt");
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(output.toFile());
        Map<String, String> environment = builder.environment();
        environment.remove("NEO4J_HOME");
        environment.remove("FINANCE_INTERESTS_GRAPH_ENABLED");
        environment.put("PATH", temp.resolve("path") + ";" + environment.get("PATH"));
        environment.putAll(variables);
        Process process = builder.start();
        process.getOutputStream().close();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new AssertionError("PowerShell did not finish");
        }
        return new Run(process.exitValue(), new String(Files.readAllBytes(output), StandardCharsets.ISO_8859_1),
                Files.exists(log) ? Files.readAllLines(log) : List.of());
    }
}
