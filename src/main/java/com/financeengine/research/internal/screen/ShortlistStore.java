package com.financeengine.research.internal.screen;

import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.RuleSet;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenReason;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.api.ShortlistSummary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/** The rows of the research schema. */
class ShortlistStore {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    ShortlistStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** What an entry holds beyond its own columns. */
    private record Detail(List<ScreenReason> reasons, CompanyScore score) {
    }

    void insert(RuleSet rules) {
        jdbc.sql("""
                insert into research.rule_set (id, name, body, created_at)
                values (?, ?, ?::jsonb, ?)
                """)
                .params(rules.id(), rules.name(), json.writeValueAsString(rules.rules()),
                        rules.createdAt().atOffset(ZoneOffset.UTC))
                .update();
    }

    List<RuleSet> ruleSets(int limit) {
        return jdbc.sql("""
                select * from research.rule_set order by created_at desc, id limit ?
                """)
                .param(limit)
                .query((rs, row) -> new RuleSet(rs.getObject("id", UUID.class),
                        rs.getString("name"), rules(rs.getString("body")),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    /** The caller makes this one transaction. */
    void insert(SavedShortlist shortlist) {
        ScreenResult result = shortlist.result();
        jdbc.sql("""
                insert into research.shortlist
                    (id, name, as_of, scorecard_version, rules, created_at)
                values (?, ?, ?, ?, ?::jsonb, ?)
                """)
                .params(shortlist.id(), shortlist.name(), result.asOf(),
                        result.scorecardVersion(), json.writeValueAsString(result.rules()),
                        shortlist.createdAt().atOffset(ZoneOffset.UTC))
                .update();
        insertEntries(shortlist.id(), Judgement.Outcome.PASSED, result.passed());
        insertEntries(shortlist.id(), Judgement.Outcome.FAILED, result.failed());
        insertEntries(shortlist.id(), Judgement.Outcome.NOT_JUDGED, result.notJudged());
    }

    /** The rank is the place in the list; only passed companies have one. */
    private void insertEntries(UUID shortlistId, Judgement.Outcome outcome,
            List<ScreenEntry> entries) {
        for (int index = 0; index < entries.size(); index++) {
            ScreenEntry entry = entries.get(index);
            jdbc.sql("""
                    insert into research.shortlist_entry
                        (shortlist_id, company_id, company_name, outcome, rank, detail)
                    values (?, ?, ?, ?, ?, ?::jsonb)
                    """)
                    .params(shortlistId, entry.companyId(), entry.companyName(), outcome.name(),
                            outcome == Judgement.Outcome.PASSED ? index + 1 : null,
                            json.writeValueAsString(new Detail(entry.reasons(), entry.score())))
                    .update();
        }
    }

    List<ShortlistSummary> summaries(int limit) {
        return jdbc.sql("""
                select * from research.shortlist order by created_at desc, position desc limit ?
                """)
                .param(limit)
                .query((rs, row) -> new ShortlistSummary(rs.getObject("id", UUID.class),
                        rs.getString("name"), rs.getObject("as_of", LocalDate.class),
                        rs.getString("scorecard_version"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    Optional<SavedShortlist> shortlist(UUID id) {
        return jdbc.sql("select * from research.shortlist where id = ?")
                .param(id)
                .query((rs, row) -> saved(rs))
                .optional();
    }

    private SavedShortlist saved(ResultSet rs) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        Map<Judgement.Outcome, List<ScreenEntry>> lists = entries(id);
        ScreenResult result = new ScreenResult(rs.getObject("as_of", LocalDate.class),
                rs.getString("scorecard_version"), rules(rs.getString("rules")),
                lists.get(Judgement.Outcome.PASSED), lists.get(Judgement.Outcome.FAILED),
                lists.get(Judgement.Outcome.NOT_JUDGED));
        return new SavedShortlist(id, rs.getString("name"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), result);
    }

    private Map<Judgement.Outcome, List<ScreenEntry>> entries(UUID shortlistId) {
        Map<Judgement.Outcome, List<ScreenEntry>> lists = new EnumMap<>(Judgement.Outcome.class);
        for (Judgement.Outcome outcome : Judgement.Outcome.values()) {
            lists.put(outcome, new ArrayList<>());
        }
        // names are sorted as they were when screened, not by the database's collation
        jdbc.sql("""
                select * from research.shortlist_entry where shortlist_id = ? order by position
                """)
                .param(shortlistId)
                .query(rs -> {
                    Detail detail = json.readValue(rs.getString("detail"), Detail.class);
                    lists.get(Judgement.Outcome.valueOf(rs.getString("outcome"))).add(
                            new ScreenEntry(rs.getObject("company_id", UUID.class),
                                    rs.getString("company_name"), detail.reasons(),
                                    detail.score()));
                });
        return lists;
    }

    private ScreenRules rules(String body) {
        return json.readValue(body, ScreenRules.class);
    }
}
