package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The statement and figure rows of the filings schema. */
class JdbcStatementStore implements StatementStore {

    // The reasons are our own single lines.
    private static final String SEPARATOR = "\n";

    private final JdbcClient jdbc;

    JdbcStatementStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lock(UUID companyId) {
        jdbc.sql("select id from filings.company where id = ? for update")
                .param(companyId)
                .query((rs, row) -> rs.getObject("id"))
                .list();
    }

    @Override
    public List<StatementRecord> statements(UUID companyId) {
        return records(jdbc.sql("""
                select s.*, f.item, f.value, f.page, f.tag, f.context
                from filings.statement s
                left join filings.figure f on f.statement_id = s.id
                where s.company_id = ?
                order by s.recorded_at, s.period_end, s.revision, s.id, f.item
                """)
                .param(companyId));
    }

    @Override
    public List<StatementRecord> held(int limit) {
        return records(jdbc.sql("""
                select s.*, f.item, f.value, f.page, f.tag, f.context
                from (select * from filings.statement where status = 'HELD'
                      order by recorded_at, period_end, id limit ?) s
                left join filings.figure f on f.statement_id = s.id
                order by s.recorded_at, s.period_end, s.id, f.item
                """)
                .param(limit));
    }

    @Override
    public Optional<StatementRecord> statement(UUID id) {
        return records(jdbc.sql("""
                select s.*, f.item, f.value, f.page, f.tag, f.context
                from filings.statement s
                left join filings.figure f on f.statement_id = s.id
                where s.id = ?
                order by f.item
                """)
                .param(id))
                .stream()
                .findFirst();
    }

    @Override
    public void insert(StatementRecord statement, UUID readId) {
        jdbc.sql("""
                insert into filings.statement (id, company_id, period_end, months, basis, revision, audited,
                    currency, unit_scale, document_id, origin, published_on, recorded_at, status, hold_reasons,
                    decision_note, read_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(statement.id(), statement.companyId(), statement.periodEnd(), statement.months(),
                        statement.basis().name(), statement.revision(), statement.audited(), statement.currency(),
                        statement.unitScale(), statement.documentId(), statement.origin().name(),
                        statement.publishedOn(),
                        OffsetDateTime.ofInstant(statement.recordedAt(), ZoneOffset.UTC),
                        statement.status().name(), String.join(SEPARATOR, statement.holdReasons()),
                        statement.decisionNote(), readId)
                .update();
        for (FigureRecord figure : statement.figures()) {
            jdbc.sql("""
                    insert into filings.figure (statement_id, item, value, page, tag, context)
                    values (?, ?, ?, ?, ?, ?)
                    """)
                    .params(statement.id(), figure.item().name(), figure.value(), figure.page(), figure.tag(),
                            figure.context())
                    .update();
        }
    }

    @Override
    public boolean decide(UUID id, StatementStatus status, String note) {
        return jdbc.sql("""
                update filings.statement set status = ?, decision_note = ?,
                    accepted_by = case when ? then 'OWNER' else accepted_by end
                where id = ? and (status = 'HELD' or (? and status = 'ACCEPTED' and accepted_by = 'CHECKS'))
                """)
                .params(status.name(), note, status == StatementStatus.ACCEPTED, id,
                        status == StatementStatus.REJECTED)
                .update() == 1;
    }

    @Override
    public boolean readBy(UUID statementId, String readerVersion, boolean pagesFound) {
        return jdbc.sql("""
                select count(*) from filings.statement s
                join filings.doc_read r on r.id = s.read_id
                left join filings.reading g on g.read_id = r.id
                where s.id = ? and r.reader_version = ? and (not ? or coalesce(g.pages_found, false))
                """)
                .params(statementId, readerVersion, pagesFound)
                .query(Integer.class)
                .single() > 0;
    }

    @Override
    public void saveReading(PdfReading reading) {
        jdbc.sql("""
                insert into filings.reading (read_id, reader_version, unit_scale, pages_found, clean)
                values (?, ?, ?, ?, ?)
                """)
                .params(reading.readId(), reading.readerVersion(), reading.unitScale(), reading.pagesFound(),
                        reading.reasons().isEmpty())
                .update();
        for (PdfReading.Figure figure : reading.figures()) {
            jdbc.sql("""
                    insert into filings.reading_figure (read_id, item, value, previous, page, agreed, summed)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """)
                    .params(reading.readId(), figure.item().name(), figure.value(), figure.previous(),
                            figure.page(), figure.agreed(), figure.summed())
                    .update();
        }
        for (PageMarks page : reading.pages()) {
            jdbc.sql("insert into filings.reading_page (read_id, page, lines, figures) values (?, ?, ?, ?)")
                    .params(reading.readId(), page.page(), String.join(SEPARATOR, page.lines()),
                            String.join(SEPARATOR, page.figures()))
                    .update();
        }
    }

    @Override
    public List<ReadEvidence> readings(UUID companyId) {
        Map<UUID, ReadEvidence> readings = new LinkedHashMap<>();
        jdbc.sql("""
                select g.*, r.document_id, r.period_end, r.basis, d.sha256, d.kind,
                    f.item, f.value, f.previous, f.page, f.agreed, f.summed
                from filings.reading g
                join filings.doc_read r on r.id = g.read_id
                join filings.document d on d.id = r.document_id
                join filings.reading_figure f on f.read_id = g.read_id
                where d.company_id = ?
                order by r.created_at, g.read_id, f.item
                """)
                .param(companyId)
                .query(rs -> {
                    UUID id = rs.getObject("read_id", UUID.class);
                    ReadEvidence read = readings.get(id);
                    if (read == null) {
                        read = evidence(id, rs);
                        readings.put(id, read);
                    }
                    read.reading().figures().add(new PdfReading.Figure(Item.valueOf(rs.getString("item")),
                            rs.getBigDecimal("value"), rs.getBigDecimal("previous"), rs.getInt("page"),
                            rs.getBoolean("agreed"), rs.getBoolean("summed")));
                });
        jdbc.sql("""
                select p.* from filings.reading_page p
                join filings.doc_read r on r.id = p.read_id
                join filings.document d on d.id = r.document_id
                where d.company_id = ?
                order by p.read_id, p.page
                """)
                .param(companyId)
                .query(rs -> {
                    ReadEvidence read = readings.get(rs.getObject("read_id", UUID.class));
                    if (read != null) {
                        read.reading().pages().add(new PageMarks(rs.getInt("page"), marks(rs.getString("lines")),
                                marks(rs.getString("figures"))));
                    }
                });
        return new ArrayList<>(readings.values());
    }

    private static Set<String> marks(String stored) {
        return stored.isEmpty() ? Set.of() : Set.of(stored.split(SEPARATOR));
    }

    private static ReadEvidence evidence(UUID readId, ResultSet rs) throws SQLException {
        PdfReading reading = new PdfReading(readId, rs.getObject("document_id", UUID.class),
                rs.getObject("period_end", LocalDate.class), Basis.valueOf(rs.getString("basis")),
                rs.getString("reader_version"), rs.getBigDecimal("unit_scale"), new ArrayList<>(), List.of(),
                rs.getBoolean("pages_found"), new ArrayList<>());
        return new ReadEvidence(reading, rs.getString("sha256"), DocumentKind.valueOf(rs.getString("kind")),
                rs.getBoolean("clean"));
    }

    @Override
    public Optional<UUID> readOf(UUID statementId) {
        return jdbc.sql("select read_id from filings.statement where id = ? and read_id is not null")
                .param(statementId)
                .query(UUID.class)
                .optional();
    }

    @Override
    public boolean acceptByChecks(UUID id, String evidence) {
        return jdbc.sql("""
                update filings.statement set status = 'ACCEPTED', accepted_by = 'CHECKS', evidence = ?
                where id = ? and status = 'HELD'
                """)
                .params(evidence, id)
                .update() == 1;
    }

    @Override
    public boolean acceptedByChecks(UUID id) {
        return jdbc.sql("""
                select count(*) from filings.statement
                where id = ? and status = 'ACCEPTED' and accepted_by = 'CHECKS'
                """)
                .param(id)
                .query(Integer.class)
                .single() > 0;
    }

    @Override
    public Optional<SourceDocument> document(UUID id) {
        return jdbc.sql("select id, company_id, published_on, sha256, kind from filings.document where id = ?")
                .param(id)
                .query((rs, row) -> document(rs))
                .optional();
    }

    @Override
    public Optional<SourceDocument> document(UUID companyId, String sha256) {
        // The same file may have come both ways. The first stored is taken, which a later copy cannot
        // change: a revision is recognised by its document.
        return jdbc.sql("""
                select id, company_id, published_on, sha256, kind from filings.document
                where company_id = ? and sha256 = ?
                order by stored_at, first_seen_at, id limit 1
                """)
                .params(companyId, sha256)
                .query((rs, row) -> document(rs))
                .optional();
    }

    private static SourceDocument document(ResultSet rs) throws SQLException {
        return new SourceDocument(rs.getObject("id", UUID.class), rs.getObject("company_id", UUID.class),
                rs.getObject("published_on", LocalDate.class), rs.getString("sha256"),
                DocumentKind.valueOf(rs.getString("kind")));
    }

    private static List<StatementRecord> records(JdbcClient.StatementSpec query) {
        Map<UUID, StatementRecord> statements = new LinkedHashMap<>();
        query.query(rs -> {
            UUID id = rs.getObject("id", UUID.class);
            StatementRecord statement = statements.get(id);
            if (statement == null) {
                statement = record(id, rs);
                statements.put(id, statement);
            }
            String item = rs.getString("item");
            if (item != null) {
                statement.figures().add(new FigureRecord(com.financeengine.filings.api.Item.valueOf(item), rs.getBigDecimal("value"),
                        rs.getObject("page", Integer.class), rs.getString("tag"), rs.getString("context")));
            }
        });
        return new ArrayList<>(statements.values());
    }

    private static StatementRecord record(UUID id, ResultSet rs) throws SQLException {
        String reasons = rs.getString("hold_reasons");
        String acceptedBy = rs.getString("accepted_by");
        String evidence = rs.getString("evidence");
        return new StatementRecord(id, rs.getObject("company_id", UUID.class),
                rs.getObject("period_end", LocalDate.class), rs.getInt("months"),
                com.financeengine.filings.api.Basis.valueOf(rs.getString("basis")), rs.getInt("revision"),
                rs.getObject("audited", Boolean.class), rs.getString("currency"),
                rs.getBigDecimal("unit_scale"), rs.getObject("document_id", UUID.class),
                StatementOrigin.valueOf(rs.getString("origin")),
                rs.getObject("published_on", LocalDate.class),
                rs.getObject("recorded_at", OffsetDateTime.class).toInstant(),
                StatementStatus.valueOf(rs.getString("status")),
                reasons.isEmpty() ? List.of() : List.of(reasons.split(SEPARATOR)),
                rs.getString("decision_note"), new ArrayList<>(),
                acceptedBy == null ? null : AcceptedBy.valueOf(acceptedBy),
                evidence == null ? List.of() : List.of(evidence.split(SEPARATOR)));
    }
}
