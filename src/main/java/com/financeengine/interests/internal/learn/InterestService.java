package com.financeengine.interests.internal.learn;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.interests.api.ActivityKind;
import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.GraphStatus;
import com.financeengine.interests.api.HintMatch;
import com.financeengine.interests.api.InterestItem;
import com.financeengine.interests.api.InterestProfile;
import com.financeengine.interests.api.Interests;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemNotFoundException;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LearnedTopic;
import com.financeengine.interests.internal.activity.Activity;
import com.financeengine.interests.internal.activity.ActivityStore;
import com.financeengine.interests.internal.activity.Toggles;
import com.financeengine.interests.internal.topics.HintMatcher;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.ListedFund;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.transaction.support.TransactionOperations;

/**
 * What the owner tells and does. Each change is written with its {@code interests.changed} event;
 * the strengths are brought up to date by {@link LearnHandler}.
 */
class InterestService implements Interests {

    private static final int MAX_HINT_TOPICS = 5;

    private final ActivityStore store;
    private final Strengths strengths;
    private final HintMatcher matcher;
    private final TopicCatalogue catalogue;
    private final Companies companies;
    private final FundCatalogue funds;
    private final EventPublisher events;
    private final TransactionOperations transaction;
    private final Clock clock;
    private final Supplier<Optional<GraphStatusSource>> graph;

    InterestService(ActivityStore store, Strengths strengths, HintMatcher matcher, TopicCatalogue catalogue,
            Companies companies, FundCatalogue funds, EventPublisher events, TransactionOperations transaction,
            Clock clock, Supplier<Optional<GraphStatusSource>> graph) {
        this.store = store;
        this.strengths = strengths;
        this.matcher = matcher;
        this.catalogue = catalogue;
        this.companies = companies;
        this.funds = funds;
        this.events = events;
        this.transaction = transaction;
        this.clock = clock;
        this.graph = graph;
    }

    @Override
    public InterestProfile profile() {
        List<Activity> log = store.all();
        Map<Integer, String> fundNames = fundNames();
        return new InterestProfile(catalogue.topics(), learned(),
                items(Toggles.standing(log, Activity.Kind.SAVED, Activity.Kind.UNSAVED).keySet(), fundNames),
                items(Toggles.standing(log, Activity.Kind.DISMISSED, Activity.Kind.UNDISMISSED).keySet(),
                        fundNames),
                graph.get()
                        .map(GraphStatusSource::status)
                        .orElseGet(() -> new GraphStatus(GraphState.OFF, Optional.empty())));
    }

    @Override
    public HintMatch match(String text, boolean useModel) {
        return matcher.match(text, useModel);
    }

    @Override
    public void setHint(List<String> topics) {
        if (topics == null || !topics.stream().allMatch(catalogue::contains)) {
            throw new InvalidInterestException("A topic is unknown");
        }
        List<String> chosen = topics.stream().distinct().toList();
        if (chosen.isEmpty() || chosen.size() > MAX_HINT_TOPICS) {
            throw new InvalidInterestException("A hint has 1 to " + MAX_HINT_TOPICS + " topics");
        }
        transaction.executeWithoutResult(status -> {
            store.lock();
            Instant now = now();
            store.removeHints();
            chosen.forEach(topic -> store.add(Activity.hint(topic, now, Learning.day(now))));
            events.publish(Learning.CHANGED);
        });
    }

    @Override
    public void record(ActivityKind kind, ItemRef item) {
        if (kind == null || item == null || item.type() == null) {
            throw new InvalidInterestException("An activity has a kind and an item");
        }
        ItemRef known = known(item);
        transaction.executeWithoutResult(status -> {
            store.lock();
            if (!changesNothing(kind, known)) {
                Instant now = now();
                Activity.Kind stored = Activity.Kind.valueOf(kind.name());
                if (store.add(Activity.of(stored, known, now, Learning.day(now)))) {
                    events.publish(Learning.CHANGED);
                }
            }
        });
    }

    @Override
    public void reset() {
        transaction.executeWithoutResult(status -> {
            store.lock();
            store.erase(now());
        });
    }

    /** Saving what is saved, or undoing what was not done. A repeated open is the store's to refuse. */
    private boolean changesNothing(ActivityKind kind, ItemRef item) {
        return switch (kind) {
            case OPENED -> false;
            case SAVED -> isSaved(item);
            case UNSAVED -> !isSaved(item);
            case DISMISSED -> isDismissed(item);
            case UNDISMISSED -> !isDismissed(item);
        };
    }

    private boolean isSaved(ItemRef item) {
        return Toggles.standing(store.all(), Activity.Kind.SAVED, Activity.Kind.UNSAVED).containsKey(item);
    }

    private boolean isDismissed(ItemRef item) {
        return Toggles.standing(store.all(), Activity.Kind.DISMISSED, Activity.Kind.UNDISMISSED).containsKey(item);
    }

    private List<LearnedTopic> learned() {
        Map<String, Strengths.Learned> learned = strengths.now();
        BigDecimal total = learned.values().stream()
                .map(Strengths.Learned::strength)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return learned.entrySet().stream()
                .map(entry -> new LearnedTopic(entry.getKey(), entry.getValue().strength(),
                        entry.getValue().strength().divide(total, MathContext.DECIMAL128)
                                .setScale(Strengths.SCALE, RoundingMode.HALF_UP),
                        entry.getValue().counts()))
                .sorted(Comparator.comparing(LearnedTopic::strength).reversed()
                        .thenComparing(LearnedTopic::topic))
                .toList();
    }

    /** The item with its ID written the one way; the message does not say which was asked for. */
    private ItemRef known(ItemRef item) {
        Optional<String> id = item.type() == ItemType.COMPANY ? companyId(item.id()) : schemeCode(item.id());
        return new ItemRef(item.type(), id.orElseThrow(() -> new ItemNotFoundException(
                "There is no such company or fund")));
    }

    private Optional<String> companyId(String id) {
        try {
            return companies.company(UUID.fromString(String.valueOf(id))).map(company -> company.id().toString());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private Optional<String> schemeCode(String id) {
        try {
            int code = Integer.parseInt(String.valueOf(id));
            return Optional.of(Integer.toString(code)).filter(text -> fundNames().containsKey(code));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** One that is no longer there is left out. */
    private List<InterestItem> items(Collection<ItemRef> items, Map<Integer, String> fundNames) {
        return items.stream()
                .flatMap(item -> name(item, fundNames).map(name -> new InterestItem(item, name)).stream())
                .toList();
    }

    private Optional<String> name(ItemRef item, Map<Integer, String> fundNames) {
        return item.type() == ItemType.COMPANY
                ? companies.company(UUID.fromString(item.id())).map(Company::name)
                : Optional.ofNullable(fundNames.get(Integer.valueOf(item.id())));
    }

    private Map<Integer, String> fundNames() {
        return funds.directGrowthFunds().stream()
                .collect(Collectors.toMap(ListedFund::schemeCode, ListedFund::name));
    }

    /** To the microsecond, which is all the database keeps. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
