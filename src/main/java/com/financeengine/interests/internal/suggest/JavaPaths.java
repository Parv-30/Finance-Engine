package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** The paths found in memory, used when there is no graph. */
public class JavaPaths implements PathSource {

    private final List<TaggedItem> items;
    private final TopicCatalogue catalogue;

    public JavaPaths(List<TaggedItem> items, TopicCatalogue catalogue) {
        this.items = items;
        this.catalogue = catalogue;
    }

    @Override
    public List<TopicPath> paths(Set<String> interestedTopics) {
        return items.stream()
                .flatMap(item -> item.tags().stream().flatMap(tag ->
                        Stream.concat(Stream.of(tag.topic()), catalogue.related(tag.topic()).stream())
                                .filter(interestedTopics::contains)
                                .map(via -> new TopicPath(item.item(), tag.topic(), via, tag.basis()))))
                .toList();
    }
}
