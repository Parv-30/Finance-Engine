package com.financeengine.interests.internal.topics;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.interests.api.CompanyTopics;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.TopicTag;
import com.financeengine.support.DatabaseTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class CompanyTopicsIT {

    @Autowired
    private CompanyTopics topics;

    @Autowired
    private ItemTopics items;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theOwnersTagsAreStoredAndAnnounced() {
        UUID id = companies.add(new CompanyDraft("Made Up Ltd", Industry.GENERAL, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin("INE000000001", null)))).id();

        topics.replace(id, List.of("banking", "telecom"));
        topics.replace(id, List.of("telecom"));

        assertThat(topics.tags(id)).extracting(TopicTag::topic).containsExactly("telecom");
        assertThat(items.companies()).singleElement().satisfies(company -> {
            assertThat(company.item().type()).isEqualTo(ItemType.COMPANY);
            assertThat(company.item().id()).isEqualTo(id.toString());
            assertThat(company.tags()).extracting(TopicTag::topic).containsExactly("telecom");
        });
        assertThat(jdbc.sql("select count(*) from engine.outbox where event_type = 'interests.changed'")
                .query(Integer.class).single()).isEqualTo(2);
    }
}
