package com.financeengine.interests.internal.suggest;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JavaPathsTest {

    private static final LinkBasis BASIS = new LinkBasis(LinkSource.OWNER, "");
    private static final ItemRef ITEM = new ItemRef(ItemType.COMPANY, "a");

    private final PathSource paths = new JavaPaths(List.of(new TaggedItem(ITEM, "A", List.of(
            new TopicTag("power-and-energy", BASIS), new TopicTag("telecom", BASIS)))), TopicCatalogue.load());

    @Test
    void aPathIsDirectOrThroughOneRelatedTopic() {
        assertThat(paths.paths(Set.of("power-and-energy", "clean-energy", "electric-vehicles"))).containsExactlyInAnyOrder(
                new TopicPath(ITEM, "power-and-energy", "power-and-energy", BASIS),
                new TopicPath(ITEM, "power-and-energy", "clean-energy", BASIS));
    }

    @Test
    void thereIsNoLongerPath() {
        // Electric vehicles is two steps from Power and energy.
        assertThat(paths.paths(Set.of("electric-vehicles", "banking"))).isEmpty();
    }
}
