package com.financeengine.web.internal.research;

import com.financeengine.research.api.Shortlists;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/research")
class ShortlistController {

    private final Shortlists shortlists;

    ShortlistController(Shortlists shortlists) {
        this.shortlists = shortlists;
    }

    @GetMapping("/rule-sets")
    List<RuleSetResponse> ruleSets(@RequestParam(defaultValue = "20") int limit) {
        return shortlists.ruleSets(checked(limit)).stream().map(RuleSetResponse::of).toList();
    }

    @PostMapping("/rule-sets")
    @ResponseStatus(HttpStatus.CREATED)
    RuleSetResponse addRuleSet(@RequestBody Map<String, Object> body) {
        var request = ResearchRequest.of(body, "name", "rules");
        return RuleSetResponse.of(shortlists.addRuleSet(request.name(), request.rules()));
    }

    /** Nothing is stored; a POST because the rules are too much for an address. */
    @PostMapping("/screen")
    ScreenResponse screen(@RequestBody Map<String, Object> body) {
        var request = ResearchRequest.of(body, "asOf", "rules");
        return ScreenResponse.of(shortlists.screen(request.rules(), request.asOf()));
    }

    @GetMapping("/shortlists")
    List<ShortlistSummaryResponse> shortlists(@RequestParam(defaultValue = "20") int limit) {
        return shortlists.shortlists(checked(limit)).stream()
                .map(ShortlistSummaryResponse::of)
                .toList();
    }

    @PostMapping("/shortlists")
    @ResponseStatus(HttpStatus.CREATED)
    ShortlistResponse save(@RequestBody Map<String, Object> body) {
        var request = ResearchRequest.of(body, "name", "asOf", "rules");
        return ShortlistResponse.of(
                shortlists.save(request.name(), request.rules(), request.asOf()));
    }

    @GetMapping("/shortlists/{id}")
    ShortlistResponse shortlist(@PathVariable UUID id) {
        return shortlists.shortlist(id)
                .map(ShortlistResponse::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "There is no shortlist " + id));
    }

    private static int checked(int limit) {
        if (limit < 1 || limit > Shortlists.MAX_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "limit must be from 1 to " + Shortlists.MAX_LIMIT);
        }
        return limit;
    }
}
