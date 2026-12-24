package com.financeengine.web.internal.research;

import com.financeengine.research.api.SavedShortlist;
import java.time.Instant;
import java.util.UUID;

record ShortlistResponse(UUID id, String name, Instant createdAt, ScreenResponse result) {

    static ShortlistResponse of(SavedShortlist shortlist) {
        return new ShortlistResponse(shortlist.id(), shortlist.name(), shortlist.createdAt(),
                ScreenResponse.of(shortlist.result()));
    }
}
