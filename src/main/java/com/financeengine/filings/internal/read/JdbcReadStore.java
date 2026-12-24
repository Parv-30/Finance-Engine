package com.financeengine.filings.internal.read;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadSection;
import com.financeengine.filings.api.ReadStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcReadStore implements ReadStore {

    private static final String SELECT = """
            select r.*, s.id as statement_id from filings.doc_read r
            left join filings.statement s on s.read_id = r.id
            """;
    private static final String UNFINISHED = "status in ('QUEUED', 'READ')";

    private final JdbcClient jdbc;

    JdbcReadStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(ReadRecord read) {
        jdbc.sql("""
                insert into filings.doc_read
                    (id, document_id, period_end, basis, balance_pages, profit_pages, status, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(read.id(), read.documentId(), read.periodEnd(), read.basis().name(),
                        balance(read.pages()), profit(read.pages()), read.status().name(),
                        OffsetDateTime.ofInstant(read.createdAt(), ZoneOffset.UTC))
                .update();
    }

    @Override
    public void run(UUID readId, UUID runId) {
        jdbc.sql("update filings.doc_read set run_id = ? where id = ?")
                .params(runId, readId)
                .update();
    }

    @Override
    public Optional<ReadRecord> read(UUID id) {
        return jdbc.sql(SELECT + "where r.id = ?")
                .param(id)
                .query((rs, row) -> record(rs))
                .optional();
    }

    @Override
    public List<ReadRecord> reads(int limit) {
        return jdbc.sql(SELECT + "order by r.created_at desc, r.id limit ?")
                .param(limit)
                .query((rs, row) -> record(rs))
                .list();
    }

    @Override
    public Optional<ReadRecord> unfinished() {
        return jdbc.sql(SELECT + "where r." + UNFINISHED)
                .query((rs, row) -> record(rs))
                .optional();
    }

    @Override
    public List<ReadLine> lines(UUID readId) {
        return jdbc.sql("select * from filings.read_line where read_id = ? order by line_no")
                .param(readId)
                .query((rs, row) -> line(rs))
                .list();
    }

    @Override
    public boolean lockUnfinished(UUID readId) {
        return jdbc.sql("select id from filings.doc_read where id = ? and " + UNFINISHED + " for update")
                .param(readId)
                .query(UUID.class)
                .optional()
                .isPresent();
    }

    @Override
    public void saveLines(UUID readId, List<ReadLine> lines) {
        jdbc.sql("delete from filings.read_line where read_id = ?").param(readId).update();
        int number = 0;
        for (ReadLine line : lines) {
            jdbc.sql("""
                    insert into filings.read_line (read_id, line_no, item, part, page, line_text,
                        current_token, previous_token, value, unit_scale, problem)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)
                    .params(readId, ++number, line.item() == null ? null : line.item().name(),
                            line.section().name(), line.page(), line.text(), line.currentToken(),
                            line.previousToken(), line.value(), line.unitScale(), line.problem())
                    .update();
        }
    }

    @Override
    public void update(UUID readId, ReadStatus status, ReadPages pages, String readerVersion,
            List<String> problems) {
        jdbc.sql("""
                update filings.doc_read
                set status = ?, balance_pages = ?, profit_pages = ?, reader_version = ?, problems = ?
                where id = ?
                """)
                .params(status.name(), balance(pages), profit(pages), readerVersion, String.join("\n", problems),
                        readId)
                .update();
    }

    private static String balance(ReadPages pages) {
        return pages == null ? null : joined(pages.balanceSheet());
    }

    private static String profit(ReadPages pages) {
        return pages == null ? null : joined(pages.profitAndLoss());
    }

    private static String joined(List<Integer> pages) {
        return pages.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static List<Integer> split(String pages) {
        return pages.isEmpty() ? List.of() : Arrays.stream(pages.split(",")).map(Integer::valueOf).toList();
    }

    private static ReadRecord record(ResultSet rs) throws SQLException {
        String balance = rs.getString("balance_pages");
        String problems = rs.getString("problems");
        return new ReadRecord(rs.getObject("id", UUID.class), rs.getObject("document_id", UUID.class),
                rs.getObject("period_end", LocalDate.class), Basis.valueOf(rs.getString("basis")),
                balance == null ? null : new ReadPages(split(balance), split(rs.getString("profit_pages"))),
                ReadStatus.valueOf(rs.getString("status")),
                problems.isEmpty() ? List.of() : List.of(problems.split("\n")), rs.getString("reader_version"),
                rs.getObject("run_id", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("statement_id", UUID.class));
    }

    private static ReadLine line(ResultSet rs) throws SQLException {
        String item = rs.getString("item");
        return new ReadLine(item == null ? null : Item.valueOf(item), ReadSection.valueOf(rs.getString("part")),
                rs.getInt("page"), rs.getString("line_text"), rs.getString("current_token"),
                rs.getString("previous_token"), rs.getBigDecimal("value"), rs.getBigDecimal("unit_scale"),
                rs.getString("problem"));
    }
}
