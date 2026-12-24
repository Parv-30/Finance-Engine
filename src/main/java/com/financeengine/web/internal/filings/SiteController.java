package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.SiteRegister;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/companies/{id}/site")
class SiteController {

    private final SiteRegister sites;

    SiteController(SiteRegister sites) {
        this.sites = sites;
    }

    @GetMapping
    SiteResponse site(@PathVariable UUID id) {
        return sites.site(id)
                .map(SiteResponse::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "The company has no site entry"));
    }

    @PutMapping
    SiteResponse save(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        return SiteResponse.of(sites.save(id, FilingsRequest.site(body)));
    }

    @PostMapping("/collect")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedCollectionResponse collect(@PathVariable UUID id) {
        return new StartedCollectionResponse(sites.collect(id));
    }
}
