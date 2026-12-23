package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavJobs;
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

    NavJobController(NavJobs jobs) {
        this.jobs = jobs;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedNavJobResponse start(@RequestBody StartNavJobRequest request) {
        if (request.kind() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "kind is required");
        }
        return new StartedNavJobResponse(jobs.start(request.kind()));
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
