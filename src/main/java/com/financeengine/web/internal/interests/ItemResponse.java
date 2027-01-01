package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.InterestItem;
import com.financeengine.interests.api.ItemType;

/** A company's UUID or a fund's scheme code, flat with its name. */
record ItemResponse(ItemType type, String id, String name) {

    static ItemResponse of(InterestItem item) {
        return new ItemResponse(item.item().type(), item.item().id(), item.name());
    }
}
