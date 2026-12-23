package com.financeengine.research.api;

import java.util.List;
import java.util.UUID;

/**
 * One company in one of the three lists.
 *
 * @param reasons why it failed or was not judged; empty if it passed
 */
public record ScreenEntry(UUID companyId, String companyName, List<ScreenReason> reasons,
        CompanyScore score) {

    public ScreenEntry {
        reasons = List.copyOf(reasons);
    }
}
