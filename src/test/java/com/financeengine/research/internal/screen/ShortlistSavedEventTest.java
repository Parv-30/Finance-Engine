package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.screen.MadeUp.AS_OF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.filings.api.Companies;
import com.financeengine.research.api.InvalidScreenException;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.internal.calc.Scorecard;
import com.financeengine.research.internal.calc.StaleLimits;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionOperations;

class ShortlistSavedEventTest {

    private static final ScreenRules RULES = new ScreenRules(Set.of(), Map.of(), Set.of(), false);

    /** What was done, and whether inside the transaction. */
    private final List<String> done = new ArrayList<>();
    private final List<NewEvent> events = new ArrayList<>();
    private final ShortlistStore store = mock(ShortlistStore.class);
    private boolean inTransaction;

    private final TransactionOperations transaction = new TransactionOperations() {
        @Override
        public <T> T execute(org.springframework.transaction.support.TransactionCallback<T> work) {
            inTransaction = true;
            try {
                return work.doInTransaction(new SimpleTransactionStatus());
            } finally {
                inTransaction = false;
            }
        }
    };

    private final ShortlistService service = new ShortlistService(mock(Companies.class),
            Optional.of(new Screener(Scorecard.current(), new StaleLimits(18, 7),
                    mock(CompanyFacts.class))),
            store, transaction, event -> {
                done.add("event " + inTransaction);
                events.add(event);
            }, Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void savingPublishesTheEventInTheTransactionThatStoresTheShortlist() {
        doAnswer(call -> done.add("store " + inTransaction))
                .when(store).insert(any(SavedShortlist.class));

        SavedShortlist saved = service.save("June", RULES, AS_OF);

        assertThat(done).containsExactly("store true", "event true");
        assertThat(events).containsExactly(new NewEvent("research.shortlist-saved", 1,
                saved.id().toString(), "{\"shortlistId\":\"" + saved.id() + "\"}"));
    }

    @Test
    void aShortlistThatIsNotStoredPublishesNothing() {
        doThrow(new IllegalStateException("no database"))
                .when(store).insert(any(SavedShortlist.class));

        assertThatThrownBy(() -> service.save("June", RULES, AS_OF))
                .isInstanceOf(IllegalStateException.class);
        assertThat(events).isEmpty();
    }

    @Test
    void screeningAndARefusedSavePublishNothing() {
        service.screen(RULES, AS_OF);

        assertThatThrownBy(() -> service.save(" ", RULES, AS_OF))
                .isInstanceOf(InvalidScreenException.class);
        assertThat(events).isEmpty();
    }
}
