package com.financeengine.marketdata.internal.nav.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.marketdata.api.HeldReview;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class ReadingProfilesIT {

    private static final String HEADER = "Date,Code,Name,Plan,Option,Growth,Reinvestment,NAV";
    private static final ReadingProfile PROFILE = new ReadingProfile(NavLayout.HISTORY, HEADER, Separator.COMMA,
            NavDateFormat.ISO, new ReadingProfile.Columns(2, 6, 7, 3, 4, 5, 8, 1));

    @Autowired
    private ReadingProfiles profiles;

    @Autowired
    private HeldReview review;

    @Autowired
    private NavHistory history;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void findsAStoredProfileByLayoutAndHeader() {
        UUID repair = UUID.randomUUID();

        profiles.add(PROFILE, repair);

        assertThat(profiles.find(NavLayout.HISTORY, HEADER)).contains(PROFILE);
        assertThat(profiles.find(NavLayout.LATEST, HEADER)).isEmpty();
        assertThat(profiles.find(NavLayout.HISTORY, HEADER + " ")).isEmpty();
        assertThat(jdbc.queryForObject("select repair_id from marketdata.read_profile", UUID.class))
                .isEqualTo(repair);
    }

    @Test
    void keepsOneProfileForALayoutAndHeader() {
        profiles.add(PROFILE, UUID.randomUUID());

        assertThatThrownBy(() -> profiles.add(PROFILE, UUID.randomUUID()))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void theDatabaseRefusesAValueOutsideTheFixedSet() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into marketdata.read_profile (layout, header_line, separator, date_format,
                    scheme_code_column, isin_growth_column, isin_reinvestment_column, name_column,
                    plan_column, option_column, nav_column, date_column, repair_id, created_at)
                values ('LATEST', 'h', '#', 'ISO', 1, 2, 3, 4, 5, 6, 7, 8, gen_random_uuid(), now())
                """)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("check constraint");
    }

    @Test
    void aRowHeldFromAConvertedFileCanBeAccepted() {
        var loader = new NavLoader(jdbc, Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC),
                ZoneId.of("Asia/Kolkata"), new NavChecks(1, new BigDecimal("100")));
        load(loader, "aa", "2026-12-21,900001,A,P,O,,,10.5");
        load(loader, "bb", "2026-12-21,900001,A,P,O,,,10.60");
        long held = jdbc.queryForObject("select id from marketdata.nav_held", Long.class);

        review.accept(held);

        assertThat(jdbc.queryForObject(
                "select nav || ' ' || file_sha256 || ' ' || line_number from marketdata.nav", String.class))
                .isEqualTo("10.60 bb 2");
    }

    @Test
    void aLineOfAnotherLengthStillKeepsAPurchaseFromTheNextDaysPrice() {
        jdbc.update("insert into marketdata.nav_coverage (id, full_from, covered_through) "
                + "values (1, date '2026-12-01', date '2026-12-22')");
        var loader = new NavLoader(jdbc, Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC),
                ZoneId.of("Asia/Kolkata"), new NavChecks(1, new BigDecimal("100")));

        load(loader, "aa", "2026-12-10,900001,A, B,P,O,,,10\n2026-12-11,900001,A,P,O,,,11");

        assertThat(history.allotmentNav(900001, LocalDate.of(2026, 12, 10), 10)).isEmpty();
        assertThat(history.allotmentNav(900001, LocalDate.of(2026, 12, 11), 10)).isPresent();
    }

    private void load(NavLoader loader, String sha256, String line) {
        try {
            var parsed = NavParser.parse(PROFILE.layout(),
                    PROFILE.convert(new StringReader(HEADER + "\n" + line)));
            var file = new NavFile(sha256, "url", "path", 1, Instant.parse("2026-12-23T05:00:00Z"));
            var prepared = loader.prepare(file, parsed);
            transaction.executeWithoutResult(status -> prepared.writes().run());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
