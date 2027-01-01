package com.financeengine.interests.internal.topics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.interests.api.LinkBasis;
import com.financeengine.interests.api.LinkSource;
import com.financeengine.interests.api.TopicTag;
import java.io.StringReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SeedTagsTest {

    private static final String HEADER = "isin,topic,basis\n";

    private final TopicCatalogue catalogue = TopicCatalogue.load();

    @Test
    void theShippedFileHasNoRowsUntilTheOwnerConfirmsThem() {
        assertThat(SeedTags.load(catalogue)).isEmpty();
    }

    @Test
    void rowsAreReadByIsinWithTheirBasis() {
        var tags = parse("# a comment\n" + HEADER + """

                INE000000001,banking,Report page 3: a bank, by law
                INE000000001,telecom,"Own description: ""mobile"", and more"
                """);

        assertThat(tags).containsOnlyKeys("INE000000001");
        assertThat(tags.get("INE000000001")).containsExactly(
                tag("banking", "Report page 3: a bank, by law"),
                tag("telecom", "Own description: \"mobile\", and more"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "isin,topic\n",
        HEADER + "INE000000001,banking",
        HEADER + "INE000000001,banking, ",
        HEADER + "INE000000001,nonsense,page 1",
        HEADER + "ine1,banking,page 1",
        HEADER + "INE000000001,banking,page 1\nINE000000001,banking,page 2"
    })
    void aFaultyFileIsRefused(String file) {
        assertThatThrownBy(() -> parse(file)).isInstanceOf(IllegalStateException.class);
    }

    private java.util.Map<String, java.util.List<TopicTag>> parse(String file) {
        return SeedTags.parse(new StringReader(file), catalogue);
    }

    private static TopicTag tag(String topic, String basis) {
        return new TopicTag(topic, new LinkBasis(LinkSource.SEED_FILE, basis));
    }
}
