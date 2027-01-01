package com.financeengine.interests.internal.suggest;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.interests.api.CompanyTopics;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.Suggestion;
import com.financeengine.interests.api.Suggestions;
import com.financeengine.support.DatabaseTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class SuggestionsIT {

    @Autowired
    private Suggestions suggestions;

    @Autowired
    private CompanyTopics topics;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theStoredWeightsAndActivityShapeTheList() {
        UUID first = company("First Made Up Ltd", "INE000000001");
        company("Second Made Up Ltd", "INE000000002");
        jdbc.sql("insert into interests.interest (topic, strength, as_of) values ('banking', 6, now())")
                .update();
        jdbc.sql("""
                        insert into interests.activity (kind, topic, at, day)
                        values ('HINT', 'banking', now(), current_date)
                        """)
                .update();
        jdbc.sql("""
                        insert into interests.activity (kind, item_type, item_id, at, day)
                        values ('DISMISSED', 'COMPANY', ?, now(), current_date)
                        """)
                .param(first.toString())
                .update();

        List<Suggestion> items = suggestions.top(ItemType.COMPANY, 20).items();

        assertThat(items).singleElement().satisfies(item -> {
            assertThat(item.name()).isEqualTo("Second Made Up Ltd");
            assertThat(item.match()).isEqualByComparingTo("1");
            assertThat(item.reason()).contains("from your hint, 1 \"not for me\"");
        });
    }

    private UUID company(String name, String isin) {
        UUID id = companies.add(new CompanyDraft(name, Industry.BANK, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin(isin, null)))).id();
        topics.replace(id, List.of("banking"));
        return id;
    }
}
