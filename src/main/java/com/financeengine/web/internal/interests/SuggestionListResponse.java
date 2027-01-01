package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.PathKind;
import com.financeengine.interests.api.Suggestion;
import com.financeengine.interests.api.SuggestionList;
import com.financeengine.interests.api.SuggestionMethod;
import java.util.List;

record SuggestionListResponse(SuggestionMethod method, int untaggedCompanies, boolean fundsLoaded,
        List<SuggestionResponse> items) {

    record PathStepResponse(PathKind kind, String label) {
    }

    record SuggestionResponse(ItemType type, String id, String name, String match, String reason,
            List<PathStepResponse> path) {

        static SuggestionResponse of(Suggestion suggestion) {
            return new SuggestionResponse(suggestion.item().type(), suggestion.item().id(), suggestion.name(),
                    suggestion.match().toPlainString(), suggestion.reason(), suggestion.path().stream()
                            .map(step -> new PathStepResponse(step.kind(), step.label()))
                            .toList());
        }
    }

    static SuggestionListResponse of(SuggestionList list) {
        return new SuggestionListResponse(list.method(), list.untaggedCompanies(), list.fundsLoaded(),
                list.items().stream().map(SuggestionResponse::of).toList());
    }
}
