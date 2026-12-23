package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavStatus;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/marketdata/navs")
class NavController {

    private static final int MAX_LIMIT = 200;

    private final NavStatus status;

    NavController(NavStatus status) {
        this.status = status;
    }

    @GetMapping("/summary")
    NavSummaryResponse summary() {
        return NavSummaryResponse.of(status.summary());
    }

    @GetMapping("/held")
    List<HeldNavResponse> held(@RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be from 1 to " + MAX_LIMIT);
        }
        return status.held(limit).stream().map(HeldNavResponse::of).toList();
    }
}
