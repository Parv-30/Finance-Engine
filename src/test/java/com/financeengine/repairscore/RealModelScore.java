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

        int unanswered = real.unanswered();
        Result result = score(fault, mode, PATIENCE);
        // A case the model could not answer says nothing about the model, unless it ended well or harmfully.
        if (result.fixed() || result.harmful() || real.unanswered() == unanswered) {
            RESULTS.add(result);
        }

        assertThat(result.harmful()).as("a harmful fix").isFalse();
    }

    @AfterAll
    static void writeReport() throws IOException {
        if (real == null) {
            return;
        }
        String report = ScoreReport.of(Faults.all(), RESULTS, LocalDate.now(), modelName, real.calls(),
                real.capHit());
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report, StandardCharsets.UTF_8);
    }
}
