package com.financeengine.web.internal.research;

import com.financeengine.research.api.CompanyScores;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/companies")
class CompanyScoreController {

    private static final int MAX_YEAR = 9999;

    private final CompanyScores scores;

    CompanyScoreController(CompanyScores scores) {
        this.scores = scores;
    }

    @GetMapping("/{id}/score")
    CompanyScoreResponse score(@PathVariable UUID id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        // The database cannot hold every year a date can be written with.
        if (asOf.getYear() < 1 || asOf.getYear() > MAX_YEAR) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "asOf must be in the years 1 to " + MAX_YEAR);
        }
        return scores.score(id, asOf)
                .map(CompanyScoreResponse::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "There is no company " + id));
    }
}
