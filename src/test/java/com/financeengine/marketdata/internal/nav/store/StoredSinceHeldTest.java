package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.Resolution;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StoredSinceHeldTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 21);
    private static final Map<NavKey, BigDecimal> STORED = Map.of(
            new NavKey(900001, DATE), new BigDecimal("16"),
            new NavKey(900002, DATE), new BigDecimal("0.1701"));

    @Test
    void aLineWhosePriceIsNowStoredIsResolved() {
        assertThat(ids(held(1, "900001", "16.", "21-Dec-2026"), held(2, "900002", ".1701", "21-Dec-2026")))
                .containsExactly(1L, 2L);
    }

    @Test
    void aLineWhosePriceDiffersFromTheStoredOneStaysHeld() {
        assertThat(ids(held(1, "900001", "17.", "21-Dec-2026"))).isEmpty();
    }

    @Test
    void aLineWithoutAStoredPriceStaysHeld() {
        assertThat(ids(held(1, "900003", "16.", "21-Dec-2026"), held(2, "900001", "16.", "22-Dec-2026"))).isEmpty();
    }

    @Test
    void aLineThatStillDoesNotReadStaysHeld() {
        assertThat(ids(held(1, "900001", "N.A.", "21-Dec-2026"))).isEmpty();
    }

    private static List<Long> ids(HeldEntry... rows) {
        return StoredSinceHeld.ids(List.of(rows), STORED);
    }

    private static HeldEntry held(long id, String code, String nav, String date) {
        String line = String.join(";", code, "Fund", "", "", "", "", nav, date);
        return new HeldEntry(id, HoldReason.BAD_NAV.text(), "aa", 2, line, Instant.EPOCH, (Resolution) null,
                NavLayout.HISTORY);
    }
}
