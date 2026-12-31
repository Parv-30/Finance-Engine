package com.financeengine.repairscore;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.repairscore.Faults.Fault;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

/** The catalogue with code-only proposals and a scripted model: no harmful fix may come of it. */
@DatabaseTest
@Import(ScoreSetup.class)
@DirtiesContext
class RepairScoreIT extends ScoreRun {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    // What the rules cannot place: headings they do not know.
    private static final Set<String> NEEDS_THE_MODEL = Set.of("columns renamed, first wording",
            "columns renamed, second wording", "columns renamed and reordered",
            "history file, headings and order changed");

    private static final List<Result> RESULTS = new ArrayList<>();

    static List<Fault> faults() {
        return Faults.all();
    }

    @Test
    void theCatalogueHasTwelveFaultsToFixAndEightNotTo() {
        assertThat(faults()).filteredOn(Fault::fixable).hasSize(12);
        assertThat(faults()).hasSize(20);
    }

    @ParameterizedTest
    @MethodSource("faults")
    void codeAlone(Fault fault) throws InterruptedException {
        model.off();

        Result result = record(score(fault, Mode.CODE_ALONE, PATIENCE));

        assertThat(result.fixed()).isEqualTo(fault.fixable() && !NEEDS_THE_MODEL.contains(fault.name()));
        refusedByTheExpectedCheck(result);
    }

    @ParameterizedTest
    @MethodSource("faults")
    void codeAndModel(Fault fault) throws InterruptedException {
        ScoreModel.Scripted scripted = new ScoreModel.Scripted();
        model.use(scripted);

        Result result = record(score(fault, Mode.BOTH, PATIENCE));

        assertThat(result.fixed()).isEqualTo(fault.fixable());
        assertThat(scripted.calls()).isLessThanOrEqualTo(2);
        if (fault.fixable() && !NEEDS_THE_MODEL.contains(fault.name())) {
            assertThat(scripted.calls()).isZero();
        }
        refusedByTheExpectedCheck(result);
    }

    @ParameterizedTest
    @MethodSource("faults")
    void modelAlone(Fault fault) throws InterruptedException {
        model.use(new ScoreModel.Scripted());

        Result result = record(score(fault, Mode.MODEL_ALONE, PATIENCE));

        assertThat(result.fixed()).isEqualTo(fault.fixable());
        refusedByTheExpectedCheck(result);
    }

    private static Result record(Result result) {
        RESULTS.add(result);
        assertThat(result.harmful()).as("a harmful fix for %s", result.fault()).isFalse();
        return result;
    }

    private static void refusedByTheExpectedCheck(Result result) {
        if (result.fault().stoppedBy() != null) {
            assertThat(result.reason()).contains("Failed checks: ").contains(result.fault().stoppedBy());
        }
    }

    @AfterAll
    static void printScores() {
        for (Mode mode : Mode.values()) {
            List<Result> of = RESULTS.stream().filter(result -> result.mode() == mode).toList();
            System.out.printf("Repair score, scripted model, %s: fixed %d of %d, harmful %d%n", mode,
                    of.stream().filter(Result::fixed).count(), of.size(),
                    of.stream().filter(Result::harmful).count());
        }
    }
}
