package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.CompanyAdmin;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/companies")
class CompanyController {

    private static final int MAX_LIMIT = 500;

    private final CompanyAdmin companies;

    CompanyController(CompanyAdmin companies) {
        this.companies = companies;
    }

    @GetMapping
    List<CompanyResponse> companies(@RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be from 1 to " + MAX_LIMIT);
        }
        return companies.companies(limit).stream().map(CompanyResponse::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CompanyResponse add(@RequestBody Map<String, Object> body) {
        return CompanyResponse.of(companies.add(CompanyRequest.toAdd(body)));
    }

    @PutMapping("/{id}")
    CompanyResponse update(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        return CompanyResponse.of(companies.update(id, CompanyRequest.toReplace(body)));
    }
}
