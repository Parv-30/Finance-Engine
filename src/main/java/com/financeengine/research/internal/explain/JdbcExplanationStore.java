package com.financeengine.research.internal.explain;

import com.financeengine.research.api.Explanation;
import java.time.Instant;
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
                on conflict (company_id, facts_hash, prompt_version) do update
                set as_of = excluded.as_of, text = excluded.text, model = excluded.model,
                    created_at = excluded.created_at
                where exists (select 1 from research.explanation newer
                    where newer.company_id = explanation.company_id
                        and newer.created_at > explanation.created_at)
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

    @Override
    public Optional<Instant> newestForOtherFacts(UUID companyId, String factsHash) {
        return jdbc.sql("""
                select created_at from research.explanation
                where company_id = ? and facts_hash <> ?
                order by created_at desc limit 1
                """)
                .params(companyId, factsHash)
                .query((rs, row) -> rs.getObject("created_at", OffsetDateTime.class).toInstant())
                .optional();
    }
}
