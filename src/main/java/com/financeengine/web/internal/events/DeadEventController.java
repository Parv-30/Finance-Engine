package com.financeengine.web.internal.events;

import com.financeengine.engine.api.DeadDeliveries;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Paths are logged, so they hold nothing but event IDs and consumer names. */
@RestController
@RequestMapping("/api/v1/events/dead")
class DeadEventController {

    private static final Pattern CONSUMER_NAME = Pattern.compile("[A-Za-z0-9._-]{1,100}");

    private static final int MAX_LIMIT = 200;

    private final DeadDeliveries deliveries;

    DeadEventController(DeadDeliveries deliveries) {
        this.deliveries = deliveries;
    }

    @GetMapping
    List<DeadEventResponse> dead(@RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw invalid("limit must be from 1 to " + MAX_LIMIT);
        }
        return deliveries.dead(limit).stream().map(DeadEventResponse::of).toList();
    }

    @PostMapping("/{eventId}/{consumer}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void retry(@PathVariable UUID eventId, @PathVariable String consumer) {
        if (!CONSUMER_NAME.matcher(consumer).matches()) {
            throw invalid("consumer is not a consumer name");
        }
        deliveries.retry(eventId, consumer);
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
