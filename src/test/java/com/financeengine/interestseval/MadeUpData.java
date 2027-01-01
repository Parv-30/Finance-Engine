package com.financeengine.interestseval;

import com.financeengine.interests.api.Topic;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.marketdata.api.ListedFund;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.stream.Stream;

/** Companies' topics and fund names, made from a seed. None of it is a real company or fund. */
final class MadeUpData {

    static final List<String> TOPICS =
            TopicCatalogue.load().topics().stream().map(Topic::slug).toList();

    private static final List<String> FUND_WORDS = fundWords();
    private static final List<String> CATEGORIES = List.of("Equity Scheme - Sectoral/ Thematic",
            "Equity Scheme - Large Cap Fund", "Equity Scheme - Large & Mid Cap Fund", "Other Scheme - Index Funds");

    private MadeUpData() {
    }

    static String pick(Random random, List<String> from) {
        return from.get(random.nextInt(from.size()));
    }

    /** One topic each, and a second for two in five. */
    static List<List<String>> tags(Random random, int companies) {
        List<List<String>> tags = new ArrayList<>();
        for (int i = 0; i < companies; i++) {
            String first = pick(random, TOPICS);
            String second = pick(random, TOPICS);
            tags.add(random.nextDouble() < 0.4 && !second.equals(first) ? List.of(first, second) : List.of(first));
        }
        return tags;
    }

    /** Open-ended funds, each with a word in its name that links it to a topic. */
    static List<ListedFund> funds(Random random, int count) {
        List<ListedFund> funds = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String words = pick(random, FUND_WORDS);
            if (random.nextDouble() < 0.3) {
                words += " and " + pick(random, FUND_WORDS);
            }
            funds.add(new ListedFund(100_000 + i, "Made Up " + words + " Fund " + i,
                    "Open Ended Schemes(" + pick(random, CATEGORIES) + ")"));
        }
        return funds;
    }

    private static List<String> fundWords() {
        Properties file = new Properties();
        try (InputStream in = MadeUpData.class.getResourceAsStream("/interests/topics-1.properties")) {
            file.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file.stringPropertyNames().stream()
                .filter(key -> key.endsWith(".fund-words"))
                .sorted()
                .flatMap(key -> Stream.of(file.getProperty(key).split("\\|")))
                .map(word -> word.strip().replaceFirst("^=", ""))
                .toList();
    }
}
