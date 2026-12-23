package com.financeengine.filings.internal.company;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** What the database itself refuses. Made-up values. */
@DatabaseTest
class CompanySchemaIT {

    private static final String ALPHA = "00000000-0000-0000-0000-000000000001";
    private static final String BETA = "00000000-0000-0000-0000-000000000002";

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void seed() {
        company(ALPHA, "'Alpha'", "'GENERAL'", "'LISTED'");
        company(BETA, "'Beta'", "'BANK'", "'MERGED'");
        isin(ALPHA, "'XX0000000001'");
    }

    @Test
    void anIsinCannotBelongToTwoCompanies() {
        refused(() -> isin(BETA, "'XX0000000001'"), "company_isin_pkey");
    }

    @Test
    void aCompanyCannotBeDeleted() {
        // With and without ISINs.
        refused(() -> delete(ALPHA), "never deleted");
        refused(() -> delete(BETA), "never deleted");
        refused(() -> jdbc.sql("delete from filings.company").update(), "never deleted");

        assertThat(jdbc.sql("select count(*) from filings.company").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void anIsinNeedsACompany() {
        refused(() -> isin("00000000-0000-0000-0000-000000000009", "'XX0000000009'"), "foreign key");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "' ', 'GENERAL', 'LISTED'",
        "null, 'GENERAL', 'LISTED'",
        "'Gamma', 'OTHER', 'LISTED'",
        "'Gamma', 'GENERAL', 'GONE'",
        "'Gamma', null, 'LISTED'",
        "'Gamma', 'GENERAL', null"
    })
    void aCompanyNeedsANameAndKnownValues(String values) {
        refused(() -> jdbc.sql("insert into filings.company (id, name, industry, status) "
                + "values (gen_random_uuid(), " + values + ")").update(), "constraint");
    }

    @Test
    void anIsinMustHaveItsShape() {
        refused(() -> isin(BETA, "'XX1'"), "constraint");
    }

    private void company(String id, String name, String industry, String status) {
        jdbc.sql("insert into filings.company (id, name, industry, status) values ('" + id + "', " + name
                + ", " + industry + ", " + status + ")").update();
    }

    private void isin(String company, String isin) {
        jdbc.sql("insert into filings.company_isin (company_id, isin) values ('" + company + "', " + isin + ")")
                .update();
    }

    private void delete(String company) {
        jdbc.sql("delete from filings.company where id = '" + company + "'").update();
    }

    private static void refused(Runnable change, String reason) {
        assertThatThrownBy(change::run).isInstanceOf(DataAccessException.class).hasMessageContaining(reason);
    }
}
