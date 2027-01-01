package com.financeengine.interests.internal.graph;

import com.financeengine.interests.internal.suggest.TopicPath;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Keeps what was written, and can be broken, edited or wiped. */
class MemoryGraphStore implements GraphStore {

    List<String> lines = new ArrayList<>();
    String hash;
    boolean broken;
    int writes;
    int reads;

    @Override
    public Optional<String> storedHash() {
        use();
        return Optional.ofNullable(hash);
    }

    @Override
    public List<String> lines() {
        use();
        reads++;
        return List.copyOf(lines);
    }

    @Override
    public void replace(GraphContent content, Instant at) {
        use();
        writes++;
        lines = new ArrayList<>(content.lines());
        hash = content.hash();
    }

    @Override
    public Optional<List<TopicPath>> paths(String expectedHash, Set<String> topics) {
        use();
        return expectedHash.equals(hash) ? Optional.of(List.of()) : Optional.empty();
    }

    @Override
    public void close() {
    }

    void wipe() {
        lines.clear();
        hash = null;
    }

    private void use() {
        if (broken) {
            throw new IllegalStateException("unreachable");
        }
    }
}
