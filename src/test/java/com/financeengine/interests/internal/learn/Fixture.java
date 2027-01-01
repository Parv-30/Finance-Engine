package com.financeengine.interests.internal.learn;

import static org.mockito.Mockito.mock;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.interests.internal.topics.HintMatcher;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.ListedFund;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.Shortlists;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.mockito.Mockito;
import org.springframework.transaction.support.TransactionOperations;

/** Made-up companies and a fund, an activity log in memory and a clock that can be moved. */
class Fixture {

    final UUID solar = UUID.randomUUID();
    final UUID bank = UUID.randomUUID();
    final UUID untagged = UUID.randomUUID();
    final ItemRef solarRef = company(solar);
    final ItemRef bankRef = company(bank);
    final ItemRef untaggedRef = company(untagged);
    final ItemRef fundRef = new ItemRef(ItemType.FUND, "100");

    final MemoryActivityStore store = new MemoryActivityStore();
    final List<NewEvent> events = new ArrayList<>();
    final Map<UUID, List<String>> companyTags = new java.util.HashMap<>(Map.of(
            solar, List.of("clean-energy"), bank, List.of("banking", "technology"), untagged, List.of()));
    Instant now = Instant.parse("2027-01-01T06:00:00Z");

    final Companies companies = mock(Companies.class);
    final FundCatalogue funds = mock(FundCatalogue.class);
    final HintMatcher matcher = mock(HintMatcher.class);
    final Shortlists shortlists = mock(Shortlists.class);
    final TopicCatalogue catalogue = TopicCatalogue.load();
    final Clock clock = new Clock() {
        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    };

    final Strengths strengths = new Strengths(store, this::tagged, catalogue, clock, 45);
    final InterestService service = new InterestService(store, strengths, matcher, catalogue, companies, funds,
            events::add, TransactionOperations.withoutTransaction(), clock, Optional::empty);
    final LearnHandler learn = new LearnHandler(store, strengths, TransactionOperations.withoutTransaction(), clock);
    final ShortlistedHandler shortlisted = new ShortlistedHandler(store, shortlists, events::add,
            TransactionOperations.withoutTransaction());

    Fixture() {
        for (UUID id : List.of(solar, bank, untagged)) {
            Mockito.when(companies.company(id)).thenReturn(Optional.of(new Company(id, "Company " + id,
                    Industry.GENERAL, ListingStatus.LISTED, List.of())));
        }
        Mockito.when(funds.directGrowthFunds()).thenReturn(List.of(new ListedFund(100, "Made Up Bank Fund", null)));
    }

    void passDays(int days) {
        now = now.plusSeconds(86_400L * days);
    }

    UUID saveShortlist(UUID... passed) {
        UUID id = UUID.randomUUID();
        List<ScreenEntry> entries = Arrays.stream(passed)
                .map(company -> new ScreenEntry(company, "x", List.of(), null))
                .toList();
        Mockito.when(shortlists.shortlist(id)).thenReturn(Optional.of(new SavedShortlist(id, "mine", now,
                new ScreenResult(LocalDate.of(2027, 1, 1), "1", null, entries, List.of(), List.of()))));
        return id;
    }

    private static ItemRef company(UUID id) {
        return new ItemRef(ItemType.COMPANY, id.toString());
    }

    private List<TaggedItem> tagged() {
        return Stream.concat(
                        companyTags.entrySet().stream().map(entry -> item(company(entry.getKey()), entry.getValue())),
                        Stream.of(item(fundRef, List.of("banking"))))
                .toList();
    }

    private static TaggedItem item(ItemRef ref, List<String> topics) {
        return new TaggedItem(ref, "x", topics.stream()
                .map(topic -> new TopicTag(topic, new LinkBasis(LinkSource.OWNER, "")))
                .toList());
    }
}
