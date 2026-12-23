package com.financeengine.filings.internal.company;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyConflictException;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.CompanyRecord;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.InvalidCompanyException;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.support.DatabaseTest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Made-up companies and ISINs. */
@DatabaseTest
class CompaniesIT {

    private static final String FIRST = "XX0000000001";
    private static final String SECOND = "XX0000000002";
    private static final String THIRD = "XX0000000003";

    @Autowired
    private Companies companies;

    @Autowired
    private CompanyAdmin admin;

    @Test
    void anAddedCompanyKeepsWhatWasGiven() {
        CompanyRecord added = admin.add(new CompanyDraft("  Made Up Bank  ", Industry.BANK,
                ListingStatus.LISTED, "MADEUP", "a note",
                List.of(new CompanyIsin(SECOND, LocalDate.of(2024, 5, 1)), new CompanyIsin(FIRST, null))));

        assertThat(added.name()).isEqualTo("Made Up Bank");
        assertThat(added.symbol()).isEqualTo("MADEUP");
        assertThat(added.note()).isEqualTo("a note");
        // The one without a date is the oldest.
        assertThat(added.isins()).containsExactly(
                new CompanyIsin(FIRST, null), new CompanyIsin(SECOND, LocalDate.of(2024, 5, 1)));
        assertThat(admin.companies(10)).containsExactly(added);
        Company expected = new Company(added.id(), "Made Up Bank", Industry.BANK, ListingStatus.LISTED,
                List.of(FIRST, SECOND));
        assertThat(companies.company(added.id())).contains(expected);
        assertThat(companies.all()).containsExactly(expected);
    }

    @Test
    void aBlankSymbolOrNoteIsNotStored() {
        CompanyRecord added = admin.add(new CompanyDraft("Alpha", Industry.GENERAL, ListingStatus.LISTED,
                " ", "", isins(FIRST)));

        assertThat(added.symbol()).isNull();
        assertThat(added.note()).isNull();
    }

    @Test
    void companiesAreListedByNameAndTheLimitCountsCompanies() {
        admin.add(draft("Beta", THIRD));
        admin.add(draft("Alpha", FIRST, SECOND));

        assertThat(companies.all()).extracting(Company::name).containsExactly("Alpha", "Beta");
        assertThat(admin.companies(1)).singleElement()
                .satisfies(company -> assertThat(company.isins()).hasSize(2));
        assertThatThrownBy(() -> admin.companies(0)).isInstanceOf(InvalidCompanyException.class);
    }

    @Test
    void anUnknownCompanyIsNotFound() {
        assertThat(companies.company(UUID.randomUUID())).isEmpty();
        assertThatThrownBy(() -> admin.update(UUID.randomUUID(), draft("Alpha", FIRST)))
                .isInstanceOf(CompanyNotFoundException.class);
        assertThat(companies.all()).isEmpty();
    }

    @Test
    void anUpdateReplacesTheDetailsAndTheIsins() {
        UUID id = admin.add(draft("Alpha", FIRST)).id();

        CompanyRecord changed = admin.update(id, new CompanyDraft("Alpha Two", Industry.NBFC,
                ListingStatus.DELISTED, "ALPHA", "delisted", isins(FIRST, SECOND)));

        assertThat(changed.id()).isEqualTo(id);
        assertThat(admin.companies(10)).containsExactly(changed);
        assertThat(companies.company(id)).contains(new Company(id, "Alpha Two", Industry.NBFC,
                ListingStatus.DELISTED, List.of(FIRST, SECOND)));
    }

    @Test
    void anIsinBelongsToOneCompanyAndARefusedAddLeavesNothing() {
        admin.add(draft("Alpha", FIRST));

        assertThatThrownBy(() -> admin.add(draft("Beta", SECOND, FIRST)))
                .isInstanceOf(CompanyConflictException.class)
                .hasMessageContaining(FIRST);

        assertThat(companies.all()).extracting(Company::name).containsExactly("Alpha");
        // The other ISIN of the refused company is still free.
        admin.add(draft("Gamma", SECOND));
    }

    @Test
    void aRefusedUpdateChangesNothing() {
        admin.add(draft("Alpha", FIRST));
        CompanyRecord beta = admin.add(draft("Beta", SECOND));

        assertThatThrownBy(() -> admin.update(beta.id(), draft("Beta Two", FIRST)))
                .isInstanceOf(CompanyConflictException.class);

        assertThat(admin.companies(10)).contains(beta);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "XX000000001", "XX00000000012", "xx0000000001", "110000000001", "XX000000000A"})
    void anIsinMustHaveItsShape(String isin) {
        refused(draft("Alpha", isin));
    }

    @Test
    void anIncompleteCompanyIsRefused() {
        refused(null);
        refused(draft(" ", FIRST));
        refused(draft(null, FIRST));
        refused(draft("x".repeat(201), FIRST));
        refused(draft("Alpha"));
        refused(draft("Alpha", FIRST, FIRST));
        refused(new CompanyDraft("Alpha", null, ListingStatus.LISTED, null, null, isins(FIRST)));
        refused(new CompanyDraft("Alpha", Industry.GENERAL, null, null, null, isins(FIRST)));
        refused(new CompanyDraft("Alpha", Industry.GENERAL, ListingStatus.LISTED, "x".repeat(31), null,
                isins(FIRST)));
        refused(new CompanyDraft("Alpha", Industry.GENERAL, ListingStatus.LISTED, null, "x".repeat(2001),
                isins(FIRST)));
        refused(new CompanyDraft("Alpha", Industry.GENERAL, ListingStatus.LISTED, null, null, null));
        refused(new CompanyDraft("Alpha", Industry.GENERAL, ListingStatus.LISTED, null, null,
                new ArrayList<>(Arrays.asList((CompanyIsin) null))));
        assertThat(companies.all()).isEmpty();
    }

    private void refused(CompanyDraft draft) {
        assertThatThrownBy(() -> admin.add(draft)).isInstanceOf(InvalidCompanyException.class);
    }

    private static CompanyDraft draft(String name, String... isins) {
        return new CompanyDraft(name, Industry.GENERAL, ListingStatus.LISTED, null, null, isins(isins));
    }

    private static List<CompanyIsin> isins(String... isins) {
        return Arrays.stream(isins).map(isin -> new CompanyIsin(isin, null)).toList();
    }
}
