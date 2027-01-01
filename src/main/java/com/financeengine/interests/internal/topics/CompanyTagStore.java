package com.financeengine.interests.internal.topics;

import java.util.Map;
import java.util.UUID;

/** The owner's changes to the seed tags, by topic. */
interface CompanyTagStore {

    Map<UUID, Map<String, TagChange>> all();

    Map<String, TagChange> of(UUID companyId);

    /** Removes the company's earlier changes. To be called in a transaction. */
    void replace(UUID companyId, Map<String, TagChange> changes);
}
