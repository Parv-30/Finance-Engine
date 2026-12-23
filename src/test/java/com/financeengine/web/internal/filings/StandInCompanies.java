package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Remembers what it was asked, and answers with what it was given. */
class StandInCompanies implements CompanyAdmin {

    static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;
    CompanyRecord stored;

    @Override
    public List<CompanyRecord> companies(int limit) {
        take(limit);
        return stored == null ? List.of() : List.of(stored);
    }

    @Override
    public CompanyRecord add(CompanyDraft company) {
        take(company);
        return record(ID, company);
    }

    @Override
    public CompanyRecord update(UUID id, CompanyDraft company) {
        take(id);
        take(company);
        return record(id, company);
    }

    private void take(Object value) {
        if (failure != null) {
            throw failure;
        }
        received.add(value);
    }

    private static CompanyRecord record(UUID id, CompanyDraft company) {
        return new CompanyRecord(id, company.name(), company.industry(), company.status(), company.symbol(),
                company.note(), company.isins());
    }
}
