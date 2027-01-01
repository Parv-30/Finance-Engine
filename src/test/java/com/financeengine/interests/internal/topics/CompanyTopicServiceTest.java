package com.financeengine.interests.internal.topics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemNotFoundException;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

class CompanyTopicServiceTest {

    private static final UUID ID = UUID.randomUUID();
    private static final Company COMPANY = new Company(ID, "Made Up Ltd", Industry.GENERAL,
            ListingStatus.LISTED, List.of("INE000000009", "INE000000001"));

    private final Map<UUID, Map<String, TagChange>> stored = new HashMap<>();
    private final List<NewEvent> events = new ArrayList<>();
    private final CompanyTopicService service = new CompanyTopicService(companies(), TopicCatalogue.load(),
            Map.of("INE000000001", List.of(seed("banking"), seed("telecom"))), store(),
            events::add, TransactionOperations.withoutTransaction());

    @Test
    void theSeedFileTagsACompanyByAnyOfItsIsins() {
        assertThat(service.tags(ID)).containsExactly(seed("banking"), seed("telecom"));
    }

    @Test
    void theOwnersTopicsReplaceTheTags() {
        service.replace(ID, List.of("telecom", "defence", "defence"));

        assertThat(service.tags(ID)).containsExactly(owner("defence"), seed("telecom"));
        assertThat(stored.get(ID)).containsOnly(
                Map.entry("banking", TagChange.REMOVED), Map.entry("defence", TagChange.ADDED));
    }

    @Test
    void restoringTheSeedTopicsLeavesNoOverride() {
        service.replace(ID, List.of());
        assertThat(service.tags(ID)).isEmpty();

        service.replace(ID, List.of("banking", "telecom"));

        assertThat(service.tags(ID)).containsExactly(seed("banking"), seed("telecom"));
        assertThat(stored.get(ID)).isEmpty();
    }

    @Test
    void aStoredTagOfATopicNoLongerInTheFileIsIgnored() {
        stored.put(ID, Map.of("gone", TagChange.ADDED));

        assertThat(service.tags(ID)).containsExactly(seed("banking"), seed("telecom"));
    }

    @Test
    void aChangeIsAnnouncedWithoutSayingWhatChanged() {
        service.replace(ID, List.of("defence"));

        assertThat(events).containsExactly(new NewEvent("interests.changed", 1, "owner", "{}"));
    }

    @Test
    void anUnknownTopicOrCompanyChangesNothing() {
        assertThatThrownBy(() -> service.replace(ID, List.of("nonsense"))).isInstanceOf(InvalidInterestException.class);
        assertThatThrownBy(() -> service.replace(ID, Arrays.asList((String) null)))
                .isInstanceOf(InvalidInterestException.class);
        assertThatThrownBy(() -> service.replace(ID, null)).isInstanceOf(InvalidInterestException.class);
        assertThatThrownBy(() -> service.replace(UUID.randomUUID(), List.of())).isInstanceOf(ItemNotFoundException.class);
        assertThatThrownBy(() -> service.tags(UUID.randomUUID())).isInstanceOf(ItemNotFoundException.class);
        assertThat(stored).isEmpty();
        assertThat(events).isEmpty();
    }

    private static TopicTag seed(String topic) {
        return new TopicTag(topic, new LinkBasis(LinkSource.SEED_FILE, "page 1"));
    }

    private static TopicTag owner(String topic) {
        return new TopicTag(topic, new LinkBasis(LinkSource.OWNER, ""));
    }

    private static Companies companies() {
        return new Companies() {
            @Override
            public List<Company> all() {
                return List.of(COMPANY);
            }

            @Override
            public Optional<Company> company(UUID id) {
                return id.equals(ID) ? Optional.of(COMPANY) : Optional.empty();
            }
        };
    }

    private CompanyTagStore store() {
        return new CompanyTagStore() {
            @Override
            public Map<UUID, Map<String, TagChange>> all() {
                return Map.copyOf(stored);
            }

            @Override
            public Map<String, TagChange> of(UUID companyId) {
                return stored.getOrDefault(companyId, Map.of());
            }

            @Override
            public void replace(UUID companyId, Map<String, TagChange> changes) {
                stored.put(companyId, changes);
            }
        };
    }
}
