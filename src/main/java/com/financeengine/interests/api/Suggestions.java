package com.financeengine.interests.api;

public interface Suggestions {

    /** @throws InvalidInterestException unless the limit is 1 to 20 */
    SuggestionList top(ItemType type, int limit);
}
