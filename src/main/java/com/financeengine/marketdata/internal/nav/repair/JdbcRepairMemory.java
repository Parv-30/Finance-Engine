package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;

class JdbcRepairMemory implements RepairMemory {

    private final JdbcTemplate jdbc;

    JdbcRepairMemory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Header> find(NavLayout layout, String headerLine) {
        return jdbc.query("""
                select calls, fault, columns, rejected from marketdata.repair_header
                where layout = ? and header_line = ?
                """,
                (row, number) -> new Header(row.getInt(1), row.getString(2),
                        List.of((Integer[]) row.getArray(3).getArray()), row.getBoolean(4)),
                layout.name(), headerLine)
                .stream().findFirst();
    }

    @Override
    public void save(NavLayout layout, String headerLine, Header header) {
        String columns = header.columns().stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
        jdbc.update("""
                insert into marketdata.repair_header (layout, header_line, calls, fault, columns, rejected)
                values (?, ?, ?, ?, ?::integer[], ?)
                on conflict (layout, header_line) do update set calls = excluded.calls, fault = excluded.fault,
                    columns = excluded.columns, rejected = excluded.rejected
                """, layout.name(), headerLine, header.calls(), header.fault(), columns, header.rejected());
    }
}
