package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.Signal;
import com.financeengine.interests.api.Suggestion;
import com.financeengine.interests.api.SuggestionList;
import com.financeengine.interests.api.SuggestionMethod;
import com.financeengine.interests.api.Suggestions;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.research.api.FundRankings;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class SuggestionService implements Suggestions {

    private static final Logger LOG = LoggerFactory.getLogger(SuggestionService.class);
    private static final int MAX_LIMIT = 20;
    private static final int PER_TOPIC = 3;
    private static final int SHOWN_PLACES = 3;

    private final Supplier<List<TaggedItem>> companies;
    private final Supplier<List<TaggedItem>> funds;
    private final TopicCatalogue catalogue;
    private final SuggestStore store;
    private final FundRankings rankings;
    private final Optional<GraphPaths> graph;
    private final Reasons reasons;

    SuggestionService(Supplier<List<TaggedItem>> companies, Supplier<List<TaggedItem>> funds,
            TopicCatalogue catalogue, SuggestStore store, FundRankings rankings, Optional<GraphPaths> graph) {
        this.companies = companies;
        this.funds = funds;
        this.catalogue = catalogue;
        this.store = store;
        this.rankings = rankings;
        this.graph = graph;
        this.reasons = new Reasons(catalogue);
    }

    private record Found(SuggestionMethod method, List<TopicPath> paths) {
    }

    @Override
    public SuggestionList top(ItemType type, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new InvalidInterestException("The limit is from 1 to " + MAX_LIMIT);
        }
        List<TaggedItem> allCompanies = companies.get();
        List<TaggedItem> allFunds = funds.get();
        List<TaggedItem> items = type == ItemType.COMPANY ? allCompanies : allFunds;
        int untagged = (int) allCompanies.stream().filter(company -> company.tags().isEmpty()).count();

        Map<String, BigDecimal> shares = shares(store.strengths());
        Found found = paths(items, shares.keySet());
        History history = new History(store.activities());
        List<Match> matches = matches(items, found.paths(), shares, history.setAside());

        boolean fundsLoaded = FundOrder.loaded(rankings);

        Comparator<Match> order = Comparator.comparing(Match::value, Comparator.reverseOrder());
        if (type == ItemType.FUND) {
            if (!fundsLoaded) {
                return new SuggestionList(found.method(), untagged, false, List.of());
            }
            Map<String, BigDecimal> scores = matches.isEmpty() ? Map.of() : FundOrder.scores(rankings);
            // Funds without a rank come after the ranked ones.
            order = order.thenComparing(match -> scores.get(match.item().item().id()),
                    Comparator.nullsLast(Comparator.reverseOrder()));
        }
        order = order.thenComparing(match -> match.item().name(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(match -> match.item().item().id());

        Map<ItemRef, Set<String>> topics = Stream.concat(allCompanies.stream(), allFunds.stream())
                .collect(Collectors.toMap(TaggedItem::item,
                        item -> item.tags().stream().map(TopicTag::topic).collect(Collectors.toSet())));
        Map<String, Map<Signal, Integer>> counts = new HashMap<>();
        List<Suggestion> suggestions = fewOfEachTopic(matches.stream().sorted(order).toList(), limit).stream()
                .map(match -> new Suggestion(match.item().item(), match.item().name(),
                        match.value().setScale(SHOWN_PLACES, RoundingMode.HALF_UP),
                        reasons.reason(match, counts.computeIfAbsent(match.best().viaTopic(),
                                topic -> history.counts(topic, topics))),
                        reasons.path(match)))
                .toList();
        return new SuggestionList(found.method(), untagged, fundsLoaded, suggestions);
    }

    /** Each topic of interest's strength out of all of them. */
    private Map<String, BigDecimal> shares(Map<String, BigDecimal> stored) {
        Map<String, BigDecimal> strengths = stored.entrySet().stream()
                .filter(entry -> catalogue.contains(entry.getKey()) && entry.getValue().signum() > 0)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        long gone = stored.keySet().stream().filter(topic -> !catalogue.contains(topic)).count();
        if (gone > 0) {
            LOG.warn("Ignored {} stored interests in topics no longer in the topic file", gone);
        }
        BigDecimal all = strengths.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return strengths.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                entry -> entry.getValue().divide(all, MathContext.DECIMAL128)));
    }

    private Found paths(List<TaggedItem> items, Set<String> interested) {
        return graph.flatMap(source -> source.paths(interested))
                .map(paths -> new Found(SuggestionMethod.GRAPH, paths))
                .orElseGet(() -> new Found(SuggestionMethod.SIMPLE,
                        new JavaPaths(items, catalogue).paths(interested)));
    }

    private static List<Match> matches(List<TaggedItem> items, List<TopicPath> paths,
            Map<String, BigDecimal> shares, Set<ItemRef> setAside) {
        Map<ItemRef, List<TopicPath>> byItem = paths.stream().collect(Collectors.groupingBy(TopicPath::item));
        return items.stream()
                .filter(item -> !setAside.contains(item.item()))
                .flatMap(item -> Match.of(item, byItem.getOrDefault(item.item(), List.of()), shares).stream())
                .toList();
    }

    /** An item counts against the topic of its own that its reason gives. */
    private static List<Match> fewOfEachTopic(List<Match> sorted, int limit) {
        Map<String, Integer> taken = new HashMap<>();
        List<Match> kept = new ArrayList<>();
        for (Match match : sorted) {
            if (kept.size() < limit && taken.merge(match.best().itemTopic(), 1, Integer::sum) <= PER_TOPIC) {
                kept.add(match);
            }
        }
        return kept;
    }
}
