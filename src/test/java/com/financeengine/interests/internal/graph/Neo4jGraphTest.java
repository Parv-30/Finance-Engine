package com.financeengine.interests.internal.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.Topic;
import com.financeengine.interests.internal.suggest.JavaPaths;
import com.financeengine.interests.internal.suggest.TopicPath;
import com.financeengine.interests.internal.topics.TaggedItem;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Session;

/** Wipes the database it is pointed at, so it runs only when asked to twice. */
@EnabledIfEnvironmentVariable(named = "NEO4J_TEST_URI", matches = ".+")
@EnabledIfSystemProperty(named = "neo4j.test.wipe", matches = "true")
class Neo4jGraphTest {

    private final String uri = System.getenv("NEO4J_TEST_URI");
    private final String password = System.getenv("NEO4J_PASSWORD");
    private final Sample sample = new Sample();
    private Driver driver;
    private Neo4jGraphStore store;
    private GraphSync graph;

    @BeforeEach
    void emptyDatabase() {
        driver = GraphDatabase.driver(uri, AuthTokens.basic("neo4j", password));
        run("MATCH (n) DETACH DELETE n");
        store = Neo4jGraphStore.connect(uri, password);
        graph = sample.sync(store);
    }

    @AfterEach
    void close() {
        graph.close();
        driver.close();
    }

    private void run(String cypher) {
        try (Session session = driver.session()) {
            session.run(cypher).consume();
        }
    }

    private Set<String> allTopics() {
        return Sample.CATALOGUE.topics().stream().map(Topic::slug).collect(Collectors.toSet());
    }

    private List<TopicPath> javaPaths(Set<String> topics) {
        List<TaggedItem> items = new ArrayList<>(sample.companies);
        items.addAll(sample.funds);
        return new JavaPaths(items, Sample.CATALOGUE).paths(topics);
    }

    private void assertSameAsJava(Set<String> topics) {
        assertThat(graph.paths(topics)).hasValueSatisfying(
                paths -> assertThat(paths).containsExactlyInAnyOrderElementsOf(javaPaths(topics)));
    }

    @Test
    void whatIsWrittenReadsBackTheSame() {
        graph.tick();

        assertThat(store.lines()).isEqualTo(sample.content().lines());
        assertThat(store.storedHash()).contains(sample.content().hash());
        assertThat(graph.status().state()).isEqualTo(GraphState.IN_SYNC);
    }

    @Test
    void directAndRelatedPathsAreThoseOfJava() {
        graph.tick();

        for (Set<String> topics : List.of(Set.of("clean-energy"), Set.of("power-and-energy", "clean-energy"),
                Set.of("electric-vehicles", "banking"), Set.<String>of(), allTopics())) {
            assertSameAsJava(topics);
        }
        assertThat(graph.paths(Set.of("clean-energy")).orElseThrow()).hasSize(2);
    }

    @Test
    void pathsAreThoseOfJavaOnGeneratedGraphs() {
        Random random = new Random(1);
        List<String> topics = new ArrayList<>(allTopics());
        Collections.sort(topics);
        for (int round = 0; round < 25; round++) {
            sample.companies.clear();
            sample.funds.clear();
            for (int item = 0; item < 40; item++) {
                Collections.shuffle(topics, random);
                String[] tags = topics.subList(0, random.nextInt(4)).toArray(String[]::new);
                if (item % 2 == 0) {
                    sample.companies.add(Sample.company("c" + item, "Company " + item, tags));
                } else if (tags.length > 0) {
                    sample.funds.add(Sample.fund("" + item, "Fund " + item, tags));
                }
            }
            sample.revision++;
            graph.tick();
            Collections.shuffle(topics, random);

            assertSameAsJava(Set.copyOf(topics.subList(0, 1 + random.nextInt(5))));
        }
    }

    @Test
    void anyEditIsFoundByTheDriftCheck() {
        graph.tick();
        for (String edit : List.of("MATCH (c:Company {id: 'a'}) SET c.name = 'Edited'",
                "MATCH ()-[a:ABOUT]->() WITH a LIMIT 1 DELETE a", "CREATE (:Stranger)",
                "MATCH (:Profile)-[i:INTERESTED_IN]->() SET i.weight = 99.0")) {
            run(edit);
            assertThat(store.lines()).isNotEqualTo(sample.content().lines());

            sample.pass(600);
            graph.tick();

            assertThat(store.lines()).as(edit).isEqualTo(sample.content().lines());
        }
    }

    @Test
    void aWipedGraphIsRebuilt() {
        graph.tick();
        run("MATCH (n) DETACH DELETE n");

        assertThat(graph.paths(Set.of("banking"))).isEmpty();
        graph.tick();

        assertSameAsJava(Set.of("banking"));
    }

    @Test
    void aSyncThatDiesHalfWayLeavesTheOldGraph() {
        graph.tick();
        List<String> before = store.lines();
        // The second company breaks the unique constraint after everything has been deleted.
        sample.companies.add(Sample.company("a", "Twice", "banking"));

        assertThatThrownBy(() -> store.replace(sample.content(), sample.instant()))
                .isInstanceOf(RuntimeException.class);

        assertThat(store.lines()).isEqualTo(before);
    }

    @Test
    void aStoppedServerGivesNoPathsAndIsSyncedAgainWhenItReturns() throws Exception {
        try (CuttableProxy proxy = new CuttableProxy(uri);
                GraphSync behind = sample.sync(Neo4jGraphStore.connect(proxy.uri(), password))) {
            behind.tick();
            assertThat(behind.paths(Set.of("banking"))).isPresent();

            proxy.cut();
            assertThat(behind.paths(Set.of("banking"))).isEmpty();
            assertThat(behind.status().state()).isEqualTo(GraphState.UNAVAILABLE);
            run("MATCH (n) DETACH DELETE n");
            proxy.restore();
            sample.pass(30);
            behind.tick();

            assertThat(behind.status().state()).isEqualTo(GraphState.IN_SYNC);
            assertThat(behind.paths(Set.of("banking")).orElseThrow()).hasSize(1);
        }
    }

    @Test
    void aSlowServerIsGivenUpOn() throws Exception {
        try (CuttableProxy proxy = new CuttableProxy(uri);
                GraphSync behind = sample.sync(Neo4jGraphStore.connect(proxy.uri(), password))) {
            behind.tick();

            proxy.stall();
            long started = System.nanoTime();

            assertThat(behind.paths(Set.of("banking"))).isEmpty();
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(8));
        }
    }

    @Test
    void aWrongPasswordIsUnavailable() {
        try (GraphSync wrong = sample.sync(Neo4jGraphStore.connect(uri, "not-the-password"))) {
            wrong.tick();

            assertThat(wrong.status().state()).isEqualTo(GraphState.UNAVAILABLE);
        }
    }

    @Test
    void erasedInterestsLeaveTheGraph() {
        graph.tick();

        sample.strengths = Map.of();
        sample.revision++;
        graph.tick();

        assertThat(store.lines()).noneMatch(line -> line.contains("INTERESTED_IN"));
        assertThat(sample.content().lines()).isEqualTo(store.lines());
    }
}
