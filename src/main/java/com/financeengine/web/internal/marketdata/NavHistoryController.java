package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavHistory;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Paths are logged, so a fund is only ever named in the query. */
@RestController
@RequestMapping("/api/v1/marketdata")
class NavHistoryController {

    private static final int MIN_TEXT = 2;
    private static final int MAX_TEXT = 100;
    private static final int MAX_YEAR = 9999;

    private final NavHistory history;

    NavHistoryController(NavHistory history) {
        this.history = history;
    }

    @GetMapping("/schemes")
    List<SchemeResponse> schemes(@RequestParam("q") String query,
            @RequestParam(defaultValue = "20") int limit) {
        String text = query.strip();
        if (text.length() < MIN_TEXT || text.length() > MAX_TEXT || text.chars().anyMatch(Character::isISOControl)) {
            throw invalid("q must be " + MIN_TEXT + " to " + MAX_TEXT + " characters");
        }
        if (limit < 1 || limit > NavHistory.MAX_SEARCH_LIMIT) {
            throw invalid("limit must be from 1 to " + NavHistory.MAX_SEARCH_LIMIT);
        }
        return history.search(text, limit).stream().map(SchemeResponse::of).toList();
    }

    @GetMapping("/navs")
    List<NavPointResponse> navs(@RequestParam int scheme,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireFourDigitYear(from);
        requireFourDigitYear(to);
        if (from.isAfter(to)) {
            throw invalid("from must not be after to");
        }
        return history.series(scheme, from, to).stream().map(NavPointResponse::of).toList();
    }

    // The database cannot hold every year a date can be written with.
    private static void requireFourDigitYear(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > MAX_YEAR) {
            throw invalid("Dates must be in the years 1 to " + MAX_YEAR);
        }
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
