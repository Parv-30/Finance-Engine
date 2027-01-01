package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.calc.FigureItem.REVENUE;
import static com.financeengine.research.internal.screen.MadeUp.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.InvalidScreenException;
import com.financeengine.research.api.RuleSet;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.api.ShortlistSummary;
import com.financeengine.research.api.Shortlists;
import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
@Import(ShortlistsIT.StandInFacts.class)
class ShortlistsIT {

    private static final ScreenRules RULES = new ScreenRules(
            Set.of(Industry.GENERAL, Industry.BANK),
            Map.of(Component.QUALITY, new BigDecimal("50")), Set.of(CompanyWarning.LOSS), true);

    /** By ISIN, so a test can set the books before knowing a company's id. */
    private static final Map<String, Books> BOOKS = new ConcurrentHashMap<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class StandInFacts {
        @Bean
        @Primary
        CompanyFacts companyFacts() {
            return (company, asOf) -> BOOKS.get(company.isins().getFirst()).facts();
        }
    }

    @Autowired
    private Shortlists shortlists;

    @Autowired
    private CompanyScores scores;

    @Autowired
    private CompanyAdmin admin;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate transaction;

    private UUID passing;

    @BeforeEach
    void seed() {
        BOOKS.clear();
        passing = company("Alpha", "XX0000000001", general());
        company("Short", "XX0000000002", general().without(Y3, REVENUE));
        Books lossMaking = general();
        lossMaking.set(Y, com.financeengine.research.internal.calc.FigureItem.PROFIT_AFTER_TAX,
                "-10");
        company("Loser", "XX0000000003", lossMaking);
    }

    private UUID company(String name, String isin, Books books) {
        BOOKS.put(isin, books);
        return admin.add(new CompanyDraft(name, Industry.GENERAL, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin(isin, null)))).id();
    }

    @Test
    void aSavedShortlistIsReadBackAsItWasScreened() {
        SavedShortlist saved = shortlists.save("  June  ", RULES, AS_OF);

        assertThat(saved.name()).isEqualTo("June");
        assertThat(saved.result()).isEqualTo(shortlists.screen(RULES, AS_OF));
        assertThat(saved.result().passed()).extracting(ScreenEntry::companyName)
                .containsExactly("Alpha");
        assertThat(saved.result().failed()).extracting(ScreenEntry::companyName)
                .containsExactly("Loser");
        assertThat(saved.result().notJudged()).extracting(ScreenEntry::companyName)
                .containsExactly("Short");
        assertThat(shortlists.shortlist(saved.id())).contains(saved);
        assertThat(jdbc.sql("select rank from research.shortlist_entry where outcome = 'PASSED'")
                .query(Integer.class).list()).containsExactly(1);
    }

    @Test
    void aSavedShortlistDoesNotChangeWhenTheFiguresDo() {
        SavedShortlist saved = shortlists.save("June", RULES, AS_OF);

        BOOKS.get("XX0000000001").set(Y, REVENUE, "2000").close = "900";
        admin.update(passing, new CompanyDraft("Renamed", Industry.BANK, ListingStatus.DELISTED,
                null, null, List.of(new CompanyIsin("XX0000000001", null))));

        assertThat(shortlists.screen(RULES, AS_OF)).isNotEqualTo(saved.result());
        assertThat(shortlists.shortlist(saved.id())).contains(saved);
    }

    @Test
    void aShortlistSavedByAnEarlierVersionIsStillRead() {
        SavedShortlist now = shortlists.save("June", RULES, AS_OF);
        UUID old = UUID.randomUUID();
        // as scorecard 1 stored it, before a score noted missing capital data or borrowed ratios
        jdbc.sql("""
                insert into research.shortlist
                    (id, name, as_of, scorecard_version, rules, created_at)
                select ?, name, as_of, '1', rules, created_at
                from research.shortlist where id = ?
                """).params(old, now.id()).update();
        jdbc.sql("""
                insert into research.shortlist_entry
                    (shortlist_id, company_id, company_name, outcome, rank, detail)
                select ?, company_id, company_name, outcome, rank,
                    detail #- '{score,capitalNotIncluded}' #- '{score,badLoansStatementId}'
                from research.shortlist_entry where shortlist_id = ? order by position
                """).params(old, now.id()).update();

        ScreenResult result = now.result();
        assertThat(shortlists.shortlist(old)).contains(new SavedShortlist(old, "June",
                now.createdAt(), new ScreenResult(AS_OF, "1", RULES, result.passed(),
                        result.failed(), result.notJudged())));
    }

    @Test
    void savingWritesTheShortlistSavedEvent() {
        SavedShortlist saved = shortlists.save("June", RULES, AS_OF);

        assertThat(jdbc.sql("""
                select event_version || ' ' || aggregate_id || ' ' || payload from engine.outbox
                where event_type = 'research.shortlist-saved'
                """).query(String.class).list())
                .containsExactly("1 " + saved.id() + " " + """
                         {"shortlistId":"%s"}""".formatted(saved.id()));
    }

    @Test
    void theEventAndTheShortlistAreUndoneTogether() {
        transaction.executeWithoutResult(status -> {
            shortlists.save("June", RULES, AS_OF);
            status.setRollbackOnly();
        });

        assertThat(shortlists.shortlists(10)).isEmpty();
        assertThat(jdbc.sql("""
                select count(*) from engine.outbox where event_type = 'research.shortlist-saved'
                """).query(Integer.class).single()).isZero();
    }

    @Test
    void theDatabaseRefusesToChangeASnapshot() {
        shortlists.save("June", RULES, AS_OF);

        for (String change : List.of(
                "update research.shortlist set name = 'x'",
                "delete from research.shortlist",
                "update research.shortlist_entry set company_name = 'x'",
                "delete from research.shortlist_entry")) {
            assertThatThrownBy(() -> jdbc.sql(change).update())
                    .isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("never changed");
        }
    }

    @Test
    void savedShortlistsAreListedNewestFirstUpToTheLimit() {
        shortlists.save("First", RULES, AS_OF);
        SavedShortlist second = shortlists.save("Second", RULES, AS_OF);

        assertThat(shortlists.shortlists(10)).extracting(ShortlistSummary::name)
                .containsExactly("Second", "First");
        assertThat(shortlists.shortlists(1)).containsExactly(new ShortlistSummary(second.id(),
                "Second", AS_OF, "2", second.createdAt()));
        assertThat(shortlists.shortlist(UUID.randomUUID())).isEmpty();
    }

    @Test
    void aRuleSetIsKept() {
        RuleSet added = shortlists.addRuleSet(" Steady ", RULES);

        assertThat(added.name()).isEqualTo("Steady");
        assertThat(shortlists.ruleSets(10)).containsExactly(added);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void aNameIsNeeded(String name) {
        assertThatThrownBy(() -> shortlists.addRuleSet(name, RULES))
                .isInstanceOf(InvalidScreenException.class);
        assertThatThrownBy(() -> shortlists.save(name, RULES, AS_OF))
                .isInstanceOf(InvalidScreenException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01"})
    void aMinimumScoreIsFromNoneToAHundred(String minimum) {
        assertThatThrownBy(() -> new ScreenRules(Set.of(),
                Map.of(Component.RISK, new BigDecimal(minimum)), Set.of(), false))
                .isInstanceOf(InvalidScreenException.class);
    }

    @Test
    void rulesADateAndALimitAreNeeded() {
        assertThatThrownBy(() -> shortlists.screen(null, AS_OF))
                .isInstanceOf(InvalidScreenException.class);
        assertThatThrownBy(() -> shortlists.screen(RULES, null))
                .isInstanceOf(InvalidScreenException.class);
        assertThatThrownBy(() -> shortlists.shortlists(0))
                .isInstanceOf(InvalidScreenException.class);
        assertThatThrownBy(() -> shortlists.ruleSets(101))
                .isInstanceOf(InvalidScreenException.class);
    }

    @Test
    void oneCompanyCanBeScored() {
        assertThat(scores.score(passing, AS_OF).orElseThrow().overall())
                .contains(new BigDecimal("72.38"));
        assertThat(scores.score(UUID.randomUUID(), AS_OF)).isEmpty();
    }
}
