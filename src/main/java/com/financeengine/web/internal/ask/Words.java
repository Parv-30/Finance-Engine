package com.financeengine.web.internal.ask;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** The word lists of {@code res/ask}, and how text is cut into words to compare it with them. */
@Component
class Words {

    record Term(List<String> aliases, String title, String text) {
    }

    // Lists that only decide about the owner's money; their words may be part of a company's name.
    private static final Set<String> NOT_IGNORABLE = Set.of("mine.whole", "mine.change", "mine.value", "period");

    private final Properties words = load("ask/words.properties");
    private final Properties glossary = load("ask/glossary.properties");
    private final Set<String> ignorable = new LinkedHashSet<>();
    private final List<Term> terms;

    Words() {
        for (String name : words.stringPropertyNames()) {
            if (!name.startsWith("example.") && !NOT_IGNORABLE.contains(name)) {
                phrases(name).forEach(phrase -> ignorable.addAll(of(phrase)));
            }
        }
        terms = glossary.stringPropertyNames().stream()
                .filter(name -> name.endsWith(".words"))
                .sorted()
                .map(name -> {
                    String key = name.substring(0, name.length() - ".words".length());
                    return new Term(split(glossary.getProperty(name)).map(alias -> String.join(" ", of(alias))).toList(),
                            glossary.getProperty(key + ".title"), glossary.getProperty(key + ".text"));
                })
                .toList();
    }

    /** Lower case words of letters and digits. */
    static List<String> of(String text) {
        String plain = text.toLowerCase(Locale.ROOT)
                .replace('\u2019', '\'')
                .replaceAll("'s\\b", "")
                .replace("'", "")
                .replace("&", " and ")
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
        return plain.isEmpty() ? List.of() : Arrays.asList(plain.split(" "));
    }

    static boolean holds(List<String> question, List<String> phrase) {
        return !phrase.isEmpty() && Collections.indexOfSubList(question, phrase) >= 0;
    }

    /** Whether the question holds one of the phrases listed under the name. */
    boolean has(List<String> question, String name) {
        return found(question, name).isPresent();
    }

    Optional<String> found(List<String> question, String name) {
        return phrases(name).filter(phrase -> holds(question, of(phrase))).findFirst();
    }

    /** Whether the word is filler or part of a topic, and so not part of a name. */
    boolean ignorable(String word) {
        return ignorable.contains(word);
    }

    /** The words of all the lists. */
    Set<String> vocabulary(String... lists) {
        return Arrays.stream(lists)
                .flatMap(this::phrases)
                .flatMap(phrase -> of(phrase).stream())
                .collect(Collectors.toSet());
    }

    /**
     * The glossary entry asked about: the whole question is a term, or a request for its meaning.
     * A term inside a longer question, such as a company's debt, is not one.
     */
    Optional<Term> term(List<String> question) {
        List<String> rest = new ArrayList<>(question);
        for (String marker : phrases("explain").toList()) {
            List<String> start = of(marker);
            if (rest.size() > start.size() && rest.subList(0, start.size()).equals(start)) {
                rest = new ArrayList<>(rest.subList(start.size(), rest.size()));
                rest.removeAll(List.of("a", "an", "the", "mean", "means", "meaning"));
                break;
            }
        }
        String asked = String.join(" ", rest);
        return terms.stream().filter(term -> term.aliases().contains(asked)).findFirst();
    }

    List<String> examples() {
        return words.stringPropertyNames().stream()
                .filter(name -> name.startsWith("example."))
                .sorted()
                .map(words::getProperty)
                .toList();
    }

    private Stream<String> phrases(String name) {
        return split(words.getProperty(name, ""));
    }

    private static Stream<String> split(String list) {
        return Arrays.stream(list.split(",")).map(String::strip).filter(part -> !part.isEmpty());
    }

    private static Properties load(String path) {
        Properties loaded = new Properties();
        try (Reader reader = new InputStreamReader(new ClassPathResource(path).getInputStream(),
                StandardCharsets.UTF_8)) {
            loaded.load(reader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return loaded;
    }
}
