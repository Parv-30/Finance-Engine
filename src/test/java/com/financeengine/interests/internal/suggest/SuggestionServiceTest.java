package com.financeengine.interests.internal.suggest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.PathKind;
import com.financeengine.interests.api.PathStep;
import com.financeengine.interests.api.Suggestion;
import com.financeengine.interests.api.SuggestionList;
import com.financeengine.interests.api.SuggestionMethod;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SuggestionServiceTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    private final List<TaggedItem> companies = new ArrayList<>();
    private final List<TaggedItem> funds = new ArrayList<>();
    private final Map<String, BigDecimal> strengths = new LinkedHashMap<>();
    private final List<ActivityRow> activities = new ArrayList<>();
    private final Map<Integer, String> fundScores = new LinkedHashMap<>();
    private RankingState rankingState = RankingState.READY;
    private GraphPaths graph;

    @Test
    void theWorkedExampleOfTheRfc() {
        strength("clean-energy", "6");
        strength("banking", "2");
        company("Solar Co", "clean-energy");
        company("Grid Co", "power-and-energy");
        company("Mixed Co", "banking", "technology");
        company("Untagged Co");
        company("Phone Co", "telecom");

        SuggestionList list = top(ItemType.COMPANY, 20);

        assertThat(list.method()).isEqualTo(SuggestionMethod.SIMPLE);
        assertThat(list.untaggedCompanies()).isEqualTo(1);
        assertThat(list.items()).extracting(Suggestion::name).containsExactly("Solar Co", "Grid Co", "Mixed Co");
        assertThat(list.items()).extracting(item -> item.match().toPlainString())
                .containsExactly("0.750", "0.375", "0.177");
    }

    @Test
    void aTopicCountsOnceByItsBestPath() {
        // Power and energy is related to Clean energy: its own share of 0.25 against half of 0.75.
        strength("clean-energy", "3");
        strength("power-and-energy", "1");
        company("Grid Co", "power-and-energy");
        company("Both Co", "clean-energy", "power-and-energy");

        SuggestionList list = top(ItemType.COMPANY, 20);

        // Both Co: (max(0.75, 0.125) + max(0.25, 0.375)) / sqrt(2) = 1.125 / sqrt(2)
        assertThat(list.items()).extracting(item -> item.match().toPlainString())
                .containsExactly("0.795", "0.375");
    }

    @Test
    void equalCompaniesAreOrderedByName() {
        strength("banking", "1");
        company("beta Bank", "banking");
        company("Alpha Bank", "banking");
        company("Gamma Bank", "banking");

        assertThat(names(ItemType.COMPANY, 20)).containsExactly("Alpha Bank", "beta Bank", "Gamma Bank");
    }

    @Test
    void equalFundsAreOrderedByPastReturnsThenName() {
        strength("technology", "1");
        fund(1, "D Tech Fund", "technology");
        fund(2, "C Tech Fund", "technology");
        fundScores.put(3, "90.00");
        fund(3, "B Tech Fund", "technology");
        fundScores.put(4, "40.00");
        fund(4, "A Tech Fund", "technology");

        assertThat(names(ItemType.FUND, 20)).containsExactly("B Tech Fund", "A Tech Fund", "C Tech Fund");
    }

    @Test
    void theMatchComesBeforePastReturns() {
        strength("technology", "3");
        strength("telecom", "1");
        fundScores.put(2, "99.00");
        fund(1, "Tech Fund", "technology");
        fund(2, "Telecom Fund", "telecom");

        assertThat(names(ItemType.FUND, 20)).containsExactly("Tech Fund", "Telecom Fund");
    }

    @Test
    void atMostThreeForEachTopicThenTheLimit() {
        strength("banking", "3");
        strength("telecom", "1");
        Stream.of("A", "B", "C", "D").forEach(name -> company(name + " Bank", "banking"));
        Stream.of("A", "B", "C", "D").forEach(name -> company(name + " Phone", "telecom"));

        assertThat(names(ItemType.COMPANY, 20))
                .containsExactly("A Bank", "B Bank", "C Bank", "A Phone", "B Phone", "C Phone");
        assertThat(names(ItemType.COMPANY, 2)).containsExactly("A Bank", "B Bank");
    }

    @Test
    void anItemCountsAgainstTheTopicOfItsBestPath() {
        strength("clean-energy", "1");
        Stream.of("A", "B", "C", "D").forEach(name -> company(name + " Solar", "clean-energy"));
        company("Grid Co", "power-and-energy");

        assertThat(names(ItemType.COMPANY, 20)).containsExactly("A Solar", "B Solar", "C Solar", "Grid Co");
    }

    @Test
    void theLimitIsFromOneToTwenty() {
        assertThatThrownBy(() -> top(ItemType.COMPANY, 0)).isInstanceOf(InvalidInterestException.class);
        assertThatThrownBy(() -> top(ItemType.COMPANY, 21)).isInstanceOf(InvalidInterestException.class);
    }

    @Test
    void savedAndDismissedItemsLeaveAndUndoingBringsThemBack() {
        strength("banking", "1");
        ItemRef saved = company("A Bank", "banking");
        ItemRef dismissed = company("B Bank", "banking");
        ItemRef unsaved = company("C Bank", "banking");
        ItemRef undismissed = company("D Bank", "banking");
        act("SAVED", saved);
        act("DISMISSED", dismissed);
        act("SAVED", unsaved);
        act("UNSAVED", unsaved);
        act("DISMISSED", undismissed);
        act("UNDISMISSED", undismissed);
        act("OPENED", saved);

        assertThat(names(ItemType.COMPANY, 20)).containsExactly("C Bank", "D Bank");
    }

    @Test
    void aSavedItemDoesNotUseUpOneOfTheThree() {
        strength("banking", "1");
        ItemRef saved = company("A Bank", "banking");
        Stream.of("B", "C", "D").forEach(name -> company(name + " Bank", "banking"));
        act("SAVED", saved);

        assertThat(names(ItemType.COMPANY, 20)).containsExactly("B Bank", "C Bank", "D Bank");
    }

    @Test
    void theReasonGivesThePathTheBasisAndTheCounts() {
        strength("clean-energy", "6");
        ItemRef solar = company("Solar Co", "clean-energy");
        ItemRef other = company("Other Co", "clean-energy");
        ItemRef grid = company("Grid Co", "power-and-energy");
        act("HINT", null, "banking", NOW.minusSeconds(60), null);
        act("HINT", null, "clean-energy", NOW, null);
        act("OPENED", solar);
        act("OPENED", grid);
        act("OPENED", solar, NOW.plusSeconds(86400));
        act("OPENED", other);
        act("SAVED", other);
        UUID event = UUID.randomUUID();
        act("SHORTLISTED", solar, null, NOW, event);
        act("SHORTLISTED", other, null, NOW, event);

        List<Suggestion> items = top(ItemType.COMPANY, 20).items();

        String counts = "(from your hint, 3 opens, 1 save, 1 shortlist)";
        assertThat(items.getFirst().reason()).isEqualTo("Matches your interest in Clean energy " + counts
                + ". This company is tagged: page 12 of the report.");
        assertThat(items.getFirst().path()).containsExactly(
                new PathStep(PathKind.INTEREST, "Clean energy"), new PathStep(PathKind.ITEM, "Solar Co"));
        assertThat(items.get(1).reason()).isEqualTo("Matches your interest in Clean energy " + counts
                + ". Power and energy is related to it. This company is tagged: page 12 of the report.");
        assertThat(items.get(1).path()).containsExactly(new PathStep(PathKind.INTEREST, "Clean energy"),
                new PathStep(PathKind.RELATED, "Power and energy"), new PathStep(PathKind.ITEM, "Grid Co"));
    }

    @Test
    void aHintReplacedByALaterOneIsNotCounted() {
        strength("banking", "1");
        company("A Bank", "banking");
        act("HINT", null, "banking", NOW.minusSeconds(60), null);
        act("HINT", null, "telecom", NOW, null);

        assertThat(top(ItemType.COMPANY, 20).items().getFirst().reason())
                .isEqualTo("Matches your interest in Banking. This company is tagged: page 12 of the report.");
    }

    @Test
    void theReasonSaysWhereAnyOtherLinkComesFrom() {
        strength("banking", "1");
        ItemRef dismissed = company("Gone Bank", "banking");
        act("DISMISSED", dismissed);
        companies.add(item(ItemType.COMPANY, "a", "Own Co", new TopicTag("banking",
                new LinkBasis(LinkSource.OWNER, ""))));
        funds.add(item(ItemType.FUND, "1", "Bank Index Fund", new TopicTag("banking",
                new LinkBasis(LinkSource.FUND_NAME, "Bank Index"))));
        funds.add(item(ItemType.FUND, "2", "Some Fund", new TopicTag("banking",
                new LinkBasis(LinkSource.FUND_CATEGORY, "Equity Scheme - Sectoral"))));

        String start = "Matches your interest in Banking (from 1 \"not for me\"). ";
        assertThat(top(ItemType.COMPANY, 20).items().getFirst().reason())
                .isEqualTo(start + "This company is tagged by you.");
        assertThat(top(ItemType.FUND, 20).items()).extracting(Suggestion::reason).containsExactly(
                start + "This fund is linked because its name mentions \"Bank Index\".",
                start + "This fund is linked because its category is Equity Scheme - Sectoral.");
    }

    @Test
    void withoutAnInterestThereIsNoList() {
        company("A Bank", "banking");
        company("Untagged Co");
        strength("banking", "0");
        strength("a-topic-since-removed", "5");

        SuggestionList list = top(ItemType.COMPANY, 20);

        assertThat(list.items()).isEmpty();
        assertThat(list.untaggedCompanies()).isEqualTo(1);
    }

    @Test
    void aRemovedTopicTakesNoShare() {
        strength("banking", "1");
        strength("a-topic-since-removed", "3");
        company("A Bank", "banking");

        assertThat(top(ItemType.COMPANY, 20).items().getFirst().match()).isEqualByComparingTo("1");
    }

    @Test
    void noFundsAreListedUntilTheirHistoryIsLoaded() {
        strength("banking", "1");
        company("A Bank", "banking");
        fund(1, "Bank Index Fund", "banking");
        rankingState = RankingState.HISTORY_NOT_LOADED;

        assertThat(top(ItemType.FUND, 20).items()).isEmpty();
        assertThat(top(ItemType.FUND, 20).fundsLoaded()).isFalse();
        assertThat(names(ItemType.COMPANY, 20)).containsExactly("A Bank");
        assertThat(top(ItemType.COMPANY, 20).fundsLoaded()).isFalse();
    }

    @Test
    void whetherFundsAreLoadedIsSaidEvenWhenNoFundMatches() {
        assertThat(top(ItemType.FUND, 20).fundsLoaded()).isTrue();

        rankingState = RankingState.HISTORY_NOT_LOADED;

        assertThat(top(ItemType.FUND, 20).fundsLoaded()).isFalse();
    }

    @Test
    void theGraphsPathsAreUsedWhenItGivesThem() {
        strength("banking", "1");
        ItemRef bank = company("A Bank", "banking");
        company("B Bank", "banking");
        LinkBasis basis = new LinkBasis(LinkSource.OWNER, "");
        // The other paths are stale: an item or a tag that PostgreSQL no longer has.
        graph = topics -> Optional.of(List.of(
                new TopicPath(bank, "banking", "banking", basis),
                new TopicPath(bank, "telecom", "banking", basis),
                new TopicPath(new ItemRef(ItemType.COMPANY, "gone"), "banking", "banking", basis)));

        SuggestionList list = top(ItemType.COMPANY, 20);

        assertThat(list.method()).isEqualTo(SuggestionMethod.GRAPH);
        assertThat(list.items()).extracting(Suggestion::name).containsExactly("A Bank");

        graph = topics -> Optional.empty();
        assertThat(top(ItemType.COMPANY, 20).method()).isEqualTo(SuggestionMethod.SIMPLE);
        assertThat(names(ItemType.COMPANY, 20)).containsExactly("A Bank", "B Bank");
    }

    private List<String> names(ItemType type, int limit) {
        return top(type, limit).items().stream().map(Suggestion::name).toList();
    }

    private SuggestionList top(ItemType type, int limit) {
        SuggestStore store = new SuggestStore() {
            @Override
            public Map<String, BigDecimal> strengths() {
                return strengths;
            }

            @Override
            public List<ActivityRow> activities() {
                return activities;
            }
        };
        return new SuggestionService(() -> companies, () -> funds, TopicCatalogue.load(), store, rankings(),
                Optional.ofNullable(graph)).top(type, limit);
    }

    /** One category holding the scored funds. */
    private FundRankings rankings() {
        return (group, category, limit) -> {
            List<RankedFund> ranked = group != FundGroup.EQUITY ? List.of() : fundScores.entrySet().stream()
                    .map(score -> new RankedFund(1, score.getKey(), "", "Sectoral", 1, 1,
                            new BigDecimal(score.getValue()), null, null, null, null, null, null, null, null))
                    .toList();
            return new Ranking(rankingState, null, group == FundGroup.EQUITY ? List.of("Sectoral") : List.of(),
                    Map.of(), 0, ranked);
        };
    }

    private void strength(String topic, String strength) {
        strengths.put(topic, new BigDecimal(strength));
    }

    private ItemRef company(String name, String... topics) {
        return add(companies, item(ItemType.COMPANY, "id of " + name, name, tags(topics)));
    }

    private ItemRef fund(int code, String name, String... topics) {
        return add(funds, item(ItemType.FUND, Integer.toString(code), name, tags(topics)));
    }

    private static ItemRef add(List<TaggedItem> items, TaggedItem item) {
        items.add(item);
        return item.item();
    }

    private static TopicTag[] tags(String... topics) {
        return Stream.of(topics)
                .map(topic -> new TopicTag(topic, new LinkBasis(LinkSource.SEED_FILE, "page 12 of the report")))
                .toArray(TopicTag[]::new);
    }

    private static TaggedItem item(ItemType type, String id, String name, TopicTag... tags) {
        return new TaggedItem(new ItemRef(type, id), name, List.of(tags));
    }

    private void act(String kind, ItemRef item) {
        act(kind, item, NOW);
    }

    private void act(String kind, ItemRef item, Instant at) {
        act(kind, item, null, at, null);
    }

    private void act(String kind, ItemRef item, String topic, Instant at, UUID event) {
        activities.add(new ActivityRow(kind, item, topic, at, event));
    }
}
