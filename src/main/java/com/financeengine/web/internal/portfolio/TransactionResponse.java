package com.financeengine.web.internal.portfolio;

import static com.financeengine.web.internal.portfolio.Decimals.text;

import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import java.time.LocalDate;
import java.util.UUID;

record TransactionResponse(UUID id, UUID sipId, LocalDate dueDate, int schemeCode, TransactionKind kind,
        LocalDate tradeDate, String amount, TransactionStatus status, String units, UnitsSource unitsSource,
        String nav, LocalDate navDate, PaymentStatus payment) {

    static TransactionResponse of(Transaction row) {
        return new TransactionResponse(row.id(), row.sipId(), row.dueDate(), row.schemeCode(), row.kind(),
                row.tradeDate(), text(row.amount()), row.status(), text(row.units()), row.unitsSource(),
                text(row.nav()), row.navDate(), row.payment());
    }
}
