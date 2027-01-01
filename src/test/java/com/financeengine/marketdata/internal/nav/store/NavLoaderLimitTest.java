package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class NavLoaderLimitTest {

    // A mock answers every query with nothing: an empty store.
    private final NavLoader loader = new NavLoader(mock(JdbcTemplate.class),
            Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC), ZoneOffset.UTC,
            new NavChecks(1, new BigDecimal("5")));

    @Test
    void jumpsCountTowardsTheShareOfHeldRowsThatRejectsAFile() {
        assertThatThrownBy(() -> prepare(19, 2))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining("2 of 21 data rows would be held");
    }

    @Test
    void fewJumpsAreHeldAndTheRestStored() {
        assertThat(prepare(19, 1).counts()).isEqualTo(new LoadCounts(19, 1, 0));
    }

    /** One fund: {@code steady} prices of 100, a day apart, then {@code jumps} of 10000. */
    private NavLoad prepare(int steady, int jumps) {
        List<NavRow> rows = new ArrayList<>();
        for (int day = 0; day < steady + jumps; day++) {
            rows.add(new NavRow(day + 2, "line " + day, 900001, null, null, "Fund", null, null,
                    new BigDecimal(day < steady ? "100" : "10000"), LocalDate.of(2026, 11, 1).plusDays(day)));
        }
        var file = new NavFile("aa", "http://localhost/aa", "aa.gz", 1, Instant.EPOCH);
        return loader.prepare(file, new ParsedNavFile(NavLayout.HISTORY, rows, List.of()));
    }
}
