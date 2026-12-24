package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.Accuracy;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** How well the report reader does against XBRL. */
@RestController
@RequestMapping("/api/v1")
class AccuracyController {

    private final Accuracy accuracy;

    AccuracyController(Accuracy accuracy) {
        this.accuracy = accuracy;
    }

    @GetMapping("/filings/accuracy")
    AccuracyResponse accuracy() {
        return AccuracyResponse.of(accuracy.report());
    }
}
