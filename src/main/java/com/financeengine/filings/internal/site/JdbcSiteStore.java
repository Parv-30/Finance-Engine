package com.financeengine.filings.internal.site;

import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcSiteStore implements SiteStore {

    private final JdbcClient jdbc;

    JdbcSiteStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Site> site(UUID companyId) {
        return query("select * from filings.site where company_id = ?", companyId);
    }

    @Override
    public Optional<Site> forUpdate(UUID companyId) {
        return query("select * from filings.site where company_id = ? for update", companyId);
    }

    @Override
    public void save(Site site) {
        jdbc.sql("""
                insert into filings.site (company_id, listing_url, document_hosts, terms_url, terms_read_on,
                    terms_note, verdict, risk_accepted_on, state, blocked_reason)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (company_id) do update set
                    listing_url = excluded.listing_url, document_hosts = excluded.document_hosts,
                    terms_url = excluded.terms_url, terms_read_on = excluded.terms_read_on,
                    terms_note = excluded.terms_note, verdict = excluded.verdict,
                    risk_accepted_on = excluded.risk_accepted_on, state = excluded.state,
                    blocked_reason = excluded.blocked_reason
                """)
                .params(site.companyId(), site.listingUrl(), String.join(" ", site.documentHosts()),
                        site.termsUrl(), site.termsReadOn(), site.termsNote(),
                        site.verdict() == null ? null : site.verdict().name(), site.riskAcceptedOn(),
                        site.state().name(), site.blockedReason())
                .update();
    }

    @Override
    public void block(UUID companyId, String reason) {
        jdbc.sql("update filings.site set state = 'BLOCKED', blocked_reason = ? where company_id = ?")
                .params(reason, companyId)
                .update();
    }

    private Optional<Site> query(String sql, UUID companyId) {
        return jdbc.sql(sql).param(companyId).query((rs, row) -> record(rs)).optional();
    }

    private static Site record(ResultSet rs) throws SQLException {
        String hosts = rs.getString("document_hosts");
        String verdict = rs.getString("verdict");
        return new Site(rs.getObject("company_id", UUID.class), rs.getString("listing_url"),
                hosts.isEmpty() ? List.of() : Arrays.asList(hosts.split(" ")), rs.getString("terms_url"),
                rs.getObject("terms_read_on", LocalDate.class), rs.getString("terms_note"),
                verdict == null ? null : SiteVerdict.valueOf(verdict),
                rs.getObject("risk_accepted_on", LocalDate.class), SiteState.valueOf(rs.getString("state")),
                rs.getString("blocked_reason"));
    }
}
