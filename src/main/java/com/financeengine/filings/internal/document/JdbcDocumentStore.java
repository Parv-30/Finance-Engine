package com.financeengine.filings.internal.document;

import com.financeengine.filings.api.DocumentConflictException;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentSource;
import com.financeengine.filings.api.DocumentStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcDocumentStore implements DocumentStore {

    private final JdbcClient jdbc;

    JdbcDocumentStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<DocumentRecord> documents(UUID companyId, int limit) {
        return jdbc.sql("""
                select * from filings.document where company_id = ?
                order by first_seen_at, url, original_name, id limit ?
                """)
                .params(companyId, limit)
                .query((rs, row) -> record(rs))
                .list();
    }

    @Override
    public Optional<DocumentRecord> document(UUID id) {
        return jdbc.sql("select * from filings.document where id = ?")
                .param(id)
                .query((rs, row) -> record(rs))
                .optional();
    }

    @Override
    public boolean addListed(UUID companyId, String url, String name, Instant at) {
        return jdbc.sql("""
                insert into filings.document (id, company_id, source, url, original_name, kind, status, first_seen_at)
                values (?, ?, 'SITE', ?, ?, 'UNKNOWN', 'LISTED', ?)
                on conflict (company_id, url) do nothing
                """)
                .params(UUID.randomUUID(), companyId, url, name, column(at))
                .update() == 1;
    }

    @Override
    public boolean addFromInbox(UUID companyId, String sha256, String name, Instant at) {
        if (holds(companyId, sha256)) {
            return false;
        }
        return jdbc.sql("""
                insert into filings.document
                    (id, company_id, sha256, source, original_name, kind, status, first_seen_at, stored_at)
                values (?, ?, ?, 'INBOX', ?, 'UNKNOWN', 'STORED', ?, ?)
                on conflict (company_id, sha256) where source = 'INBOX' do nothing
                """)
                .params(UUID.randomUUID(), companyId, sha256, name, column(at), column(at))
                .update() == 1;
    }

    @Override
    public boolean holds(UUID companyId, String sha256) {
        return jdbc.sql("select exists (select 1 from filings.document where company_id = ? and sha256 = ?)")
                .params(companyId, sha256)
                .query(Boolean.class)
                .single();
    }

    @Override
    public List<DocumentRecord> pending(UUID companyId) {
        return jdbc.sql("""
                select * from filings.document where company_id = ? and status = 'LISTED'
                order by tried_at nulls first, first_seen_at, url
                """)
                .param(companyId)
                .query((rs, row) -> record(rs))
                .list();
    }

    @Override
    public void markStored(UUID id, String sha256, Instant at) {
        jdbc.sql("""
                update filings.document
                set status = 'STORED', sha256 = ?, stored_at = ?, tried_at = null, problem = null
                where id = ? and status = 'LISTED'
                """)
                .params(sha256, column(at), id)
                .update();
    }

    @Override
    public void markTried(UUID id, Instant at, String problem) {
        jdbc.sql("update filings.document set tried_at = ?, problem = ? where id = ? and status = 'LISTED'")
                .params(column(at), problem, id)
                .update();
    }

    @Override
    public void update(UUID id, DocumentKind kind, LocalDate publishedOn, String url) {
        try {
            // A new address has not been tried. The right hand sides see the row as it was.
            jdbc.sql("""
                    update filings.document
                    set kind = ?, published_on = ?,
                        url = case when status = 'LISTED' then ? else url end,
                        tried_at = case when url is distinct from ? then null else tried_at end,
                        problem = case when url is distinct from ? then null else problem end
                    where id = ?
                    """)
                    .params(kind.name(), publishedOn, url, url, url, id)
                    .update();
        } catch (DuplicateKeyException e) {
            throw new DocumentConflictException("Another document of the company has this address");
        }
    }

    private static OffsetDateTime column(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static DocumentRecord record(ResultSet rs) throws SQLException {
        return new DocumentRecord(rs.getObject("id", UUID.class), rs.getObject("company_id", UUID.class),
                rs.getString("sha256"), DocumentSource.valueOf(rs.getString("source")), rs.getString("url"),
                rs.getString("original_name"), DocumentKind.valueOf(rs.getString("kind")),
                DocumentStatus.valueOf(rs.getString("status")), rs.getObject("published_on", LocalDate.class),
                instant(rs, "first_seen_at"), instant(rs, "stored_at"), rs.getString("problem"));
    }
}
