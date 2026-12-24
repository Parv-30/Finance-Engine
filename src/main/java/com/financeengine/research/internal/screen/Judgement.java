package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.calc.FigureItem.OPERATING_CASH_FLOW;
import static com.financeengine.research.internal.calc.FigureItem.PROFIT_AFTER_TAX;
import static com.financeengine.research.internal.calc.FigureItem.REVENUE;

import com.financeengine.filings.api.Industry;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.ScreenReason;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.FigureItem;
import com.financeengine.research.internal.calc.ScoreComponent;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Applies the rules to one company. A rule that certainly fails decides, whatever else is unknown;
 * without one, anything unknown leaves the company unjudged.
 */
final class Judgement {

    enum Outcome {
        PASSED, FAILED, NOT_JUDGED
    }

    record Verdict(Outcome outcome, List<ScreenReason> reasons) {
    }

    private Judgement() {
    }

    static Verdict of(Assessment assessment, ScreenRules rules) {
        CompanyScore score = assessment.shown();
        if (score.industry() == Industry.INSURER) {
            return new Verdict(Outcome.NOT_JUDGED, List.of(ScreenReason.insurer()));
        }
        List<ScreenReason> failed = failures(assessment, rules);
        if (!failed.isEmpty()) {
            return new Verdict(Outcome.FAILED, failed);
        }
        List<ScreenReason> unknown = unknowns(assessment, rules);
        return new Verdict(unknown.isEmpty() ? Outcome.PASSED : Outcome.NOT_JUDGED, unknown);
    }

    private static List<ScreenReason> failures(Assessment assessment, ScreenRules rules) {
        CompanyScore score = assessment.shown();
        List<ScreenReason> failed = new ArrayList<>();
        if (!rules.industries().isEmpty() && !rules.industries().contains(score.industry())) {
            failed.add(ScreenReason.industry());
        }
        rules.minimumScores().forEach((component, minimum) -> {
            BigDecimal found = assessment.exact().components()
                    .get(ScoreComponent.valueOf(component.name()));
            if (found != null && found.compareTo(minimum) < 0) {
                failed.add(ScreenReason.minimumScore(component));
            }
        });
        rules.excludedWarnings().stream()
                .filter(score.warnings()::contains)
                .forEach(warning -> failed.add(ScreenReason.excludedWarning(warning)));
        if (rules.excludeStale() && (score.staleFigures() || score.stalePrice())) {
            failed.add(ScreenReason.staleData());
        }
        return failed;
    }

    /** Every component is needed, as passed companies are ordered by the overall score. */
    private static List<ScreenReason> unknowns(Assessment assessment, ScreenRules rules) {
        List<ScreenReason> unknown = new ArrayList<>();
        for (Component component : Component.values()) {
            if (!assessment.shown().components().containsKey(component)) {
                unknown.add(ScreenReason.scoreUnknown(component));
            }
        }
        rules.excludedWarnings().stream()
                .filter(warning -> cannotTell(warning, assessment))
                .forEach(warning -> unknown.add(ScreenReason.warningUnknown(warning)));
        return unknown;
    }

    /**
     * Only for the warnings that read figures no score needs: an unknown figure raises no warning,
     * which must not pass for a clean result.
     */
    private static boolean cannotTell(CompanyWarning warning, Assessment assessment) {
        return switch (warning) {
            case REVENUE_DOWN -> figure(assessment, 0, REVENUE).isEmpty()
                    || figure(assessment, 1, REVENUE).isEmpty();
            // not raised for a lender, so there is nothing to tell
            case PROFIT_WITHOUT_CASH -> !lender(assessment.shown().industry())
                    && figure(assessment, 0, PROFIT_AFTER_TAX)
                            .map(profit -> profit.signum() > 0
                                    && figure(assessment, 0, OPERATING_CASH_FLOW).isEmpty())
                            .orElse(true);
            default -> false;
        };
    }

    private static boolean lender(Industry industry) {
        return industry == Industry.BANK || industry == Industry.NBFC;
    }

    /** From the statement ending that many years before the latest. */
    private static Optional<BigDecimal> figure(Assessment assessment, int yearsBefore,
            FigureItem item) {
        return assessment.exact().periodEnd().flatMap(latest -> {
            YearMonth wanted = YearMonth.from(latest).minusYears(yearsBefore);
            return assessment.figures().stream()
                    .filter(statement -> YearMonth.from(statement.periodEnd()).equals(wanted))
                    .findFirst()
                    .map((AnnualFigures statement) -> statement.values().get(item));
        });
    }
}
