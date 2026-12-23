package com.financeengine.marketdata.internal.nav.query;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.Scheme;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcNavHistory implements NavHistory {

    private static final String SCHEME_COLUMNS = "scheme_code, name, plan, option_name, isin_growth";

    private final JdbcClient jdbc;

    JdbcNavHistory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // strpos rather than LIKE, so that no character of the text is a wildcard.
    @Override
    public List<Scheme> search(String text, int limit) {
        if (limit < 1 || limit > MAX_SEARCH_LIMIT) {
            throw new IllegalArgumentException("limit must be from 1 to " + MAX_SEARCH_LIMIT);
        }
        return jdbc.sql("""
                select %s
                from (select *, scheme_code::text = :text
                             or coalesce(upper(isin_growth) = upper(:text), false)
                             or coalesce(upper(isin_reinvestment) = upper(:text), false) as exact
                      from marketdata.nav_scheme) as scheme
                where exact or strpos(lower(name), lower(:text)) > 0
                order by exact desc, name, scheme_code
                limit :limit
                """.formatted(SCHEME_COLUMNS))
                .param("text", text)
                .param("limit", limit)
                .query(JdbcNavHistory::toScheme)
                .list();
    }

    @Override
    public Optional<Scheme> scheme(int schemeCode) {
        return jdbc.sql("select " + SCHEME_COLUMNS + " from marketdata.nav_scheme where scheme_code = ?")
                .param(schemeCode)
                .query(JdbcNavHistory::toScheme)
                .optional();
    }

    @Override
    public Optional<NavPoint> latest(int schemeCode) {
        return jdbc.sql("""
                select nav_date, nav from marketdata.nav
                where scheme_code = ?
                order by nav_date desc
                limit 1
                """)
                .param(schemeCode)
                .query(JdbcNavHistory::toPoint)
                .optional();
    }

    @Override
    public List<NavPoint> series(int schemeCode, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                select nav_date, nav from marketdata.nav
                where scheme_code = ? and nav_date between ? and ?
                order by nav_date
                """)
                .params(schemeCode, from, to)
                .query(JdbcNavHistory::toPoint)
                .list();
    }

    private static Scheme toScheme(ResultSet row, int number) throws SQLException {
        return new Scheme(row.getInt(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5));
    }

    private static NavPoint toPoint(ResultSet row, int number) throws SQLException {
        return new NavPoint(row.getObject(1, LocalDate.class), row.getBigDecimal(2));
    }
}
