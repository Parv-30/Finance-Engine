package com.financeengine.interests.internal.graph;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.internal.suggest.TopicPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Config;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionConfig;
import org.neo4j.driver.TransactionContext;
import org.neo4j.driver.Value;

/** The Cypher. Values are only ever passed as parameters. */
class Neo4jGraphStore implements GraphStore {

    private static final Duration CONNECT_LIMIT = Duration.ofSeconds(2);
    private static final Duration QUERY_LIMIT = Duration.ofSeconds(5);
    // A rewrite runs on the sync thread, where nobody waits for it.
    private static final Duration REWRITE_LIMIT = Duration.ofSeconds(30);

    private static final List<String> CONSTRAINTS = List.of(
            "CREATE CONSTRAINT topic_slug IF NOT EXISTS FOR (t:Topic) REQUIRE t.slug IS UNIQUE",
            "CREATE CONSTRAINT company_id IF NOT EXISTS FOR (c:Company) REQUIRE c.id IS UNIQUE",
            "CREATE CONSTRAINT fund_code IF NOT EXISTS FOR (f:Fund) REQUIRE f.code IS UNIQUE");

    private static final String PATHS = """
            MATCH (item)-[about:ABOUT]->(topic:Topic)
            MATCH (via:Topic) WHERE via.slug IN $topics
                AND (via = topic OR EXISTS { (topic)-[:RELATED_TO]-(via) })
            RETURN item:Company AS company, coalesce(item.id, item.code) AS id, topic.slug AS topic,
                via.slug AS via, about.source AS source, about.basis AS basis
            """;

    private final Driver driver;
    // The driver's own limits do not cover a server that stops answering.
    private final ExecutorService calls = Executors.newVirtualThreadPerTaskExecutor();

    private Neo4jGraphStore(Driver driver) {
        this.driver = driver;
    }

    /** Does not connect until first used. */
    static Neo4jGraphStore connect(String uri, String password) {
        Config config = Config.builder()
                .withConnectionTimeout(CONNECT_LIMIT.toMillis(), TimeUnit.MILLISECONDS)
                .withConnectionAcquisitionTimeout(CONNECT_LIMIT.toMillis() + 1000, TimeUnit.MILLISECONDS)
                // The sync loop does the retrying, after its own wait.
                .withMaxTransactionRetryTime(0, TimeUnit.MILLISECONDS)
                .build();
        return new Neo4jGraphStore(GraphDatabase.driver(uri, AuthTokens.basic("neo4j", password), config));
    }

    @Override
    public Optional<String> storedHash() {
        return within(QUERY_LIMIT, () -> read(Neo4jGraphStore::storedHash));
    }

    @Override
    public List<String> lines() {
        return within(QUERY_LIMIT, () -> read(tx -> {
            List<String> lines = new ArrayList<>();
            tx.run("MATCH (n) WHERE NOT n:SyncState RETURN labels(n) AS labels, properties(n) AS properties")
                    .forEachRemaining(row -> lines.add(
                            GraphContent.nodeLine(labels(row.get("labels")), row.get("properties").asMap())));
            tx.run("""
                    MATCH (a)-[r]->(b)
                    RETURN type(r) AS type, properties(r) AS properties, labels(a) AS fromLabels,
                        properties(a) AS fromNode, labels(b) AS toLabels, properties(b) AS toNode
                    """).forEachRemaining(row -> lines.add(edgeLine(row)));
            return lines.stream().sorted().toList();
        }));
    }

    @Override
    public void replace(GraphContent content, Instant at) {
        within(REWRITE_LIMIT, () -> {
            try (Session session = driver.session()) {
                // Schema changes cannot share a transaction with writes.
                CONSTRAINTS.forEach(constraint -> session.run(constraint).consume());
                session.executeWriteWithoutResult(tx -> write(tx, content, at), limit(REWRITE_LIMIT));
            }
            return null;
        });
    }

    @Override
    public Optional<List<TopicPath>> paths(String expectedHash, Set<String> topics) {
        return within(QUERY_LIMIT, () -> read(tx -> {
            if (!storedHash(tx).equals(Optional.of(expectedHash))) {
                return Optional.<List<TopicPath>>empty();
            }
            return Optional.of(tx.run(PATHS, Map.of("topics", List.copyOf(topics))).list(Neo4jGraphStore::path));
        }));
    }

    @Override
    public void close() {
        calls.shutdownNow();
        driver.close();
    }

    private static Optional<String> storedHash(TransactionContext tx) {
        return tx.run("MATCH (s:SyncState) RETURN s.contentHash AS hash")
                .list(row -> row.get("hash").asString())
                .stream()
                .findFirst();
    }

    private static void write(TransactionContext tx, GraphContent content, Instant at) {
        tx.run("MATCH (n) DETACH DELETE n").consume();
        // Labels and types cannot be parameters; they are this package's own constants.
        content.nodes().stream().collect(Collectors.groupingBy(GraphContent.Node::label))
                .forEach((label, nodes) -> tx.run(
                        "UNWIND $rows AS row CREATE (n:" + label + ") SET n = row",
                        Map.of("rows", nodes.stream().map(GraphContent.Node::properties).toList())).consume());
        content.edges().stream()
                .collect(Collectors.groupingBy(edge -> List.of(edge.type(), edge.fromLabel(), edge.toLabel())))
                .forEach((kind, edges) -> tx.run(
                        "UNWIND $rows AS row MATCH (a:%s {%s: row.from}), (b:%s {%s: row.to}) "
                                .formatted(kind.get(1), GraphContent.KEYS.get(kind.get(1)),
                                        kind.get(2), GraphContent.KEYS.get(kind.get(2)))
                                + "CREATE (a)-[r:" + kind.get(0) + "]->(b) SET r = row.properties",
                        Map.of("rows", edges.stream()
                                .map(edge -> Map.of("from", edge.from(), "to", edge.to(),
                                        "properties", edge.properties()))
                                .toList())).consume());
        tx.run("CREATE (:SyncState {contentHash: $hash, syncedAt: $at})",
                Map.of("hash", content.hash(), "at", at.toString())).consume();
    }

    private static TopicPath path(Record row) {
        ItemType type = row.get("company").asBoolean() ? ItemType.COMPANY : ItemType.FUND;
        return new TopicPath(new ItemRef(type, row.get("id").asString()), row.get("topic").asString(),
                row.get("via").asString(),
                new LinkBasis(LinkSource.valueOf(row.get("source").asString()), row.get("basis").asString()));
    }

    private static String edgeLine(Record row) {
        String fromLabels = labels(row.get("fromLabels"));
        String toLabels = labels(row.get("toLabels"));
        return GraphContent.edgeLine(row.get("type").asString(),
                fromLabels, key(fromLabels, row.get("fromNode")),
                toLabels, key(toLabels, row.get("toNode")),
                row.get("properties").asMap());
    }

    private static String labels(Value labels) {
        return labels.asList(Value::asString).stream().sorted().collect(Collectors.joining(":"));
    }

    private static String key(String label, Value node) {
        String property = GraphContent.KEYS.get(label);
        return property == null ? "" : String.valueOf(node.asMap().get(property));
    }

    private interface Reading<T> {
        T from(TransactionContext tx);
    }

    private <T> T read(Reading<T> reading) {
        try (Session session = driver.session()) {
            return session.executeRead(reading::from, limit(QUERY_LIMIT));
        }
    }

    private static TransactionConfig limit(Duration limit) {
        return TransactionConfig.builder().withTimeout(limit).build();
    }

    private <T> T within(Duration limit, Callable<T> call) {
        Future<T> result = calls.submit(call);
        try {
            return result.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            result.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the graph", e);
        } catch (TimeoutException e) {
            result.cancel(true);
            throw new IllegalStateException("The graph did not answer in time", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw new IllegalStateException(e.getCause());
        }
    }
}
