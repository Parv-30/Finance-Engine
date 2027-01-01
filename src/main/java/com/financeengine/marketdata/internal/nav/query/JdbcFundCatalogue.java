package com.financeengine.marketdata.internal.nav.query;

import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.LeftOut;
import com.financeengine.marketdata.api.LeftOutReason;
import com.financeengine.marketdata.api.ListedFund;
import com.financeengine.marketdata.api.LoadedRange;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.internal.nav.store.DirectGrowth;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcFundCatalogue implements FundCatalogue {

    private static final String OPEN_ENDED = "open ended schemes";

    private final JdbcClient jdbc;

    JdbcFundCatalogue(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private record Described(int schemeCode, String name, String category, String plan, String option) {
    }

    private record Reason(String category, LeftOutReason reason) {
    }

    @Override
    public List<ListedFund> directGrowthFunds() {
        return jdbc.sql("""
                select scheme_code, name, category, plan, option_name from marketdata.nav_scheme
                where category is not null
                order by scheme_code
                """)
                .query((row, number) -> new Described(row.getInt(1), row.getString(2), row.getString(3),
                        row.getString(4), row.getString(5)))
                .list()
                .stream()
                .filter(fund -> DirectGrowth.matches(fund.category(), fund.plan(), fund.option()))
                .map(fund -> new ListedFund(fund.schemeCode(), fund.name(), fund.category()))
                .toList();
    }

    @Override
    public List<LeftOut> leftOut(LocalDate pricedSince) {
        Map<Reason, Integer> counts = new LinkedHashMap<>();
        jdbc.sql("""
                select category, plan, option_name from marketdata.nav_scheme
                where category is not null and latest_nav_date >= ?
                order by category, scheme_code
                """)
                .param(pricedSince)
                .query(row -> {
                    String category = row.getString(1);
                    LeftOutReason reason = reason(category, row.getString(2), row.getString(3));
                    if (reason != null) {
                        counts.merge(new Reason(category, reason), 1, Integer::sum);
                    }
                });
        return counts.entrySet().stream()
                .map(entry -> new LeftOut(entry.getKey().category(), entry.getKey().reason(), entry.getValue()))
                .toList();
    }

    // Every fund has the dates of full_from. Before them, only the Direct Growth backfill says so,
    // and only once a reload has filled the files stored for held funds. least() passes over null.
    @Override
    public Optional<LoadedRange> loadedRange() {
        return jdbc.sql("""
                select least(coverage.full_from,
                        (select min(backfill.target_from) from marketdata.nav_job as backfill
                         where backfill.kind = 'BACKFILL' and backfill.scope = 'DIRECT_GROWTH'
                             and backfill.status = 'FINISHED'
                             and exists (select 1 from marketdata.nav_job as reload
                                         where reload.kind = 'RELOAD' and reload.status = 'FINISHED'
                                             and reload.created_at >= backfill.created_at))),
                    coverage.covered_through
                from marketdata.nav_coverage as coverage
                where coverage.id = 1
                """)
                .query((row, number) -> new LoadedRange(row.getObject(1, LocalDate.class),
                        row.getObject(2, LocalDate.class)))
                .optional();
    }

    // No row until the first price is written.
    @Override
    public long priceRevision() {
        return jdbc.sql("select revision from marketdata.price_revision where id = 1")
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    @Override
    public Map<Integer, List<NavPoint>> series(List<Integer> schemeCodes, LocalDate from, LocalDate to) {
        Map<Integer, List<NavPoint>> series = new HashMap<>();
        if (schemeCodes.isEmpty()) {
            return series;
        }
        jdbc.sql("""
                select scheme_code, nav_date, nav from marketdata.nav
                where scheme_code in (:codes) and nav_date between :from and :to
                order by scheme_code, nav_date
                """)
                .param("codes", schemeCodes)
                .param("from", from)
                .param("to", to)
                .query(row -> {
                    series.computeIfAbsent(row.getInt(1), code -> new ArrayList<>())
                            .add(new NavPoint(row.getObject(2, LocalDate.class), row.getBigDecimal(3)));
                });
        return series;
    }

    /** Null if the fund is listed, or is left out for being another plan or option, or not open ended. */
    private static LeftOutReason reason(String category, String plan, String option) {
        if (!category.toLowerCase(Locale.ROOT).startsWith(OPEN_ENDED)) {
            return null;
        }
        // A direct growth fund under an open-ended heading is turned down only if that is an ETF one.
        if (!DirectGrowth.matches(category, "direct", "growth")) {
            return LeftOutReason.ETF;
        }
        if (isBlank(plan) || isBlank(option)) {
            return LeftOutReason.NO_PLAN_OR_OPTION;
        }
        return option.toLowerCase(Locale.ROOT).contains("unclaimed") ? LeftOutReason.UNCLAIMED : null;
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
