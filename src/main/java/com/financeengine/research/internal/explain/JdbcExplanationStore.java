package com.financeengine.research.internal.explain;

import com.financeengine.research.api.Explanation;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcExplanationStore implements ExplanationStore {

    private final JdbcClient jdbc;

    JdbcExplanationStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(Explanation explanation, String factsHash, String promptVersion) {
        jdbc.sql("""
                insert into research.explanation
                    (id, company_id, as_of, facts_hash, text, model, prompt_version, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (company_id, facts_hash, prompt_version) do nothing
                """)
                .params(UUID.randomUUID(), explanation.companyId(), explanation.asOf(), factsHash,
                        explanation.text(), explanation.model(), promptVersion,
                        explanation.createdAt().atOffset(ZoneOffset.UTC))
                .update();
    }

    @Override
    public Optional<Stored> latest(UUID companyId) {
        return jdbc.sql("""
                select * from research.explanation where company_id = ?
                order by created_at desc, id limit 1
                """)
                .param(companyId)
                .query((rs, row) -> new Stored(new Explanation(companyId,
                        rs.getObject("as_of", LocalDate.class), rs.getString("text"),
                        rs.getString("model"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(), false),
                        rs.getString("facts_hash")))
                .optional();
    }
}
