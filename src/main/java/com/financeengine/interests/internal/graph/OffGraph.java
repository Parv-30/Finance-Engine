package com.financeengine.interests.internal.graph;

import com.financeengine.interests.api.GraphOffException;
import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.GraphStatus;
import com.financeengine.interests.internal.suggest.TopicPath;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The graph while it is switched off or has no password: nothing connects. */
class OffGraph implements SuggestionGraph {

    @Override
    public Optional<List<TopicPath>> paths(Set<String> interestedTopics) {
        return Optional.empty();
    }

    @Override
    public GraphStatus status() {
        return new GraphStatus(GraphState.OFF, Optional.empty());
    }

    @Override
    public void rebuild() {
        throw new GraphOffException("The graph is off");
    }
}
