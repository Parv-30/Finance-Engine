package com.financeengine.interests.internal.graph;

import com.financeengine.interests.internal.suggest.TopicPath;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The graph database. Every method throws when it cannot be reached or is too slow. */
interface GraphStore extends AutoCloseable {

    /** The hash written with the content; empty if there is no graph. */
    Optional<String> storedHash();

    /** The graph as it is, in the form of {@link GraphContent#lines}. */
    List<String> lines();

    /** Deletes everything and writes the content, in one transaction. */
    void replace(GraphContent content, Instant at);

    /** Empty unless the graph still holds the content of this hash. */
    Optional<List<TopicPath>> paths(String expectedHash, Set<String> topics);

    @Override
    void close();
}
