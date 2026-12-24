package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.StatementReview;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Loading statements and the owner's decisions on held ones. */
@RestController
@RequestMapping("/api/v1")
class StatementController {

    private final StatementReview statements;

    StatementController(StatementReview statements) {
        this.statements = statements;
    }

    @PostMapping("/filings/sheets-import")
    SheetImportResponse importSheets() {
        return SheetImportResponse.of(statements.importSheets());
    }

    @PostMapping("/documents/{id}/read-xbrl")
    List<StatementResponse> readXbrl(@PathVariable UUID id) {
        return statements.readXbrl(id).stream().map(StatementResponse::of).toList();
    }

    @GetMapping("/companies/{id}/statements")
    List<StatementResponse> statements(@PathVariable UUID id, @RequestParam(defaultValue = "50") int limit) {
        return statements.statements(id, Limits.check(limit)).stream().map(StatementResponse::of).toList();
    }

    @GetMapping("/statements/held")
    List<StatementResponse> held(@RequestParam(defaultValue = "50") int limit) {
        return statements.held(Limits.check(limit)).stream().map(StatementResponse::of).toList();
    }

    @PostMapping("/statements/{id}/accept")
    StatementResponse accept(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        return StatementResponse.of(statements.accept(id, FilingsRequest.requiredNote(body)));
    }

    @PostMapping("/statements/{id}/reject")
    StatementResponse reject(@PathVariable UUID id, @RequestBody(required = false) Map<String, Object> body) {
        return StatementResponse.of(statements.reject(id, FilingsRequest.note(body)));
    }
}
