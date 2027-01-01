package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.Suggestions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/suggestions")
class SuggestionController {

    private final Suggestions suggestions;

    SuggestionController(Suggestions suggestions) {
        this.suggestions = suggestions;
    }

    @GetMapping
    SuggestionListResponse suggestions(@RequestParam ItemType type, @RequestParam(defaultValue = "20") int limit) {
        return SuggestionListResponse.of(suggestions.top(type, limit));
    }
}
