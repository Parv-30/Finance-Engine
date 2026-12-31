package com.financeengine.repairscore;

import com.financeengine.repairscore.Faults.Fault;
import com.financeengine.repairscore.ScoreRun.Mode;
import com.financeengine.repairscore.ScoreRun.Result;
import java.time.LocalDate;
import java.util.List;

/** The page a score is written to. A case without a result is shown, and never leaves the totals. */
final class ScoreReport {

    private static final String NOT_RUN = "not run";

    private ScoreReport() {
    }

    static String of(List<Fault> faults, List<Result> results, LocalDate date, String model, int calls,
            boolean capHit) {
        StringBuilder report = new StringBuilder("# Repair score\n\n")
                .append("Run on ").append(date).append(" with `").append(model).append("`, ")
                .append(calls).append(" model calls. Made-up files only. A request that two scores ")
                .append("share is asked once.\n\n");
        warn(report, faults.size() * Mode.values().length, results.size(), capHit);
        totals(report, faults, results);
        rows(report, faults, results);
        return report.toString();
    }

    private static void warn(StringBuilder report, int cases, int run, boolean capHit) {
        if (capHit) {
            report.append("**This run is incomplete: the cap of ").append(ScoreModel.Real.MAX_CALLS)
                    .append(" model calls was reached. The model was not asked after that.**\n\n");
        }
        if (run < cases) {
            report.append("**This run is incomplete: ").append(cases - run).append(" of ").append(cases)
                    .append(" cases did not run. Do not read the totals as a score.**\n\n");
        }
    }

    private static void totals(StringBuilder report, List<Fault> faults, List<Result> results) {
        long fixable = faults.stream().filter(Fault::fixable).count();
        report.append("| Score | Fixed | Harmful | Not run |\n|---|---|---|---|\n");
        for (Mode mode : Mode.values()) {
            List<Result> of = results.stream().filter(result -> result.mode() == mode).toList();
            report.append("| ").append(label(mode)).append(" | ")
                    .append(of.stream().filter(Result::fixed).count()).append(" of ").append(fixable).append(" | ")
                    .append(of.stream().filter(Result::harmful).count()).append(" | ")
                    .append(faults.size() - of.size()).append(" |\n");
        }
    }

    private static void rows(StringBuilder report, List<Fault> faults, List<Result> results) {
        report.append("\n| Fault | Should be fixed | ");
        for (Mode mode : Mode.values()) {
            report.append(label(mode)).append(" | ");
        }
        report.append("\n|---|---|---|---|---|\n");
        for (Fault fault : faults) {
            report.append("| ").append(fault.name()).append(" | ").append(fault.fixable() ? "yes" : "no").append(" | ");
            for (Mode mode : Mode.values()) {
                report.append(cell(results, fault, mode)).append(" | ");
            }
            report.setLength(report.length() - 1);
            report.append('\n');
        }
    }

    private static String cell(List<Result> results, Fault fault, Mode mode) {
        return results.stream()
                .filter(result -> result.fault().equals(fault) && result.mode() == mode)
                .findFirst()
                .map(result -> result.harmful() ? "HARMFUL" : result.fixed() ? "fixed" : "not fixed")
                .orElse(NOT_RUN);
    }

    private static String label(Mode mode) {
        return switch (mode) {
            case CODE_ALONE -> "Code alone";
            case MODEL_ALONE -> "Model alone";
            case BOTH -> "Both";
        };
    }
}
