package com.financeengine.marketdata.internal.nav.repair;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@DatabaseTest
class JdbcStoredNavsIT {

    private static final LocalDate EARLIER = LocalDate.of(2026, 3, 9);
    private static final LocalDate LATER = LocalDate.of(2026, 3, 10);

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void readsStoredFundsAndPrices() {
        jdbc.update("insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at) "
                + "values ('s', 'LATEST', 'u', 'p', 1, now())");
        jdbc.update("insert into marketdata.nav_scheme (scheme_code, isin_growth, name, plan, "
                + "option_name, latest_nav_date) "
                + "values (1, 'INF000000001', 'One', 'Direct', 'Growth', ?)", LATER);
        jdbc.update("insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number) "
                + "values (1, ?, 10.5, 's', 2), (1, ?, 11.25, 's', 3)", EARLIER, LATER);
        var navs = new JdbcStoredNavs(jdbc);

        assertThat(navs.funds(List.of(1, 2))).containsOnly(org.assertj.core.api.Assertions.entry(1,
                new StoredNavs.Fund("One", "Direct", "Growth", "INF000000001", null, LATER, new BigDecimal("11.25"))));
        assertThat(navs.prices(List.of(new StoredNavs.Key(1, EARLIER), new StoredNavs.Key(2, LATER))))
                .containsOnly(org.assertj.core.api.Assertions.entry(new StoredNavs.Key(1, EARLIER),
                        new BigDecimal("10.5")));
    }
}
