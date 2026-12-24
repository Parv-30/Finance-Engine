package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.screen.MadeUp.AS_OF;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.marketdata.api.PriceAdmin;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.api.Shortlists;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** The made-up worked example, from stored statements and prices to a score. */
@DatabaseTest
@TestPropertySource(properties = {"finance.filings.data-dir=target/facts-it",
        "finance.marketdata.price.inbox-dir=target/facts-it/prices"})
class StoredCompanyFactsIT {

    private static final Path INBOX = Path.of("target/facts-it/inbox");
    private static final Path PRICES = Path.of("target/facts-it/prices");
    private static final ScreenRules RULES = new ScreenRules(Set.of(), Map.of(), Set.of(), false);

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private StatementReview review;

    @Autowired
    private PriceAdmin priceAdmin;

    @Autowired
    private CompanyScores scores;

    @Autowired
    private Shortlists shortlists;

    @Autowired
    private JdbcClient jdbc;

    private UUID company;

    @BeforeEach
    void seed() throws IOException {
        company = companies.add(new CompanyDraft("Made Up", Industry.GENERAL, ListingStatus.LISTED,
                null, null, List.of(new CompanyIsin("XX0000000001", null)))).id();
        for (int year = 0; year < 3; year++) {
            jdbc.sql("""
                    insert into filings.document
                        (id, company_id, sha256, source, original_name, kind, status,
                         first_seen_at, stored_at)
                    values (gen_random_uuid(), ?, ?, 'INBOX', 'made-up.pdf', 'ANNUAL_REPORT',
                        'STORED', now(), now())
                    """)
                    .params(company, "a".repeat(63) + year)
                    .update();
        }
        Files.createDirectories(INBOX);
        Files.createDirectories(PRICES);
        try (InputStream sheet = StoredCompanyFactsIT.class
                .getResourceAsStream("/filings/sheet/general-example.csv")) {
            // the example gives no publication dates, so it would only be known from today
            String dated = new String(sheet.readAllBytes(), StandardCharsets.UTF_8)
                    .replaceAll("(a0,)(?=\\r?\\n|$)", "$12023-05-30")
                    .replaceAll("(a1,)(?=\\r?\\n|$)", "$12025-05-30")
                    .replaceAll("(a2,)(?=\\r?\\n|$)", "$12026-05-30");
            Files.writeString(INBOX.resolve("general.csv"), dated);
        }
        Files.writeString(PRICES.resolve("prices.csv"),
                "isin,trade_date,close,source\nXX0000000001,2026-06-30,345.60,x\n");
        review.importSheets();
        priceAdmin.importInbox();
    }

    @Test
    void theStoredExampleIsScoredAndScreened() {
        CompanyScore score = scores.score(company, AS_OF).orElseThrow();

        assertThat(score.overall()).contains(new BigDecimal("72.38"));
        assertThat(score.statementIds()).hasSize(3);
        assertThat(shortlists.screen(RULES, AS_OF).passed()).extracting(ScreenEntry::companyName)
                .containsExactly("Made Up");
        assertThat(shortlists.save("June", RULES, AS_OF).result().passed()).hasSize(1);
    }

    @Test
    void beforeTheReportCameOutItsYearIsNotUsed() {
        CompanyScore score = scores.score(company, LocalDate.of(2026, 5, 29)).orElseThrow();

        assertThat(score.periodEnd()).contains(LocalDate.of(2025, 3, 31));
        assertThat(score.price()).isEmpty();
        assertThat(score.overall()).isEmpty();
    }
}
