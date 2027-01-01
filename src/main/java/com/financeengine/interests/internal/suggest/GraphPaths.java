package com.financeengine.interests.internal.suggest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The paths as the graph has them. Without a bean of this type, the Java paths are used. */
public interface GraphPaths {

    /**
     * Empty when the graph cannot be relied on (off, unreachable, slow or behind). Failures are to be
     * caught by the implementation, so that the Java paths are used instead.
     */
    Optional<List<TopicPath>> paths(Set<String> interestedTopics);
}
