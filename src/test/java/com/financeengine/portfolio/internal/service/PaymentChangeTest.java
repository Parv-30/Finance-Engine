package com.financeengine.portfolio.internal.service;

import static com.financeengine.portfolio.api.PaymentStatus.CONFIRMED;
import static com.financeengine.portfolio.api.PaymentStatus.FAILED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.portfolio.api.InvalidPortfolioEntryException;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionChange;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What confirming or failing a SIP payment does to its row. Made-up values. */
class PaymentChangeTest {

    private static final LocalDate DUE = LocalDate.of(2026, 11, 5);

    @Test
    void aFailedPaymentIsNotCountedAndLosesTheUnitsFromThePrice() {
        Transaction failed = JdbcPortfolio.changed(allotted(UUID.randomUUID()), payment(FAILED));

        assertThat(failed.status()).isEqualTo(TransactionStatus.SKIPPED);
        assertThat(failed.payment()).isEqualTo(FAILED);
        assertThat(failed.units()).isNull();
    }

    @Test
    void confirmingKeepsTheUnits() {
        Transaction confirmed = JdbcPortfolio.changed(allotted(UUID.randomUUID()), payment(CONFIRMED));

        assertThat(confirmed.status()).isEqualTo(TransactionStatus.ALLOTTED);
        assertThat(confirmed.payment()).isEqualTo(CONFIRMED);
        assertThat(confirmed.units()).isEqualByComparingTo("50");
    }

    @Test
    void confirmingAFailedPaymentCountsItAgain() {
        Transaction failed = JdbcPortfolio.changed(allotted(UUID.randomUUID()), payment(FAILED));

        Transaction confirmed = JdbcPortfolio.changed(failed, payment(CONFIRMED));

        // the refresh that follows works the units out again
        assertThat(confirmed.status()).isEqualTo(TransactionStatus.PENDING);
        assertThat(confirmed.payment()).isEqualTo(CONFIRMED);
    }

    @Test
    void restoringOrSkippingForgetsAnAnswerThatNoLongerFits() {
        Transaction failed = JdbcPortfolio.changed(allotted(UUID.randomUUID()), payment(FAILED));
        Transaction confirmed = JdbcPortfolio.changed(allotted(UUID.randomUUID()), payment(CONFIRMED));

        assertThat(JdbcPortfolio.changed(failed, skip(false)).payment()).isNull();
        assertThat(JdbcPortfolio.changed(confirmed, skip(true)).payment()).isNull();
        assertThat(JdbcPortfolio.changed(failed, skip(true)).payment()).isEqualTo(FAILED);
    }

    @Test
    void aFailedPaymentStaysFailedThroughACorrection() {
        Transaction failed = JdbcPortfolio.changed(allotted(UUID.randomUUID()), payment(FAILED));

        Transaction changed = JdbcPortfolio.changed(
                failed, new TransactionChange(null, new BigDecimal("6000"), null, null));

        assertThat(changed.status()).isEqualTo(TransactionStatus.SKIPPED);
        assertThat(changed.payment()).isEqualTo(FAILED);
    }

    @Test
    void onlyASipPaymentCanBeConfirmedOrFailed() {
        assertThatThrownBy(() -> JdbcPortfolio.changed(allotted(null), payment(FAILED)))
                .isInstanceOf(InvalidPortfolioEntryException.class);
    }

    private static TransactionChange payment(PaymentStatus payment) {
        return new TransactionChange(null, null, null, null, payment);
    }

    private static TransactionChange skip(boolean skipped) {
        return new TransactionChange(null, null, null, skipped);
    }

    private static Transaction allotted(UUID sipId) {
        return new Transaction(UUID.randomUUID(), sipId, sipId == null ? null : DUE, 101, TransactionKind.BUY,
                DUE, new BigDecimal("5000"), TransactionStatus.ALLOTTED, new BigDecimal("50"), UnitsSource.NAV,
                new BigDecimal("100"), DUE, null);
    }
}
