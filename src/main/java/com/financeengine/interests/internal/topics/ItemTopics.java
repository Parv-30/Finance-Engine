package com.financeengine.interests.internal.topics;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.marketdata.api.FundCatalogue;
import java.util.List;

/** Every link between an item and a topic, for suggestions and the graph. */
public class ItemTopics {

    private final CompanyTopicService companies;
    private final FundTopics funds;
    private final FundCatalogue catalogue;

    ItemTopics(CompanyTopicService companies, FundTopics funds, FundCatalogue catalogue) {
        this.companies = companies;
        this.funds = funds;
        this.catalogue = catalogue;
    }

    /** All the companies by name; one without tags is untagged. */
    public List<TaggedItem> companies() {
        return companies.all().entrySet().stream()
                .map(entry -> new TaggedItem(new ItemRef(ItemType.COMPANY, entry.getKey().id().toString()),
                        entry.getKey().name(), entry.getValue()))
                .toList();
    }

    /** The open-ended Direct Growth funds that have a topic, by scheme code. */
    public List<TaggedItem> funds() {
        return funds.of(catalogue.directGrowthFunds()).stream()
                .map(linked -> new TaggedItem(
                        new ItemRef(ItemType.FUND, Integer.toString(linked.fund().schemeCode())),
                        linked.fund().name(), linked.tags()))
                .toList();
    }
}
