package com.financeengine.interests.api;

import java.util.List;
import java.util.UUID;

/** The topics a company is tagged with: those of the seed file, as the owner has changed them. */
public interface CompanyTopics {

    /** @throws ItemNotFoundException if there is no such company */
    List<TopicTag> tags(UUID companyId);

    /**
     * Sets the company's topics to exactly these.
     *
     * @throws ItemNotFoundException if there is no such company
     * @throws InvalidInterestException if a topic is unknown
     */
    void replace(UUID companyId, List<String> topics);
}
