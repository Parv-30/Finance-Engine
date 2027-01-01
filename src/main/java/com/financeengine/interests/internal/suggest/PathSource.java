package com.financeengine.interests.internal.suggest;

import java.util.List;
import java.util.Set;

/** The paths from the topics of interest to items: direct, or through one related topic. */
public interface PathSource {

    List<TopicPath> paths(Set<String> interestedTopics);
}
