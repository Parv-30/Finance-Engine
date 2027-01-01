package com.financeengine.interests.internal.topics;

import com.financeengine.interests.api.Topic;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

/** The topics of the versioned topic file. A faulty file stops the application. */
public final class TopicCatalogue {

    private static final String FILE = "interests/topics-1.properties";

    private final Map<String, TopicDefinition> topics = new LinkedHashMap<>();
    private final Map<String, Set<String>> related = new LinkedHashMap<>();
    private final Phrases hintWords;
    private final Phrases fundWords;

    private TopicCatalogue(List<TopicDefinition> definitions) {
        for (TopicDefinition topic : definitions) {
            require(topics.put(topic.slug(), topic) == null, "listed twice: " + topic.slug());
            related.put(topic.slug(), new LinkedHashSet<>());
        }
        definitions.forEach(this::relate);
        hintWords = new Phrases(definitions, topic -> Stream.concat(Stream.of(topic.name()), topic.words().stream()));
        fundWords = new Phrases(definitions, topic -> topic.fundWords().stream());
    }

    public static TopicCatalogue load() {
        return ResourceFiles.read(FILE, TopicCatalogue::parse);
    }

    static TopicCatalogue parse(Reader file) {
        Properties properties = properties(file);
        Set<String> unread = new LinkedHashSet<>(properties.stringPropertyNames());
        List<TopicDefinition> definitions = list(properties, unread, "topics").stream()
                .map(slug -> definition(properties, unread, slug))
                .toList();
        require(!definitions.isEmpty(), "no topics are listed");
        require(unread.isEmpty(), "unknown keys: " + unread);
        return new TopicCatalogue(definitions);
    }

    /** In the order of the file. */
    public List<Topic> topics() {
        return topics.values().stream().map(topic -> new Topic(topic.slug(), topic.name())).toList();
    }

    public boolean contains(String slug) {
        return slug != null && topics.containsKey(slug);
    }

    /** Empty for a topic that is not in the file. */
    public Set<String> related(String slug) {
        return Set.copyOf(related.getOrDefault(slug, Set.of()));
    }

    /** The topics a hint's words point to, each with the words found. */
    Map<String, String> mentioned(String text) {
        return hintWords.in(text);
    }

    Map<String, String> namedByFund(String fundName) {
        return fundWords.in(fundName);
    }

    List<String> topicsOfCategory(String line) {
        return topics.values().stream()
                .filter(topic -> topic.categories().contains(line))
                .map(TopicDefinition::slug)
                .toList();
    }

    private void relate(TopicDefinition topic) {
        for (String other : topic.related()) {
            require(topics.containsKey(other) && !other.equals(topic.slug()),
                    topic.slug() + " cannot be related to " + other);
            related.get(topic.slug()).add(other);
            related.get(other).add(topic.slug());
        }
    }

    private static TopicDefinition definition(Properties properties, Set<String> unread, String slug) {
        String name = properties.getProperty(slug + ".name", "").strip();
        unread.remove(slug + ".name");
        // The model is sent names and replies with slugs, so the one must follow from the other.
        require(slug.equals(name.toLowerCase(java.util.Locale.ROOT).replace(' ', '-')),
                slug + " needs a name that it is the slug of");
        List<String> words = list(properties, unread, slug + ".words");
        require(!words.isEmpty(), slug + " needs words that match a hint");
        return new TopicDefinition(slug, name, words, list(properties, unread, slug + ".related"),
                list(properties, unread, slug + ".fund-words"), list(properties, unread, slug + ".categories"));
    }

    private static List<String> list(Properties properties, Set<String> unread, String key) {
        unread.remove(key);
        String value = properties.getProperty(key, "").strip();
        if (value.isEmpty()) {
            return List.of();
        }
        List<String> entries = new ArrayList<>();
        for (String entry : value.split("\\|", -1)) {
            require(!entry.isBlank() && !entry.strip().equals("="), "an empty entry in " + key);
            entries.add(entry.strip());
        }
        return List.copyOf(entries);
    }

    private static Properties properties(Reader file) {
        // Properties would otherwise keep the last of two lines with one key, without a word.
        Properties properties = new Properties() {
            @Override
            public synchronized Object put(Object key, Object value) {
                require(!containsKey(key), "a key is given twice: " + key);
                return super.put(key, value);
            }
        };
        try {
            properties.load(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }

    private static void require(boolean holds, String fault) {
        if (!holds) {
            throw new IllegalStateException("The topic file is faulty: " + fault);
        }
    }
}
