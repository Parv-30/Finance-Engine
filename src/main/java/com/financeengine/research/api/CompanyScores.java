package com.financeengine.research.api;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface CompanyScores {

    /**
     * Empty if there is no such company.
     *
     * @throws ScreeningUnavailableException while figures and prices are not stored
     */
    Optional<CompanyScore> score(UUID companyId, LocalDate asOf);
}
