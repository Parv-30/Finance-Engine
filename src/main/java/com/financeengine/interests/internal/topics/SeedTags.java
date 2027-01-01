package com.financeengine.interests.internal.topics;

import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;
import java.io.BufferedReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The company tags of the seed file, by ISIN. A faulty file stops the application. */
final class SeedTags {

    private static final String FILE = "interests/company-topics.csv";
    private static final String HEADER = "isin,topic,basis";
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");

    private SeedTags() {
    }

    static Map<String, List<TopicTag>> load(TopicCatalogue catalogue) {
        return ResourceFiles.read(FILE, file -> parse(file, catalogue));
    }

    static Map<String, List<TopicTag>> parse(Reader file, TopicCatalogue catalogue) {
        List<String> lines = new BufferedReader(file).lines()
                .map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                .toList();
        require(!lines.isEmpty() && lines.getFirst().equals(HEADER), "the header must be " + HEADER);
        Map<String, List<TopicTag>> tags = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] fields = line.split(",", 3);
            require(fields.length == 3, "a row needs three fields: " + line);
            String isin = fields[0].strip();
            String topic = fields[1].strip();
            String basis = unquoted(fields[2].strip());
            require(ISIN.matcher(isin).matches(), "not an ISIN: " + isin);
            require(catalogue.contains(topic), "not a topic: " + topic);
            require(!basis.isBlank(), "a row without a basis: " + line);
            require(seen.add(isin + "," + topic), "a row is given twice: " + isin + "," + topic);
            tags.computeIfAbsent(isin, any -> new ArrayList<>())
                    .add(new TopicTag(topic, new LinkBasis(LinkSource.SEED_FILE, basis)));
        }
        return tags;
    }

    private static String unquoted(String field) {
        boolean quoted = field.length() > 1 && field.startsWith("\"") && field.endsWith("\"");
        return quoted ? field.substring(1, field.length() - 1).replace("\"\"", "\"") : field;
    }

    private static void require(boolean holds, String fault) {
        if (!holds) {
            throw new IllegalStateException("The company topic file is faulty: " + fault);
        }
    }
}
