package com.financeengine.interests.internal.topics;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.interests.api.CompanyTopics;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemNotFoundException;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.Topic;
import com.financeengine.interests.api.TopicTag;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionOperations;

/** The seed tags as the owner has changed them. */
class CompanyTopicService implements CompanyTopics {

    private static final Logger LOG = LoggerFactory.getLogger(CompanyTopicService.class);
    private static final LinkBasis BY_OWNER = new LinkBasis(LinkSource.OWNER, "");
    /** Says only that something changed: outbox rows are never deleted. */
    private static final NewEvent CHANGED = new NewEvent("interests.changed", 1, "owner", "{}");

    private final Companies companies;
    private final TopicCatalogue catalogue;
    private final Map<String, List<TopicTag>> seed;
    private final CompanyTagStore store;
    private final EventPublisher events;
    private final TransactionOperations transaction;

    CompanyTopicService(Companies companies, TopicCatalogue catalogue, Map<String, List<TopicTag>> seed,
            CompanyTagStore store, EventPublisher events, TransactionOperations transaction) {
        this.companies = companies;
        this.catalogue = catalogue;
        this.seed = seed;
        this.store = store;
        this.events = events;
        this.transaction = transaction;
    }

    @Override
    public List<TopicTag> tags(UUID companyId) {
        Company company = company(companyId);
        return tags(company, store.of(companyId));
    }

    @Override
    public void replace(UUID companyId, List<String> topics) {
        if (topics == null || !topics.stream().allMatch(catalogue::contains)) {
            throw new InvalidInterestException("A topic is unknown");
        }
        Map<String, TagChange> changes = changes(seedTags(company(companyId)).keySet(), Set.copyOf(topics));
        transaction.executeWithoutResult(status -> {
            store.replace(companyId, changes);
            events.publish(CHANGED);
        });
    }

    /** Every company, by name, with its tags; those without one too. */
    Map<Company, List<TopicTag>> all() {
        Map<UUID, Map<String, TagChange>> changes = store.all();
        Map<Company, List<TopicTag>> all = new LinkedHashMap<>();
        companies.all().forEach(company ->
                all.put(company, tags(company, changes.getOrDefault(company.id(), Map.of()))));
        return all;
    }

    private List<TopicTag> tags(Company company, Map<String, TagChange> changes) {
        Map<String, LinkBasis> bases = seedTags(company);
        changes.forEach((topic, change) -> {
            if (change == TagChange.REMOVED) {
                bases.remove(topic);
            } else {
                bases.putIfAbsent(topic, BY_OWNER);
            }
        });
        long gone = changes.keySet().stream().filter(topic -> !catalogue.contains(topic)).count();
        if (gone > 0) {
            LOG.warn("Ignored {} stored company tags of topics no longer in the topic file", gone);
        }
        return catalogue.topics().stream()
                .map(Topic::slug)
                .filter(bases::containsKey)
                .map(topic -> new TopicTag(topic, bases.get(topic)))
                .toList();
    }

    /** A new map, so the caller may change it. */
    private Map<String, LinkBasis> seedTags(Company company) {
        Map<String, LinkBasis> bases = new HashMap<>();
        company.isins().forEach(isin -> seed.getOrDefault(isin, List.of())
                .forEach(tag -> bases.putIfAbsent(tag.topic(), tag.basis())));
        return bases;
    }

    private static Map<String, TagChange> changes(Set<String> seeded, Set<String> wanted) {
        Map<String, TagChange> changes = wanted.stream()
                .filter(topic -> !seeded.contains(topic))
                .collect(Collectors.toMap(topic -> topic, topic -> TagChange.ADDED));
        seeded.stream()
                .filter(topic -> !wanted.contains(topic))
                .forEach(topic -> changes.put(topic, TagChange.REMOVED));
        return changes;
    }

    private Company company(UUID id) {
        return companies.company(id).orElseThrow(() -> new ItemNotFoundException("There is no such company"));
    }
}
