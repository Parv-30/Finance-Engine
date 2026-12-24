package com.financeengine.filings.internal.notes;

import com.financeengine.filings.api.ReportNote;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcNoteStore implements NoteStore {

    private final JdbcClient jdbc;

    JdbcNoteStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(List<ReportNote> notes) {
        notes.forEach(note -> jdbc.sql("""
                insert into filings.report_note
                    (id, document_id, topic, quote, page, summary, model, prompt_version, created_at, dropped)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (document_id, page, quote, prompt_version) do nothing
                """)
                .params(note.id(), note.documentId(), note.topic(), note.quote(), note.page(), note.summary(),
                        note.model(), note.promptVersion(), note.createdAt().atOffset(ZoneOffset.UTC), note.dropped())
                .update());
    }

    @Override
    public List<ReportNote> notes(UUID companyId) {
        return jdbc.sql("""
                select n.* from filings.report_note n
                join filings.document d on d.id = n.document_id
                where d.company_id = ?
                order by n.created_at desc, n.page, n.id
                """)
                .param(companyId)
                .query((rs, row) -> new ReportNote(rs.getObject("id", UUID.class),
                        rs.getObject("document_id", UUID.class), rs.getString("topic"), rs.getString("quote"),
                        rs.getInt("page"), rs.getString("summary"), rs.getString("model"),
                        rs.getString("prompt_version"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getInt("dropped")))
                .list();
    }
}
