package com.financeengine.scripts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Runs scripts/restore-check.ps1 with stand-ins for psql and pg_restore, so no database is used. What the
 * stand-ins cannot show is whether PostgreSQL answers the script's queries as expected.
 */
@EnabledOnOs(OS.WINDOWS)
class RestoreCheckScriptTest {

    // Logs how it was called, and answers from the files beside it.
    private static final String STAND_IN = """
            using System;
            using System.IO;
            class StandIn {
                static int Main(string[] args) {
                    string exe = System.Reflection.Assembly.GetExecutingAssembly().Location;
                    string dir = Path.GetDirectoryName(exe);
                    string name = Path.GetFileNameWithoutExtension(exe);
                    string all = string.Join(" ", args);
                    File.AppendAllText(Path.Combine(dir, "calls.log"), name + " " + all + "\\n");
                    if (name == "psql") {
                        return Answer(dir, all.Contains("query_to_xml") ? "rows" : "check");
                    }
                    return Answer(dir, all.Contains("--data-only") ? "data" : "restore");
                }
                static int Answer(string dir, string what) {
                    string text = Path.Combine(dir, what + ".txt");
                    if (File.Exists(text)) Console.Write(File.ReadAllText(text));
                    string code = Path.Combine(dir, what + ".exit");
                    return File.Exists(code) ? int.Parse(File.ReadAllText(code).Trim()) : 0;
                }
            }
            """;

    private static final String DATA = """
            SET statement_timeout = 0;
            COPY engine.job (id, name) FROM stdin;
            1\tfirst
            2\tCOPY made.up (x) FROM stdin;
            \\.
            COPY portfolio.entry (id) FROM stdin;
            \\.
            """;

    @TempDir
    static Path compiled;

    @TempDir
    Path bin;

    private Path backup;

    private record Run(int exit, String output, List<String> calls) {
    }

    @BeforeAll
    static void compileTheStandIn() throws Exception {
        Path source = Files.writeString(compiled.resolve("stand-in.cs"), STAND_IN);
        Run build = powershell("-Command", "Add-Type -TypeDefinition (Get-Content -Raw -LiteralPath '" + source
                + "') -OutputAssembly '" + compiled.resolve("stand-in.exe") + "' -OutputType ConsoleApplication");
        assertThat(build.exit()).as(build.output()).isZero();
    }

    @BeforeEach
    void aBackupAndTools() throws IOException {
        for (String tool : List.of("psql.exe", "pg_restore.exe")) {
            Files.copy(compiled.resolve("stand-in.exe"), bin.resolve(tool), StandardCopyOption.REPLACE_EXISTING);
        }
        backup = Files.writeString(bin.resolve("finance_engine-made.dump"), "not a real dump");
        answer("data.txt", DATA);
        answer("check.txt", "safe\n");
        answer("rows.txt", "engine.job|2\nportfolio.entry|0\n");
    }

    @Test
    void itRestoresIntoTheTestDatabaseOnlyAndComparesEveryTable() throws Exception {
        Run run = restore();

        assertThat(run.exit()).as(run.output()).isZero();
        assertThat(run.output()).contains("engine.job: 2 rows", "portfolio.entry: 0 rows", "The restore worked");
        assertThat(run.calls()).hasSize(4);
        assertThat(run.calls()).filteredOn(call -> call.contains("--dbname")).hasSize(3)
                .allSatisfy(call -> assertThat(call)
                        .contains("--dbname=finance_engine_restore ", "--username=finance_restore ",
                                "--host=127.0.0.1 "));
        assertThat(run.calls().get(2)).startsWith("pg_restore ")
                .contains("--single-transaction", "--no-owner")
                .doesNotContain("--clean", "--create");
    }

    @ParameterizedTest
    @CsvSource({"privileged, may do more", "member, member of another role", "reaches, can connect to finance_engine",
        "elsewhere, not connected", "notempty, not empty", "anything, could not be checked"})
    void nothingIsRestoredUnlessTheServerSaysItIsSafe(String answered, String said) throws Exception {
        answer("check.txt", answered + "\n");

        Run run = restore();

        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.output()).contains(said);
        assertThat(run.calls()).hasSize(2).noneMatch(call -> call.contains("--single-transaction"));
    }

    @Test
    void aFailedCheckStopsBeforeTheRestore() throws Exception {
        answer("check.exit", "2");

        Run run = restore();

        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.calls()).hasSize(2);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {"engine.job|1,portfolio.entry|0", "engine.job|2"})
    void aTableThatIsShortOrAbsentIsNotAWorkingRestore(String restored) throws Exception {
        answer("rows.txt", restored.replace(',', '\n') + "\n");

        Run run = restore();

        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.output()).contains("does not match").doesNotContain("The restore worked");
    }

    @ParameterizedTest
    @CsvSource({"data, 1", "restore, 3"})
    void aFailureOfPgRestoreIsReported(String step, int calls) throws Exception {
        answer(step + ".exit", "1");

        Run run = restore();

        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.output()).contains("failed").doesNotContain("The restore worked");
        assertThat(run.calls()).hasSize(calls);
    }

    @Test
    void aBackupWithNoTablesProvesNothing() throws Exception {
        answer("data.txt", "SET statement_timeout = 0;\n");

        Run run = restore();

        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.calls()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"-Database, finance_engine", "-User, finance"})
    void neitherTheDatabaseNorTheRoleCanBeChosen(String parameter, String value) throws Exception {
        Run run = restore(parameter, value);

        assertThat(run.exit()).isNotZero();
        assertThat(run.calls()).isEmpty();
    }

    @Test
    void aMissingBackupIsSaidSo() throws Exception {
        Files.delete(backup);

        Run run = restore();

        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.output()).contains("No backup");
        assertThat(run.calls()).isEmpty();
    }

    private void answer(String file, String text) throws IOException {
        Files.writeString(bin.resolve(file), text);
    }

    private Run restore(String... extra) throws Exception {
        List<String> arguments = new ArrayList<>(List.of("-File",
                Path.of("scripts", "restore-check.ps1").toAbsolutePath().toString(), "-Backup", backup.toString(),
                "-PgBin", bin.toString()));
        arguments.addAll(List.of(extra));
        Run run = powershell(arguments.toArray(String[]::new));
        Path log = bin.resolve("calls.log");
        return new Run(run.exit(), run.output(), Files.exists(log) ? Files.readAllLines(log) : List.of());
    }

    private static Run powershell(String... arguments) throws Exception {
        List<String> command = new ArrayList<>(
                List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass"));
        command.addAll(List.of(arguments));
        Path output = Files.createTempFile(compiled, "output", ".txt");
        Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        process.getOutputStream().close();
        if (!process.waitFor(60, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new AssertionError("PowerShell did not finish");
        }
        return new Run(process.exitValue(), new String(Files.readAllBytes(output), StandardCharsets.ISO_8859_1),
                List.of());
    }
}
