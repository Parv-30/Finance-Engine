package com.financeengine.filings.internal.statement;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The published names are turned into the internal ones by name, so the two must stay alike. */
class ApiNamesTest {

    @Test
    void theApiHasTheSameItemsAndBases() {
        assertThat(names(com.financeengine.filings.api.Item.values())).isEqualTo(names(Item.values()));
        assertThat(names(com.financeengine.filings.api.Basis.values())).isEqualTo(names(Basis.values()));
    }

    private static java.util.List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
