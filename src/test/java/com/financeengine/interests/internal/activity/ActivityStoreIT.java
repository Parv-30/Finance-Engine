package com.financeengine.interests.internal.activity;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class ActivityStoreIT {

    private static final Instant AT = Instant.parse("2027-01-01T06:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2027, 1, 1);
    private static final ItemRef FUND = new ItemRef(ItemType.FUND, "100");

    @Autowired
    private ActivityStore store;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void activitiesAreReadBackInOrderAndRepeatsAddNothing() {
        UUID event = UUID.randomUUID();
        ItemRef company = new ItemRef(ItemType.COMPANY, UUID.randomUUID().toString());
        Activity hint = Activity.hint("banking", AT, DAY);
        Activity opened = Activity.of(Activity.Kind.OPENED, FUND, AT, DAY);
        Activity listed = Activity.shortlisted(company, AT, DAY, event);

        assertThat(store.add(hint)).isTrue();
        assertThat(store.add(opened)).isTrue();
        assertThat(store.add(opened)).isFalse();
        assertThat(store.add(listed)).isTrue();
        assertThat(store.add(listed)).isFalse();

        assertThat(store.all()).containsExactly(hint, opened, listed);
        store.removeHints();
        assertThat(store.all()).containsExactly(opened, listed);
    }

    @Test
    void theStateRowIsCreatedThenChanged() {
        var transaction = new TransactionTemplate(transactions);

        transaction.executeWithoutResult(status -> {
            assertThat(store.lock()).isEmpty();
            store.raiseRevision();
            store.replaceStrengths(Map.of("banking", new BigDecimal("6")), AT);
        });
        transaction.executeWithoutResult(status -> {
            assertThat(store.lock()).isEmpty();
            store.add(Activity.hint("banking", AT, DAY));
            store.erase(AT);
        });

        transaction.executeWithoutResult(status -> assertThat(store.lock()).contains(AT));
        assertThat(jdbc.sql("select revision from interests.state").query(Long.class).single()).isEqualTo(2);
        assertThat(store.all()).isEmpty();
        assertThat(jdbc.sql("select count(*) from interests.interest").query(Integer.class).single()).isZero();
    }
}
