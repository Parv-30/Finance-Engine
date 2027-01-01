package com.financeengine.interests.api;

import java.util.List;

/** @param untaggedCompanies companies that cannot be suggested for lack of a topic */
public record SuggestionList(SuggestionMethod method, int untaggedCompanies, List<Suggestion> items) {

    public SuggestionList {
        items = List.copyOf(items);
    }
}
