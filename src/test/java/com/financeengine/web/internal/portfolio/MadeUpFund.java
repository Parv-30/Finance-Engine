package com.financeengine.web.internal.portfolio;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Fund 101 with the hand-worked example's prices, stored as a load leaves them. */
final class MadeUpFund {

    static void store(JdbcClient jdbc) {
        jdbc.sql("insert into marketdata.nav_file values "
                + "('abc', 'LATEST', 'http://127.0.0.1/a', 'abc.gz', 1, now())").update();
        jdbc.sql("insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date) "
                + "values (101, 'Made-up Fund', '2023-01-01')").update();
        jdbc.sql("insert into marketdata.nav_coverage (id, full_from, covered_through) "
                + "values (1, '2021-01-01', '2023-01-01')").update();
        jdbc.sql("insert into marketdata.nav values (101, '2021-01-01', 100, 'abc', 2), "
                + "(101, '2022-01-01', 125, 'abc', 3), (101, '2023-01-01', 124.8, 'abc', 4)").update();
    }

    private MadeUpFund() {
    }
}
