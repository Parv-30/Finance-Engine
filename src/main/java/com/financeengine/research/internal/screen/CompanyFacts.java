package com.financeengine.research.internal.screen;

import com.financeengine.filings.api.Company;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.MarketPrice;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The figures and price of a company, as research needs them.
 */
public interface CompanyFacts {

    /**
     * @return the latest accepted revision of each annual period known on {@code asOf}, money in
     *     rupees, and the latest price on or before {@code asOf}
     */
    Facts of(Company company, LocalDate asOf);

    record StatementFigures(UUID statementId, LocalDate knownFrom, AnnualFigures figures) {
    }

    record Facts(List<StatementFigures> consolidated, List<StatementFigures> standalone,
            Optional<MarketPrice> price, boolean statementHeld, boolean possibleMissingAction) {
    }
}
