package com.financeengine.research.internal.calc;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * What is known of one company on {@code asOf}. The statement lists hold the latest accepted
 * revision of each year known on that date, in any order; choosing between them is done here.
 */
public record ScoringInput(CompanyKind kind, List<AnnualFigures> consolidated,
        List<AnnualFigures> standalone, Optional<MarketPrice> price, boolean statementHeld,
        boolean possibleMissingAction, LocalDate asOf) {

    public ScoringInput {
        consolidated = List.copyOf(consolidated);
        standalone = List.copyOf(standalone);
    }
}
