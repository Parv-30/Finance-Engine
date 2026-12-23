package com.financeengine.web.internal.research;

import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.UnknownCategoryException;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/research")
class FundRankingController {

    private final FundRankings rankings;

    FundRankingController(FundRankings rankings) {
        this.rankings = rankings;
    }

    @GetMapping("/fund-rankings")
    FundRankingResponse fundRankings(@RequestParam FundGroup group,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > FundRankings.MAX_LIMIT) {
            throw invalid("limit must be from 1 to " + FundRankings.MAX_LIMIT);
        }
        try {
            return FundRankingResponse.of(
                    rankings.top(group, Optional.of(category).filter(name -> !name.isEmpty()), limit));
        } catch (UnknownCategoryException e) {
            throw invalid(e.getMessage());
        }
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
