package com.financeengine.web.internal.prices;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.marketdata.api.CorporateAction;
import com.financeengine.marketdata.api.NewCorporateAction;
import com.financeengine.marketdata.api.PriceAdmin;
import com.financeengine.marketdata.api.SharePrices;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * A company's prices and corporate actions. The company is known to filings; prices know only ISINs,
 * so every ISIN the company has had is asked for.
 */
@RestController
@RequestMapping("/api/v1")
class CompanyPriceController {

    private static final int MAX_LIMIT = 500;
    private static final int MAX_YEAR = 9999;

    private final Companies companies;
    private final SharePrices prices;
    private final PriceAdmin admin;

    CompanyPriceController(Companies companies, SharePrices prices, PriceAdmin admin) {
        this.companies = companies;
        this.prices = prices;
        this.admin = admin;
    }

    @GetMapping("/companies/{id}/prices")
    PriceSeriesResponse prices(@PathVariable UUID id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireFourDigitYear(from);
        requireFourDigitYear(to);
        if (from.isAfter(to)) {
            throw invalid("from must not be after to");
        }
        return PriceSeriesResponse.of(prices.series(isins(id), from, to));
    }

    /** Oldest first; where there are more than the limit, the newest are kept. */
    @GetMapping("/companies/{id}/actions")
    List<CorporateActionResponse> actions(@PathVariable UUID id, @RequestParam(defaultValue = "50") int limit) {
        Limits.check(limit, MAX_LIMIT);
        List<CorporateAction> all = admin.actions(isins(id));
        return all.subList(Math.max(0, all.size() - limit), all.size()).stream()
                .map(CorporateActionResponse::of)
                .toList();
    }

    @PostMapping("/companies/{id}/actions")
    @ResponseStatus(HttpStatus.CREATED)
    CorporateActionResponse add(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        List<String> isins = isins(id);
        NewCorporateAction action = ActionRequest.read(body);
        if (!isins.contains(action.isin())) {
            throw invalid("isin must be one of the company's ISINs");
        }
        return CorporateActionResponse.of(admin.addAction(action));
    }

    @PostMapping("/actions/{id}/cancel")
    CorporateActionResponse cancel(@PathVariable long id) {
        return CorporateActionResponse.of(admin.cancelAction(id));
    }

    private List<String> isins(UUID id) {
        return companies.company(id).orElseThrow(() -> new CompanyNotFoundException(id)).isins();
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
