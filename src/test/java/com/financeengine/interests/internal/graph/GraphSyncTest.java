package com.financeengine.interests.internal.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.interests.api.GraphState;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GraphSyncTest {

    private static final Set<String> TOPICS = Set.of("clean-energy");

    private final Sample sample = new Sample();
    private final MemoryGraphStore store = new MemoryGraphStore();
    private final GraphSync graph = sample.sync(store);

    private GraphState state() {
        return graph.status().state();
    }

    @Test
    void theFirstTickWritesTheGraph() {
        assertThat(state()).isEqualTo(GraphState.BEHIND);
        assertThat(graph.paths(TOPICS)).isEmpty();

        graph.tick();

        assertThat(store.writes).isEqualTo(1);
        assertThat(state()).isEqualTo(GraphState.IN_SYNC);
        assertThat(graph.status().lastSynced()).contains(sample.instant());
        assertThat(graph.paths(TOPICS)).isPresent();
    }

    @Test
    void aGraphThatAlreadyMatchesIsNotRewrittenAfterARestart() {
        graph.tick();

        GraphSync restarted = sample.sync(store);
        restarted.tick();

        assertThat(store.writes).isEqualTo(1);
        assertThat(restarted.status().state()).isEqualTo(GraphState.IN_SYNC);
    }

    @Test
    void nothingIsDoneWhileNothingChanges() {
        graph.tick();
        int reads = store.reads;

        sample.pass(5);
        graph.tick();

        assertThat(store.writes).isEqualTo(1);
        assertThat(store.reads).isEqualTo(reads);
    }

    @Test
    void behindUntilTheNewRevisionIsSynced() {
        graph.tick();
        sample.revision = 2;
        sample.strengths = Map.of("banking", BigDecimal.ONE);

        assertThat(state()).isEqualTo(GraphState.BEHIND);
        assertThat(graph.paths(TOPICS)).isEmpty();

        graph.tick();

        assertThat(store.writes).isEqualTo(2);
        assertThat(state()).isEqualTo(GraphState.IN_SYNC);
    }

    @Test
    void aNewRevisionWithTheSameContentWritesNothing() {
        graph.tick();
        sample.revision = 2;

        graph.tick();

        assertThat(store.writes).isEqualTo(1);
        assertThat(graph.paths(TOPICS)).isPresent();
    }

    @Test
    void anEditedGraphIsRewrittenByTheDriftCheck() {
        graph.tick();
        store.lines.remove(0);

        sample.pass(599);
        graph.tick();
        assertThat(store.writes).isEqualTo(1);

        sample.pass(1);
        graph.tick();

        assertThat(store.writes).isEqualTo(2);
        assertThat(store.lines).isEqualTo(sample.content().lines());
    }

    @Test
    void aWipedGraphIsNotReadAndIsRewrittenAtOnce() {
        graph.tick();
        store.wipe();

        assertThat(graph.paths(TOPICS)).isEmpty();
        graph.tick();

        assertThat(store.writes).isEqualTo(2);
        assertThat(graph.paths(TOPICS)).isPresent();
    }

    @Test
    void afterAFailureNothingIsTriedForThirtySeconds() {
        graph.tick();
        store.broken = true;
        assertThat(graph.paths(TOPICS)).isEmpty();
        store.broken = false;
        store.wipe();

        sample.pass(29);
        graph.tick();
        assertThat(graph.paths(TOPICS)).isEmpty();
        assertThat(state()).isEqualTo(GraphState.UNAVAILABLE);
        assertThat(store.writes).isEqualTo(1);

        sample.pass(1);
        graph.tick();

        // The graph may have been lost while it was away, so it is read back.
        assertThat(store.writes).isEqualTo(2);
        assertThat(state()).isEqualTo(GraphState.IN_SYNC);
    }

    @Test
    void aGraphThatIsNotThereAtStartupIsTriedAgain() {
        store.broken = true;
        graph.tick();
        assertThat(state()).isEqualTo(GraphState.UNAVAILABLE);
        assertThat(graph.status().lastSynced()).isEmpty();

        store.broken = false;
        sample.pass(30);
        graph.tick();

        assertThat(state()).isEqualTo(GraphState.IN_SYNC);
    }

    @Test
    void aFailureToReadPostgreSqlDoesNotStopTheLoopOrBlameTheGraph() {
        GraphSync failing = new GraphSync(store, () -> 1, () -> {
            throw new IllegalStateException("database down");
        }, sample);

        failing.tick();

        assertThat(failing.status().state()).isEqualTo(GraphState.BEHIND);
    }

    @Test
    void rebuildRewritesAGraphThatMatchesAndDoesNotWaitOutAFailure() {
        graph.tick();
        graph.rebuild();
        graph.tick();
        assertThat(store.writes).isEqualTo(2);

        store.broken = true;
        graph.rebuild();
        graph.tick();
        store.broken = false;
        graph.rebuild();
        graph.tick();

        assertThat(store.writes).isEqualTo(3);
    }
}
