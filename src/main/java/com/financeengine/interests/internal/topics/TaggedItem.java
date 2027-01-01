package com.financeengine.interests.internal.topics;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.TopicTag;
import java.util.List;

/** A company or fund with the topics it belongs to, in the order of the topic file. */
public record TaggedItem(ItemRef item, String name, List<TopicTag> tags) {

    public TaggedItem {
        tags = List.copyOf(tags);
    }
}
