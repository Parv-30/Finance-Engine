package com.financeengine.web.internal.portfolio;

import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.NewSip;
import com.financeengine.portfolio.api.NewTransaction;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.TransactionChange;
import com.financeengine.portfolio.api.TransactionKind;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Paths are logged, so they hold nothing but entry IDs. */
@RestController
@RequestMapping("/api/v1/portfolio")
class PortfolioController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final Portfolio portfolio;

    PortfolioController(Portfolio portfolio) {
        this.portfolio = portfolio;
    }

    @GetMapping("/sips")
    List<SipResponse> sips() {
        return portfolio.sips().stream().map(SipResponse::of).toList();
    }

    @PostMapping("/sips")
    @ResponseStatus(HttpStatus.CREATED)
    SipResponse addSip(@RequestBody Map<String, Object> body,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key) {
        var fields = RequestFields.of(body, "schemeCode", "amount", "dayOfMonth", "startDate", "endDate");
        NewSip sip = new NewSip(
                fields.required("schemeCode", fields.integer("schemeCode")),
                fields.required("amount", fields.decimal("amount")),
                fields.required("dayOfMonth", fields.integer("dayOfMonth")),
                fields.required("startDate", fields.date("startDate")),
                fields.date("endDate"),
                RequestFields.key(IDEMPOTENCY_KEY, key));
        return SipResponse.of(portfolio.addSip(sip));
    }

    @PutMapping("/sips/{id}")
    SipResponse updateSip(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        var fields = RequestFields.of(body, "amount", "endDate");
        fields.requirePresent("endDate");
        return SipResponse.of(portfolio.updateSip(id,
                fields.required("amount", fields.decimal("amount")), fields.date("endDate")));
    }

    @GetMapping("/transactions")
    List<TransactionResponse> transactions() {
        return portfolio.transactions().stream().map(TransactionResponse::of).toList();
    }

    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    TransactionResponse addTransaction(@RequestBody Map<String, Object> body,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key) {
        var fields = RequestFields.of(body, "schemeCode", "kind", "tradeDate", "amount", "units");
        NewTransaction transaction = new NewTransaction(
                fields.required("schemeCode", fields.integer("schemeCode")),
                fields.required("kind", fields.choice("kind", TransactionKind.class)),
                fields.required("tradeDate", fields.date("tradeDate")),
                fields.required("amount", fields.decimal("amount")),
                fields.decimal("units"),
                RequestFields.key(IDEMPOTENCY_KEY, key));
        return TransactionResponse.of(portfolio.addTransaction(transaction));
    }

    @PutMapping("/transactions/{id}")
    TransactionResponse updateTransaction(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        var fields = RequestFields.of(body, "tradeDate", "amount", "units", "skipped", "payment");
        TransactionChange change = new TransactionChange(fields.date("tradeDate"), fields.decimal("amount"),
                fields.decimal("units"), fields.flag("skipped"),
                fields.choice("payment", PaymentStatus.class));
        return TransactionResponse.of(portfolio.updateTransaction(id, change));
    }

    @PostMapping("/transactions/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirmPayments(@RequestBody Map<String, Object> body) {
        var fields = RequestFields.of(body, "ids");
        portfolio.confirmPayments(fields.required("ids", fields.ids("ids")));
    }

    @DeleteMapping("/transactions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteTransaction(@PathVariable UUID id) {
        portfolio.deleteTransaction(id);
    }

    @GetMapping("/entries/{id}/changes")
    List<ChangeResponse> changes(@PathVariable UUID id) {
        return portfolio.changes(id).stream().map(ChangeResponse::of).toList();
    }

    @GetMapping("/summary")
    SummaryResponse summary() {
        return SummaryResponse.of(portfolio.summary());
    }

    @GetMapping("/history")
    List<HistoryPointResponse> history() {
        return portfolio.history().stream().map(HistoryPointResponse::of).toList();
    }
}
