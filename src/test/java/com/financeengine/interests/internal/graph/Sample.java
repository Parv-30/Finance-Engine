package com.financeengine.interests.internal.graph;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Made-up companies and funds, what PostgreSQL would say and a clock that can be moved. */
class Sample extends Clock {

    static final TopicCatalogue CATALOGUE = TopicCatalogue.load();

    final List<TaggedItem> companies = new ArrayList<>(List.of(
            company("a", "Solar Co", "clean-energy"),
            company("b", "Grid Co", "power-and-energy", "telecom"),
            company("c", "Untagged Co")));
    final List<TaggedItem> funds = new ArrayList<>(List.of(fund("100", "Made Up Bank Fund", "banking")));
    Map<String, BigDecimal> strengths = Map.of("clean-energy", new BigDecimal("6"), "banking", new BigDecimal("2"));
    long revision = 1;
    private Instant now = Instant.parse("2027-01-01T06:00:00Z");

    GraphContent content() {
        return GraphContent.of(CATALOGUE, companies, funds, strengths);
    }

    GraphSync sync(GraphStore store) {
        return new GraphSync(store, () -> revision, this::content, this);
    }

    void pass(long seconds) {
        now = now.plusSeconds(seconds);
    }

    static TaggedItem company(String id, String name, String... topics) {
        return item(new ItemRef(ItemType.COMPANY, id), name, LinkSource.SEED_FILE, topics);
    }

    static TaggedItem fund(String code, String name, String... topics) {
        return item(new ItemRef(ItemType.FUND, code), name, LinkSource.FUND_NAME, topics);
    }

    private static TaggedItem item(ItemRef ref, String name, LinkSource source, String... topics) {
        return new TaggedItem(ref, name, Arrays.stream(topics)
                .map(topic -> new TopicTag(topic, new LinkBasis(source, "basis of " + topic)))
                .toList());
    }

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
}
