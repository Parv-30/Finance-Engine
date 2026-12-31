package com.financeengine.web.internal.repairs;

import com.financeengine.engine.api.Repairs;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Paths are logged, so they hold nothing but repair IDs. */
@RestController
@RequestMapping("/api/v1/repairs")
class RepairController {

    private static final int MAX_LIMIT = 200;

    private final Repairs repairs;

    RepairController(Repairs repairs) {
        this.repairs = repairs;
    }

    @GetMapping
    List<RepairResponse> repairs(@RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be from 1 to " + MAX_LIMIT);
        }
        return repairs.repairs(limit).stream().map(RepairResponse::of).toList();
    }

    @PostMapping("/{id}/approve")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void approve(@PathVariable UUID id) {
        repairs.approve(id);
    }

    @PostMapping("/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(@PathVariable UUID id) {
        repairs.reject(id);
    }
}
