package com.financeengine.interests.api;

import java.util.List;

/**
 * @param untaggedCompanies companies that cannot be suggested for lack of a topic
 * @param fundsLoaded false while the funds' history is not loaded, so that no fund can be suggested
 */
public record SuggestionList(SuggestionMethod method, int untaggedCompanies, boolean fundsLoaded,
        List<Suggestion> items) {

    public SuggestionList {
        items = List.copyOf(items);
    }
}
