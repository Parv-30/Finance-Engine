package com.financeengine.interests.internal.topics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.interests.api.Topic;
import java.io.StringReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TopicCatalogueTest {

    private final TopicCatalogue catalogue = TopicCatalogue.load();

    @Test
    void theShippedFileHoldsTheSeedTopicsOfTheRfc() {
        assertThat(catalogue.topics()).extracting(Topic::name).containsExactly(
                "Clean energy", "Power and energy", "Electric vehicles", "Automobiles", "Technology",
                "Banking", "Financial services", "Health and pharma", "Consumer goods", "Manufacturing",
                "Infrastructure", "Defence", "Metals and mining", "Chemicals", "Real estate", "Telecom",
                "Agriculture", "Government-owned companies", "Large companies", "Mid and small companies",
                "Index funds", "Tax saving");
    }

    @Test
    void relatedTopicsAreRelatedBothWays() {
        assertThat(catalogue.related("clean-energy")).containsExactlyInAnyOrder("power-and-energy", "electric-vehicles");
        assertThat(catalogue.related("electric-vehicles")).containsExactlyInAnyOrder("clean-energy", "automobiles");
        assertThat(catalogue.related("manufacturing")).containsExactlyInAnyOrder("infrastructure", "defence");
        assertThat(catalogue.related("banking")).containsExactly("financial-services");
        assertThat(catalogue.related("power-and-energy")).containsExactly("clean-energy");
        assertThat(catalogue.related("telecom")).isEmpty();
    }

    @Test
    void aHintMatchesWholeWordsOnly() {
        assertThat(catalogue.mentioned("I like Clean-Energy and banks")).containsOnlyKeys("clean-energy", "banking");
        assertThat(catalogue.mentioned("embankment, technically")).isEmpty();
    }

    @Test
    void aPhraseIsNotAlsoReadAsTheShorterWordInsideIt() {
        assertThat(catalogue.mentioned("clean   energy")).containsOnlyKeys("clean-energy");
        assertThat(catalogue.mentioned("clean energy and energy")).containsOnlyKeys("clean-energy", "power-and-energy");
    }

    @Test
    void theShortWordForInformationTechnologyNeedsItsCapitals() {
        assertThat(catalogue.mentioned("IT companies")).containsOnlyKeys("technology");
        assertThat(catalogue.mentioned("I like it")).isEmpty();
    }

    @Test
    void aSmallFileIsAccepted() {
        TopicCatalogue small = parse("""
                topics=a|b-c
                a.name=A
                a.words=apple
                a.related=b-c
                b-c.name=B c
                b-c.words=bee
                """);

        assertThat(small.related("b-c")).containsExactly("a");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "a.name=A\na.words=x",
        "topics=a|a\na.name=A\na.words=x",
        "topics=a\na.words=x",
        "topics=a\na.name=A",
        "topics=a\na.name=A\na.words=x\na.words=y",
        "topics=a\na.name=A\na.words=x\na.word=y",
        "topics=a\na.name=A\na.words=x\nb.name=B",
        "topics=a\na.name=A\na.words=x\na.related=b",
        "topics=a\na.name=A\na.words=x\na.related=a",
        "topics=a\na.name=A\na.words=x||y",
        "topics=b\nb.name=A\nb.words=x"
    })
    void aFaultyFileIsRefused(String file) {
        assertThatThrownBy(() -> parse(file)).isInstanceOf(IllegalStateException.class);
    }

    private static TopicCatalogue parse(String file) {
        return TopicCatalogue.parse(new StringReader(file));
    }
}
