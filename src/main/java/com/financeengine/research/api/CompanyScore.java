package com.financeengine.research.api;

import com.financeengine.filings.api.Industry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A company's scores, shown to two places, with what they were worked out from. A score is an
 * ordering by the scorecard's rules, not a probability of profit.
 *
 * @param periodEnd the end of the latest annual statement used; empty without any
 * @param statementIds the statements of the basis used, oldest first
 * @param components a component missing from the map is unknown
 * @param overall present only when all the components are known
 * @param capitalNotIncluded a lender's risk score was worked out without capital adequacy; never
 *        null, though shortlists saved before this note have none
 * @param badLoansStatementId the standalone statement that gave a bank's net bad-loan ratio when
 *        the basis is consolidated: the ratio is for the company alone, without its subsidiaries.
 *        It is not one of the {@code statementIds}. Never null, likewise
 */
public record CompanyScore(Industry industry, Optional<FiguresBasis> basis,
        Optional<LocalDate> periodEnd, List<UUID> statementIds, Optional<PricePoint> price,
        List<MetricValue> metrics, Map<Component, BigDecimal> components,
        Optional<BigDecimal> overall, int knownMetrics, int totalMetrics,
        Set<CompanyWarning> warnings, boolean staleFigures, boolean stalePrice,
        Boolean capitalNotIncluded, Optional<UUID> badLoansStatementId) {

    public CompanyScore {
        capitalNotIncluded = capitalNotIncluded != null && capitalNotIncluded;
        badLoansStatementId = badLoansStatementId == null ? Optional.empty() : badLoansStatementId;
        statementIds = List.copyOf(statementIds);
        metrics = List.copyOf(metrics);
        Map<Component, BigDecimal> ordered = new EnumMap<>(Component.class);
        ordered.putAll(components);
        components = Collections.unmodifiableMap(ordered);
        Set<CompanyWarning> raised = EnumSet.noneOf(CompanyWarning.class);
        raised.addAll(warnings);
        warnings = Collections.unmodifiableSet(raised);
    }

    public boolean badLoansCompanyAlone() {
        return badLoansStatementId.isPresent();
    }
}
