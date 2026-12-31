package com.financeengine.marketdata.internal.nav.profile;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcReadingProfiles implements ReadingProfiles {

    private final JdbcClient jdbc;
    private final Clock clock;

    JdbcReadingProfiles(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public Optional<ReadingProfile> find(NavLayout layout, String headerLine) {
        // A file's first line is untrusted, and the database refuses some text even to compare.
        if (!ReadingProfile.isStorable(headerLine)) {
            return Optional.empty();
        }
        return jdbc.sql("select * from marketdata.read_profile where layout = ? and header_line = ?")
                .params(layout.name(), headerLine)
                .query((row, number) -> toProfile(row))
                .optional();
    }

    @Override
    public void add(ReadingProfile profile, UUID repairId) {
        ReadingProfile.Columns columns = profile.columns();
        jdbc.sql("""
                insert into marketdata.read_profile (layout, header_line, separator, date_format,
                    scheme_code_column, isin_growth_column, isin_reinvestment_column, name_column,
                    plan_column, option_column, nav_column, date_column, repair_id, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(profile.layout().name(), profile.headerLine(),
                        String.valueOf(profile.separator().mark()), profile.dateFormat().name(),
                        columns.schemeCode(), columns.isinGrowth(), columns.isinReinvestment(), columns.name(),
                        columns.plan(), columns.option(), columns.nav(), columns.date(), repairId,
                        clock.instant().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC))
                .update();
    }

    private static ReadingProfile toProfile(ResultSet row) throws SQLException {
        var columns = new ReadingProfile.Columns(
                row.getInt("scheme_code_column"), row.getInt("isin_growth_column"),
                row.getInt("isin_reinvestment_column"), row.getInt("name_column"), row.getInt("plan_column"),
                row.getInt("option_column"), row.getInt("nav_column"), row.getInt("date_column"));
        return new ReadingProfile(NavLayout.valueOf(row.getString("layout")), row.getString("header_line"),
                Separator.of(row.getString("separator").charAt(0)),
                NavDateFormat.valueOf(row.getString("date_format")), columns);
    }
}
