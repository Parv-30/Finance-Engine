package com.financeengine.repairscore;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.repairscore.Faults.Fault;
import com.financeengine.repairscore.ScoreRun.Mode;
import com.financeengine.repairscore.ScoreRun.Result;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScoreReportTest {

    private static final Fault FIXABLE = Faults.all().stream().filter(Fault::fixable).findFirst().orElseThrow();
    private static final Fault UNFIXABLE =
            Faults.all().stream().filter(fault -> !fault.fixable()).findFirst().orElseThrow();
    private static final List<Fault> FAULTS = List.of(FIXABLE, UNFIXABLE);

    @Test
    void reportsACompleteRun() {
        String report = report(everyResult(), false);

        assertThat(report)
                .contains("Run on 2026-01-02 with `some-model`, 7 model calls.")
                .contains("| Code alone | 1 of 1 | 0 | 0 |")
                .contains(row(FIXABLE, "yes", "fixed | fixed | fixed"))
                .contains(row(UNFIXABLE, "no", "not fixed | not fixed | not fixed"))
                .doesNotContain("incomplete", "not run", "cap of");
    }

    @Test
    void keepsEachCellUnderItsModeWhenACaseDidNotRun() {
        List<Result> results = everyResult();
        results.removeIf(result -> result.fault() == FIXABLE && result.mode() == Mode.MODEL_ALONE);

        assertThat(report(results, false))
                .contains(row(FIXABLE, "yes", "fixed | not run | fixed"))
                .contains("| Model alone | 0 of 1 | 0 | 1 |")
                .contains("**This run is incomplete: 1 of 6 cases did not run.");
    }

    @Test
    void listsAFaultOfWhichNothingRanAndDoesNotShrinkTheTotals() {
        List<Result> results = everyResult();
        results.removeIf(result -> result.fault() == FIXABLE);

        assertThat(report(results, false))
                .contains(row(FIXABLE, "yes", "not run | not run | not run"))
                .contains("| Both | 0 of 1 | 0 | 1 |")
                .contains("3 of 6 cases did not run");
    }

    @Test
    void showsAHarmfulFix() {
        List<Result> results = List.of(new Result(UNFIXABLE, Mode.BOTH, false, true, null));

        assertThat(report(results, false))
                .contains(row(UNFIXABLE, "no", "not run | not run | HARMFUL"))
                .contains("| Both | 0 of 1 | 1 | 1 |");
    }

    @Test
    void saysWhenTheCallCapWasReached() {
        assertThat(report(everyResult(), true))
                .contains("**This run is incomplete: the cap of 30 model calls was reached.");
    }

    private static String report(List<Result> results, boolean capHit) {
        return ScoreReport.of(FAULTS, results, LocalDate.of(2026, 1, 2), "some-model", 7, capHit);
    }

    private static List<Result> everyResult() {
        List<Result> results = new ArrayList<>();
        for (Mode mode : Mode.values()) {
            results.add(new Result(FIXABLE, mode, true, false, null));
            results.add(new Result(UNFIXABLE, mode, false, false, "no fix"));
        }
        return results;
    }

    private static String row(Fault fault, String fixable, String cells) {
        return "| " + fault.name() + " | " + fixable + " | " + cells + " |\n";
    }
}
