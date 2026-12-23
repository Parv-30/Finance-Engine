package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobNotAllowedException;
import com.financeengine.marketdata.api.NavJobScope;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.Sip;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** A job's ID says nothing about a fund, so it can be part of the logged path. */
@RestController
@RequestMapping("/api/v1/marketdata/nav-jobs")
class NavJobController {

    private final NavJobs jobs;

    private final Portfolio portfolio;

    NavJobController(NavJobs jobs, Portfolio portfolio) {
        this.jobs = jobs;
        this.portfolio = portfolio;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedNavJobResponse start(@RequestBody StartNavJobRequest request) {
        if (request.kind() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "kind is required");
        }
        boolean directGrowth = request.scope() == NavJobScope.DIRECT_GROWTH;
        if (request.kind() != NavJobKind.BACKFILL) {
            if (directGrowth) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scope is only for a backfill");
            }
            return new StartedNavJobResponse(jobs.start(request.kind()));
        }
        UUID id = directGrowth ? jobs.startDirectGrowthBackfill() : jobs.startBackfill(earliestSipStart());
        return new StartedNavJobResponse(id);
    }

    // A backfill of held funds goes back to the first SIP and no further; the request cannot choose.
    private LocalDate earliestSipStart() {
        return portfolio.sips().stream()
                .map(Sip::startDate)
                .min(Comparator.naturalOrder())
                .orElseThrow(() -> new NavJobNotAllowedException("There is no SIP"));
    }

    @GetMapping
    List<NavJobResponse> list() {
        return jobs.jobs().stream().map(NavJobResponse::of).toList();
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void cancel(@PathVariable UUID id) {
        jobs.cancel(id);
    }
}
