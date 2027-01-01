package com.financeengine.interests.internal.graph;

import com.financeengine.interests.api.Topic;
import com.financeengine.interests.internal.topics.TaggedItem;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** What the graph should hold: every node and relationship but its sync state. */
record GraphContent(List<Node> nodes, List<Edge> edges) {

    static final String PROFILE = "Profile";
    static final String TOPIC = "Topic";
    static final String COMPANY = "Company";
    static final String FUND = "Fund";
    static final String RELATED_TO = "RELATED_TO";
    static final String ABOUT = "ABOUT";
    static final String INTERESTED_IN = "INTERESTED_IN";

    /** The property that tells a node of a label apart. */
    static final Map<String, String> KEYS = Map.of(PROFILE, "id", TOPIC, "slug", COMPANY, "id", FUND, "code");

    record Node(String label, Map<String, Object> properties) {
        String key() {
            return String.valueOf(properties.get(KEYS.get(label)));
        }
    }

    record Edge(String type, String fromLabel, String from, String toLabel, String to,
            Map<String, Object> properties) {
    }

    static GraphContent of(TopicCatalogue catalogue, List<TaggedItem> companies, List<TaggedItem> funds,
            Map<String, BigDecimal> strengths) {
        List<Node> nodes = new ArrayList<>();
        List<Edge> edges = new ArrayList<>();
        nodes.add(new Node(PROFILE, Map.of("id", "owner")));
        for (Topic topic : catalogue.topics()) {
            nodes.add(new Node(TOPIC, Map.of("slug", topic.slug(), "name", topic.name())));
            catalogue.related(topic.slug()).stream()
                    .filter(other -> topic.slug().compareTo(other) < 0)
                    .forEach(other -> edges.add(
                            new Edge(RELATED_TO, TOPIC, topic.slug(), TOPIC, other, Map.of())));
        }
        items(COMPANY, companies, nodes, edges);
        items(FUND, funds, nodes, edges);
        // Only to be looked at in the graph: ranking reads the strengths from PostgreSQL.
        strengths.forEach((topic, strength) -> {
            if (catalogue.contains(topic)) {
                edges.add(new Edge(INTERESTED_IN, PROFILE, "owner", TOPIC, topic,
                        Map.of("weight", strength.doubleValue())));
            }
        });
        return new GraphContent(nodes, edges);
    }

    private static void items(String label, List<TaggedItem> items, List<Node> nodes, List<Edge> edges) {
        for (TaggedItem item : items) {
            String id = item.item().id();
            nodes.add(new Node(label, Map.of(KEYS.get(label), id, "name", item.name())));
            item.tags().forEach(tag -> edges.add(new Edge(ABOUT, label, id, TOPIC, tag.topic(),
                    Map.of("source", tag.basis().source().name(), "basis", tag.basis().detail()))));
        }
    }

    /** One line for each node and relationship, in a fixed order, so that two graphs can be compared. */
    List<String> lines() {
        return Stream.concat(
                        nodes.stream().map(node -> nodeLine(node.label(), node.properties())),
                        edges.stream().map(edge -> edgeLine(edge.type(), edge.fromLabel(), edge.from(),
                                edge.toLabel(), edge.to(), edge.properties())))
                .sorted()
                .toList();
    }

    static String nodeLine(String labels, Map<String, Object> properties) {
        return List.of("node", labels, new TreeMap<>(properties)).toString();
    }

    static String edgeLine(String type, String fromLabels, String from, String toLabels, String to,
            Map<String, Object> properties) {
        return List.of(type, fromLabels, from, toLabels, to, new TreeMap<>(properties)).toString();
    }

    String hash() {
        return hash(lines());
    }

    static String hash(List<String> lines) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            lines.forEach(line -> digest.update((line + "\n").getBytes(StandardCharsets.UTF_8)));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
