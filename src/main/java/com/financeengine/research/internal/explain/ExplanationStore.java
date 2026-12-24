package com.financeengine.research.internal.explain;

import com.financeengine.research.api.Explanation;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface ExplanationStore {

    /** An explanation as kept, with the hash of the text it was written from. */
    record Stored(Explanation explanation, String factsHash) {
    }

    /**
     * Adds nothing if this text already has one for the prompt version, unless a newer one for
     * the company has replaced it: then it is written again and becomes the newest.
     */
    void save(Explanation explanation, String factsHash, String promptVersion);

    /** Newest, with {@code outOfDate} false: only the caller can tell. */
    Optional<Stored> latest(UUID companyId);

    /** When the newest one written from other text than this was created. */
    Optional<Instant> newestForOtherFacts(UUID companyId, String factsHash);
}
