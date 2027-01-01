package com.financeengine.research.internal.screen;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.filings.api.Companies;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.InvalidScreenException;
import com.financeengine.research.api.RuleSet;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.api.ScreeningUnavailableException;
import com.financeengine.research.api.ShortlistSummary;
import com.financeengine.research.api.Shortlists;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.support.TransactionOperations;

class ShortlistService implements Shortlists, CompanyScores {

    private static final int LONGEST_NAME = 200;

    private final Companies companies;
    private final Optional<Screener> screener;
    private final ShortlistStore store;
    private final TransactionOperations transaction;
    private final EventPublisher events;
    private final Clock clock;

    /** Without a screener, only what needs no figures or prices works. */
    ShortlistService(Companies companies, Optional<Screener> screener, ShortlistStore store,
            TransactionOperations transaction, EventPublisher events, Clock clock) {
        this.companies = companies;
        this.screener = screener;
        this.store = store;
        this.transaction = transaction;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public RuleSet addRuleSet(String name, ScreenRules rules) {
        RuleSet added = new RuleSet(UUID.randomUUID(), checked(name), given(rules, "rules"),
                now());
        store.insert(added);
        return added;
    }

    @Override
    public List<RuleSet> ruleSets(int limit) {
        return store.ruleSets(checked(limit));
    }

    @Override
    public ScreenResult screen(ScreenRules rules, LocalDate asOf) {
        given(rules, "rules");
        given(asOf, "a date");
        return screener().screen(companies.all(), rules, asOf);
    }

    @Override
    public SavedShortlist save(String name, ScreenRules rules, LocalDate asOf) {
        String checkedName = checked(name);
        SavedShortlist saved = new SavedShortlist(UUID.randomUUID(), checkedName, now(),
                screen(rules, asOf));
        transaction.executeWithoutResult(status -> {
            store.insert(saved);
            events.publish(savedEvent(saved.id()));
        });
        return saved;
    }

    @Override
    public List<ShortlistSummary> shortlists(int limit) {
        return store.summaries(checked(limit));
    }

    @Override
    public Optional<SavedShortlist> shortlist(UUID id) {
        return store.shortlist(given(id, "an id"));
    }

    @Override
    public Optional<CompanyScore> score(UUID companyId, LocalDate asOf) {
        given(companyId, "a company");
        given(asOf, "a date");
        CompanyScorer scorer = screener().scorer();
        return companies.company(companyId)
                .map(company -> scorer.assess(company, asOf).shown());
    }

    /** The ID only: outbox rows are kept for good, so the companies are read through the api. */
    private static NewEvent savedEvent(UUID shortlistId) {
        return new NewEvent("research.shortlist-saved", 1, shortlistId.toString(),
                "{\"shortlistId\":\"" + shortlistId + "\"}");
    }

    private Screener screener() {
        return screener.orElseThrow(ScreeningUnavailableException::new);
    }

    /** To the microsecond, which is all the database keeps. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static <T> T given(T value, String what) {
        if (value == null) {
            throw new InvalidScreenException("This needs " + what);
        }
        return value;
    }

    private static String checked(String name) {
        String stripped = given(name, "a name").strip();
        if (stripped.isEmpty() || stripped.length() > LONGEST_NAME) {
            throw new InvalidScreenException(
                    "A name has 1 to " + LONGEST_NAME + " characters");
        }
        return stripped;
    }

    private static int checked(int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new InvalidScreenException("The limit is from 1 to " + MAX_LIMIT);
        }
        return limit;
    }
}
