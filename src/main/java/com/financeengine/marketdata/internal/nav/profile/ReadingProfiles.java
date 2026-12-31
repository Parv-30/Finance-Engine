package com.financeengine.marketdata.internal.nav.profile;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.util.Optional;
import java.util.UUID;

/** The profiles the owner approved. One for each layout and header line. */
public interface ReadingProfiles {

    Optional<ReadingProfile> find(NavLayout layout, String headerLine);

    /**
     * Stores the profile of an approved repair, in the caller's transaction.
     *
     * @throws org.springframework.dao.DuplicateKeyException if the layout already has one for the header
     */
    void add(ReadingProfile profile, UUID repairId);
}
