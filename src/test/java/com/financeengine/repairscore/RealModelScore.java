package com.financeengine.repairscore;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.repairscore.Faults.Fault;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * The catalogue with the real model, which uses the owner's quota and so runs only when
 * {@code scripts/score-repair.ps1} asks for it. Its name keeps it out of the build.
 */
@EnabledIfSystemProperty(named = "repairscore.real", matches = "true")
@DatabaseTest
@TestPropertySource(properties = {"finance.ai.enabled=true", "finance.ai.api-key=${NVIDIA_API_KEY:}",
        "finance.ai.base-url=https://integrate.api.nvidia.com/v1"})
@Import(ScoreSetup.class)
@DirtiesContext
class RealModelScore extends ScoreRun {

    private static final Duration PATIENCE = Duration.ofMinutes(10);
    private static final Path REPORT = Path.of("docs", "research", "repair-score.md");
    private static final List<Result> RESULTS = new ArrayList<>();

    private static ScoreModel.Real real;
    private static String modelName;

    @Autowired
    @Qualifier("languageModel")
    private LanguageModel application;

    @Value("${finance.ai.model}")
    private String name;

    // Each mode of each fault is a case of its own, so that each starts from an empty database.
    static Stream<Arguments> cases() {
        return Faults.all().stream()
                .flatMap(fault -> Stream.of(Mode.values()).map(mode -> Arguments.of(fault, mode)));
    }

    @ParameterizedTest
    @MethodSource("cases")
    void score(Fault fault, Mode mode) throws InterruptedException {
        assertThat(application.state().configured()).as("NVIDIA_API_KEY is set in .env").isTrue();
        if (real == null) {
            real = new ScoreModel.Real(application);
            modelName = name;
        }
        if (mode == Mode.CODE_ALONE) {
            model.off();
        } else {
            model.use(real);
        }

        Result result = score(fault, mode, PATIENCE);
        RESULTS.add(result);

        assertThat(result.harmful()).as("a harmful fix").isFalse();
    }

    @AfterAll
    static void writeReport() throws IOException {
        if (real == null) {
            return;
        }
        StringBuilder report = new StringBuilder("# Repair score\n\n")
                .append("Run on ").append(LocalDate.now()).append(" with `").append(modelName).append("`, ")
                .append(real.calls()).append(" model calls. Made-up files only. A request that two scores ")
                .append("share is asked once.\n\n")
                .append("| Score | Fixed | Harmful |\n|---|---|---|\n");
        for (Mode mode : Mode.values()) {
            List<Result> of = RESULTS.stream().filter(result -> result.mode() == mode).toList();
            report.append("| ").append(label(mode)).append(" | ")
                    .append(of.stream().filter(Result::fixed).count()).append(" of ")
                    .append(of.stream().filter(result -> result.fault().fixable()).count()).append(" | ")
                    .append(of.stream().filter(Result::harmful).count()).append(" |\n");
        }
        report.append("\n| Fault | Should be fixed | ");
        for (Mode mode : Mode.values()) {
            report.append(label(mode)).append(" | ");
        }
        report.append("\n|---|---|---|---|---|\n");
        for (Fault fault : RESULTS.stream().map(Result::fault).distinct().toList()) {
            report.append("| ").append(fault.name()).append(" | ").append(fault.fixable() ? "yes" : "no").append(" | ");
            RESULTS.stream().filter(result -> result.fault() == fault)
                    .forEach(result -> report.append(result.harmful() ? "HARMFUL" : result.fixed() ? "fixed"
                            : "not fixed").append(" | "));
            report.append('\n');
        }
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report, StandardCharsets.UTF_8);
    }

    private static String label(Mode mode) {
        return switch (mode) {
            case CODE_ALONE -> "Code alone";
            case MODEL_ALONE -> "Model alone";
            case BOTH -> "Both";
        };
    }
}
