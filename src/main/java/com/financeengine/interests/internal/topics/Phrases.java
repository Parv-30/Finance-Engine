package com.financeengine.interests.internal.topics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Whole-word search for the phrases of each topic. */
final class Phrases {

    /** Before a phrase that matches only as written. */
    private static final String AS_WRITTEN = "=";

    private record Phrase(String slug, Pattern pattern) {
    }

    private record Found(String slug, MatchResult match) {

        boolean liesInside(Found other) {
            return other.match.start() <= match.start() && other.match.end() >= match.end()
                    && other.match.group().length() > match.group().length();
        }
    }

    private final List<Phrase> phrases;

    /** The order of the topics is the order of the results. */
    Phrases(List<TopicDefinition> topics, Function<TopicDefinition, Stream<String>> of) {
        phrases = topics.stream()
                .flatMap(topic -> of.apply(topic).map(phrase -> new Phrase(topic.slug(), pattern(phrase))))
                .toList();
    }

    /** The topics the text mentions, each with the first words found for it, as the text has them. */
    Map<String, String> in(String text) {
        List<Found> found = new ArrayList<>();
        for (Phrase phrase : phrases) {
            phrase.pattern().matcher(text).results().forEach(match -> found.add(new Found(phrase.slug(), match)));
        }
        Map<String, String> mentioned = new LinkedHashMap<>();
        found.stream()
                .filter(one -> found.stream().noneMatch(one::liesInside))
                .forEach(one -> mentioned.putIfAbsent(one.slug(), one.match().group()));
        return mentioned;
    }

    private static Pattern pattern(String phrase) {
        boolean asWritten = phrase.startsWith(AS_WRITTEN);
        String words = Stream.of((asWritten ? phrase.substring(1) : phrase).split("[\\s-]+"))
                .map(Pattern::quote)
                .collect(Collectors.joining("[\\s-]+"));
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + words + "(?![\\p{L}\\p{N}])",
                asWritten ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
