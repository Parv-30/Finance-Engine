package com.financeengine.portfolio.internal.service;

import static com.financeengine.portfolio.internal.service.PortfolioTestData.date;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.portfolio.api.NewTransaction;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Through the relay, with the default stamp duty. The context is closed afterwards, so that no relay
 * keeps running under later tests.
 */
@DatabaseTest
@TestPropertySource(properties = {"finance.engine.relay.enabled=true", "finance.engine.relay.poll=20ms"})
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class PortfolioRelayIT {

    private static final int FUND = 101;
    private static final String AMOUNT = "73519.37";

    @Autowired
    private Portfolio portfolio;

    @Autowired
    private EventPublisher publisher;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @BeforeEach
    void seed() {
        PortfolioTestData.file(jdbc);
        PortfolioTestData.scheme(jdbc, FUND);
        PortfolioTestData.coverage(jdbc, "2021-01-01", "2021-01-01");
    }

    @Test
    void aLoadedPriceAllotsAPendingRowWithStampDuty() throws InterruptedException {
        buy("10000");

        load();

        await(() -> deliveries("DONE") == 1);
        assertThat(portfolio.transactions().getFirst().units()).isEqualByComparingTo("79.996");
    }

    @Test
    void noAmountReachesLogsEventsOrDeliveryErrors(CapturedOutput output) throws InterruptedException {
        buy(AMOUNT);
        // A refused write, whose database message quotes the whole row.
        jdbc.sql("alter table portfolio.txn add constraint refuse_allotment check (status <> 'ALLOTTED')")
                .update();
        try {
            load();
            await(() -> jdbc.sql("select count(*) from engine.event_delivery where attempts > 0")
                    .query(Integer.class).single() == 1);
        } finally {
            jdbc.sql("alter table portfolio.txn drop constraint refuse_allotment").update();
        }

        assertThat(jdbc.sql("select last_error from engine.event_delivery").query(String.class).single())
                .isEqualTo("org.springframework.dao.DataIntegrityViolationException");
        assertThat(jdbc.sql("select payload::text from engine.outbox").query(String.class).list())
                .noneMatch(payload -> payload.contains("73519"));
        assertThat(output.getAll()).contains("portfolio.allot").doesNotContain("73519");
    }

    private void buy(String amount) {
        portfolio.addTransaction(new NewTransaction(
                FUND, TransactionKind.BUY, date("2021-01-01"), new BigDecimal(amount), null));
    }

    private void load() {
        transaction.executeWithoutResult(status -> {
            PortfolioTestData.price(jdbc, FUND, "2021-01-01", "125.0000");
            publisher.publish(new NewEvent("marketdata.nav-updated", 1, "abc", "{}"));
        });
    }

    private int deliveries(String status) {
        return jdbc.sql("select count(*) from engine.event_delivery where status = ?")
                .params(List.of(status)).query(Integer.class).single();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
