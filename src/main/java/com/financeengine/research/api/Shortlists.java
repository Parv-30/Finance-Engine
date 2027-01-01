package com.financeengine.research.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Screening and saved shortlists (RFC 0005). Every method throws {@link InvalidScreenException}
 * for a missing or out of range argument.
 */
public interface Shortlists {

    int MAX_LIMIT = 100;

    RuleSet addRuleSet(String name, ScreenRules rules);

    /** Newest first. */
    List<RuleSet> ruleSets(int limit);

    /**
     * Screens every listed company by what was known on {@code asOf}. Nothing is stored.
     *
     * @throws ScreeningUnavailableException while figures and prices are not stored
     */
    ScreenResult screen(ScreenRules rules, LocalDate asOf);

    /**
     * Screens and stores the result. The same transaction writes the event
     * {@code research.shortlist-saved} version 1, whose aggregate is the shortlist ID and whose
     * payload is {@code {"shortlistId":"..."}}; {@link #shortlist} reads what was saved.
     *
     * @throws ScreeningUnavailableException while figures and prices are not stored
     */
    SavedShortlist save(String name, ScreenRules rules, LocalDate asOf);

    /** Newest first. */
    List<ShortlistSummary> shortlists(int limit);

    Optional<SavedShortlist> shortlist(UUID id);
}
