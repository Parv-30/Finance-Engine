package com.financeengine.interests.internal.graph;

import com.financeengine.interests.api.GraphAdmin;
import com.financeengine.interests.internal.learn.GraphStatusSource;
import com.financeengine.interests.internal.suggest.GraphPaths;

/** What the rest of the module sees of the graph, whether it is on or off. */
interface SuggestionGraph extends GraphPaths, GraphStatusSource, GraphAdmin {
}
