package com.financeengine.portfolio.internal.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Made-up funds and prices, stored as a load leaves them, and a clock the test sets. */
final class PortfolioTestData {

    static final class SettableClock extends Clock {

        private volatile Instant now = Instant.parse("2023-01-01T06:00:00Z");

        void set(String instant) {
            now = Instant.parse(instant);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    static void file(JdbcClient jdbc) {
        jdbc.sql("insert into marketdata.nav_file values "
                + "('abc', 'LATEST', 'http://127.0.0.1/a', 'abc.gz', 1, now())").update();
    }

    static void scheme(JdbcClient jdbc, int code) {
        jdbc.sql("insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date) "
                + "values (?, 'Made-up Fund', '2023-01-01')").param(code).update();
    }

    static void coverage(JdbcClient jdbc, String fullFrom, String coveredThrough) {
        jdbc.sql("""
                insert into marketdata.nav_coverage (id, full_from, covered_through) values (1, ?::date, ?::date)
                on conflict (id) do update
                set full_from = excluded.full_from, covered_through = excluded.covered_through
                """).params(fullFrom, coveredThrough).update();
    }

    static void price(JdbcClient jdbc, int code, String date, String nav) {
        jdbc.sql("""
                insert into marketdata.nav values (?, ?::date, ?::numeric, 'abc', 2)
                on conflict (scheme_code, nav_date) do update set nav = excluded.nav
                """).params(code, date, nav).update();
    }

    static LocalDate date(String text) {
        return LocalDate.parse(text);
    }

    private PortfolioTestData() {
    }
}
