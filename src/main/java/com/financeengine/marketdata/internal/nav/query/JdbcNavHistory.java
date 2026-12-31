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

    // The date from which a fund's history is complete; the one rule both queries below use.
    private static final String COMPLETE_FROM = """
            coalesce(
                (select history_from from marketdata.followed_scheme where scheme_code = :scheme),
                coverage.full_from)""";

    @Override
    public boolean historyComplete(int schemeCode, LocalDate date) {
        return jdbc.sql("select exists (select 1 from marketdata.nav_coverage as coverage "
                        + "where coverage.id = 1 and cast(:date as date) >= " + COMPLETE_FROM + ")")
                .param("scheme", schemeCode)
                .param("date", date)
                .query(Boolean.class)
                .single();
    }

    // One statement, so that the coverage, the price and the held rows belong to the same moment.
    @Override
    public Optional<NavPoint> allotmentNav(int schemeCode, LocalDate tradeDate, int maxDays) {
        return jdbc.sql("""
                select first.nav_date, first.nav
                from marketdata.nav_coverage as coverage
                cross join lateral (
                    select nav_date, nav from marketdata.nav
                    where scheme_code = :scheme and nav_date >= cast(:trade as date)
                    order by nav_date
                    limit 1) as first
                where coverage.id = 1
                    and cast(:trade as date) >= %s
                    and first.nav_date <= coverage.covered_through
                    and first.nav_date - cast(:trade as date) <= :maxDays
                    and not exists (
                        select 1 from marketdata.nav_held
                        where scheme_code = :scheme
                            and nav_date >= cast(:trade as date) and nav_date < first.nav_date)
                    and not exists (
                        select 1 from marketdata.nav_held
                        where gap_scheme_code = :scheme
                            and gap_date >= cast(:trade as date) and gap_date < first.nav_date)
                """.formatted(COMPLETE_FROM))
                .param("scheme", schemeCode)
                .param("trade", tradeDate)
                .param("maxDays", maxDays)
                .query(JdbcNavHistory::toPoint)
                .optional();
    }

    @Override
    public void follow(int schemeCode) {
        jdbc.sql("insert into marketdata.followed_scheme (scheme_code) values (?) "
                        + "on conflict (scheme_code) do nothing")
                .param(schemeCode)
                .update();
    }

    private static Scheme toScheme(ResultSet row, int number) throws SQLException {
        return new Scheme(row.getInt(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5));
    }

    private static NavPoint toPoint(ResultSet row, int number) throws SQLException {
        return new NavPoint(row.getObject(1, LocalDate.class), row.getBigDecimal(2));
    }
}
