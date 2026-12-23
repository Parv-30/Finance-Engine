package com.financeengine.research.internal.screen;

import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.ScoreResult;
import java.util.List;

/**
 * A score in both forms: unrounded to judge and order by, and as shown.
 *
 * @param figures the statements of the basis used, oldest first
 */
record Assessment(ScoreResult exact, List<AnnualFigures> figures, CompanyScore shown) {
}
