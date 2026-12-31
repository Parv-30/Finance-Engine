package com.financeengine.marketdata.internal.nav.repair;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

class JdbcStoredNavs implements StoredNavs {

    private final JdbcTemplate jdbc;

    JdbcStoredNavs(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<Integer, Fund> funds(Collection<Integer> schemeCodes) {
        String[] codes = schemeCodes.stream().map(String::valueOf).toArray(String[]::new);
        Map<Integer, Fund> funds = new HashMap<>();
        jdbc.query("""
                select scheme.scheme_code, scheme.name, scheme.plan, scheme.option_name, scheme.isin_growth,
                    scheme.isin_reinvestment, last.nav_date, last.nav
                from marketdata.nav_scheme as scheme
                cross join lateral (select nav_date, nav from marketdata.nav
                    where nav.scheme_code = scheme.scheme_code order by nav_date desc limit 1) as last
                where scheme.scheme_code = any (?::integer[])
                """,
                statement -> setTexts(statement, 1, codes),
                row -> {
                    funds.put(row.getInt(1), new Fund(row.getString(2), row.getString(3), row.getString(4),
                            row.getString(5), row.getString(6), row.getObject(7, LocalDate.class),
                            row.getBigDecimal(8)));
                });
        return funds;
    }

    @Override
    public Map<Key, BigDecimal> prices(Collection<Key> keys) {
        String[] codes = keys.stream().map(key -> Integer.toString(key.schemeCode())).toArray(String[]::new);
        String[] dates = keys.stream().map(key -> key.date().toString()).toArray(String[]::new);
        Map<Key, BigDecimal> prices = new HashMap<>();
        jdbc.query("""
                select scheme_code, nav_date, nav from marketdata.nav
                join unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date) using (scheme_code, nav_date)
                """,
                statement -> {
                    setTexts(statement, 1, codes);
                    setTexts(statement, 2, dates);
                },
                row -> {
                    prices.put(new Key(row.getInt(1), row.getObject(2, LocalDate.class)), row.getBigDecimal(3));
                });
        return prices;
    }

    private static void setTexts(PreparedStatement statement, int index, String[] values) throws SQLException {
        statement.setArray(index, statement.getConnection().createArrayOf("text", values));
    }
}
