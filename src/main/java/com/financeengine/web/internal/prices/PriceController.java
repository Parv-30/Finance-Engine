package com.financeengine.web.internal.prices;

import com.financeengine.marketdata.api.PriceAdmin;
import com.financeengine.marketdata.api.PriceReview;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The price import and the owner's decisions on held lines. */
@RestController
@RequestMapping("/api/v1/prices")
class PriceController {

    private static final int MAX_LIMIT = 200;

    private final PriceAdmin admin;
    private final PriceReview review;

    PriceController(PriceAdmin admin, PriceReview review) {
        this.admin = admin;
        this.review = review;
    }

    @PostMapping("/import")
    PriceImportResponse importInbox() {
        return PriceImportResponse.of(admin.importInbox());
    }

    @GetMapping("/held")
    List<HeldPriceResponse> held(@RequestParam(defaultValue = "50") int limit) {
        return review.rows(Limits.check(limit, MAX_LIMIT)).stream().map(HeldPriceResponse::of).toList();
    }

    @PostMapping("/held/{id}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void accept(@PathVariable long id) {
        review.accept(id);
    }

    @PostMapping("/held/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reject(@PathVariable long id) {
        review.reject(id);
    }
}
