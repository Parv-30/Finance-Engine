package com.financeengine.filings.internal.company;

import static com.financeengine.filings.internal.company.CompanyChecks.checked;
import static com.financeengine.filings.internal.company.CompanyChecks.require;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.CompanyRecord;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.transaction.support.TransactionOperations;

/** Each change is one transaction. */
class JdbcCompanies implements Companies, CompanyAdmin {

    private final CompanyStore store;
    private final TransactionOperations transaction;

    JdbcCompanies(CompanyStore store, TransactionOperations transaction) {
        this.store = store;
        this.transaction = transaction;
    }

    @Override
    public List<Company> all() {
        return store.companies(null).stream().map(JdbcCompanies::company).toList();
    }

    @Override
    public Optional<Company> company(UUID id) {
        return store.company(id).map(JdbcCompanies::company);
    }

    @Override
    public List<CompanyRecord> companies(int limit) {
        require(limit > 0, "The limit must be above zero");
        return store.companies(limit);
    }

    @Override
    public CompanyRecord add(CompanyDraft company) {
        CompanyDraft draft = checked(company);
        UUID id = UUID.randomUUID();
        return transaction.execute(status -> {
            store.insert(id, draft);
            return stored(id);
        });
    }

    @Override
    public CompanyRecord update(UUID id, CompanyDraft company) {
        CompanyDraft draft = checked(company);
        return transaction.execute(status -> {
            if (!store.replace(id, draft)) {
                throw new CompanyNotFoundException(id);
            }
            return stored(id);
        });
    }

    private CompanyRecord stored(UUID id) {
        return store.company(id).orElseThrow(() -> new CompanyNotFoundException(id));
    }

    private static Company company(CompanyRecord record) {
        return new Company(record.id(), record.name(), record.industry(), record.status(),
                record.isins().stream().map(CompanyIsin::isin).toList());
    }
}
