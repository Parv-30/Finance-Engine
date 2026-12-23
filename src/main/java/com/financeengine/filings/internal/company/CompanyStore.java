package com.financeengine.filings.internal.company;

import com.financeengine.filings.api.CompanyConflictException;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.CompanyRecord;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The company rows of the filings schema. */
class CompanyStore {

    private final JdbcClient jdbc;

    CompanyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** By name; a null limit means every company. */
    List<CompanyRecord> companies(Integer limit) {
        return records(jdbc.sql("""
                select c.*, i.isin, i.from_date
                from (select * from filings.company order by name, id limit ?) c
                left join filings.company_isin i on i.company_id = c.id
                order by c.name, c.id, i.from_date nulls first, i.isin
                """)
                .param(limit));
    }

    Optional<CompanyRecord> company(UUID id) {
        return records(jdbc.sql("""
                select c.*, i.isin, i.from_date
                from filings.company c
                left join filings.company_isin i on i.company_id = c.id
                where c.id = ?
                order by i.from_date nulls first, i.isin
                """)
                .param(id))
                .stream()
                .findFirst();
    }

    void insert(UUID id, CompanyDraft company) {
        jdbc.sql("insert into filings.company (id, name, industry, status, symbol, note) values (?, ?, ?, ?, ?, ?)")
                .params(id, company.name(), company.industry().name(), company.status().name(),
                        company.symbol(), company.note())
                .update();
        insertIsins(id, company.isins());
    }

    /** False if there is no such company. Its row stays locked until the transaction ends. */
    boolean replace(UUID id, CompanyDraft company) {
        int changed = jdbc.sql("""
                update filings.company set name = ?, industry = ?, status = ?, symbol = ?, note = ?
                where id = ?
                """)
                .params(company.name(), company.industry().name(), company.status().name(),
                        company.symbol(), company.note(), id)
                .update();
        if (changed == 0) {
            return false;
        }
        jdbc.sql("delete from filings.company_isin where company_id = ?").param(id).update();
        insertIsins(id, company.isins());
        return true;
    }

    private void insertIsins(UUID companyId, List<CompanyIsin> isins) {
        for (CompanyIsin entry : isins) {
            // Inserting nothing, rather than failing, lets the message name the ISIN.
            int inserted = jdbc.sql("""
                    insert into filings.company_isin (company_id, isin, from_date) values (?, ?, ?)
                    on conflict (isin) do nothing
                    """)
                    .params(companyId, entry.isin(), entry.fromDate())
                    .update();
            if (inserted == 0) {
                throw new CompanyConflictException("Another company has the ISIN " + entry.isin());
            }
        }
    }

    private static List<CompanyRecord> records(JdbcClient.StatementSpec query) {
        Map<UUID, CompanyRecord> companies = new LinkedHashMap<>();
        query.query(rs -> {
            UUID id = rs.getObject("id", UUID.class);
            CompanyRecord company = companies.get(id);
            if (company == null) {
                company = record(id, rs);
                companies.put(id, company);
            }
            String isin = rs.getString("isin");
            if (isin != null) {
                company.isins().add(new CompanyIsin(isin, rs.getObject("from_date", LocalDate.class)));
            }
        });
        return companies.values().stream().map(CompanyStore::unmodifiable).toList();
    }

    private static CompanyRecord record(UUID id, ResultSet rs) throws SQLException {
        return new CompanyRecord(id, rs.getString("name"), Industry.valueOf(rs.getString("industry")),
                ListingStatus.valueOf(rs.getString("status")), rs.getString("symbol"), rs.getString("note"),
                new ArrayList<>());
    }

    private static CompanyRecord unmodifiable(CompanyRecord company) {
        return new CompanyRecord(company.id(), company.name(), company.industry(), company.status(),
                company.symbol(), company.note(), List.copyOf(company.isins()));
    }
}
