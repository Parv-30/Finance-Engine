package com.financeengine.research.internal.explain;

import com.financeengine.research.api.Explanation;
import java.util.Optional;
import java.util.UUID;

interface ExplanationStore {

    /** An explanation as kept, with the hash of the text it was written from. */
    record Stored(Explanation explanation, String factsHash) {
    }

    /** Adds nothing if this text already has one for the prompt version. */
    void save(Explanation explanation, String factsHash, String promptVersion);

    /** Newest, with {@code outOfDate} false: only the caller can tell. */
    Optional<Stored> latest(UUID companyId);
}
