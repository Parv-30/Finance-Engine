package com.financeengine.ai.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRequest;
import com.financeengine.support.DatabaseTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class JdbcCallStoreIT {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private LanguageModel model;

    @Test
    void theApplicationStartsWithTheModelOff() {
        assertThat(model.state().configured()).isFalse();
        assertThatThrownBy(() -> model.ask(new ModelRequest("p", "1", "i", "t", 1)))
                .isInstanceOf(ModelNotConfiguredException.class);
    }

    @Test
    void keepsACallAndItsReply() {
        CallStore store = store();
        CallStore.NewCall call = call("hash-a", NOW);

        assertThat(store.admit(call, usage -> Optional.empty())).isEmpty();
        assertThat(store.reply("hash-a")).isEmpty();
        store.finish(call.id(), new CallStore.CallResult(CallStore.Outcome.OK, 200, 11, 7, "a reply", NOW, null));

        assertThat(store.reply("hash-a")).contains("a reply");
        assertThat(store.reply("hash-b")).isEmpty();
        assertThat(store.usage(NOW)).isEqualTo(new CallStore.Usage(1, List.of(NOW),
                List.of(new CallStore.Finished(CallStore.Outcome.OK, NOW)), null));
    }

    @Test
    void aDiscardedReplyIsNotReusedButStaysRecordedEvenIfTheCallerRollsBack() {
        CallStore store = store();
        add(store, NOW.minusSeconds(3600), CallStore.Outcome.FAILED);
        succeed(store, "hash-a", "a reply");
        succeed(store, "hash-b", "another reply");
        CallStore.Usage before = store.usage(NOW);

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            store.discard("hash-a", NOW);
            status.setRollbackOnly();
        });

        assertThat(store.reply("hash-a")).isEmpty();
        assertThat(store.usage(NOW)).isEqualTo(before);
        assertThat(store.reply("hash-b")).contains("another reply");
        succeed(store, "hash-a", "a new reply");
        assertThat(store.reply("hash-a")).contains("a new reply");
        assertThat(store.reply("hash-b")).contains("another reply");
    }

    @Test
    void countsTheDayTheLastMinuteAndTheLatestFinishedCalls() {
        CallStore store = store();
        add(store, NOW.minus(Duration.ofDays(1)), CallStore.Outcome.FAILED);
        add(store, NOW.minusSeconds(3600), CallStore.Outcome.REJECTED);
        add(store, NOW.minusSeconds(60), CallStore.Outcome.RATE_LIMITED);
        add(store, NOW.minusSeconds(30), CallStore.Outcome.FAILED);
        store.admit(call("pending", NOW.minusSeconds(1)), usage -> Optional.empty());

        CallStore.Usage usage = store.usage(NOW);

        assertThat(usage.callsToday()).isEqualTo(4);
        assertThat(usage.lastMinute()).containsExactly(NOW.minusSeconds(30), NOW.minusSeconds(1));
        assertThat(usage.latest()).extracting(CallStore.Finished::outcome).containsExactly(
                CallStore.Outcome.FAILED, CallStore.Outcome.REJECTED, CallStore.Outcome.FAILED);
    }

    @Test
    void keepsWhenACallEndedAndHowLongTheServiceAskedToWait() {
        CallStore store = store();
        CallStore.NewCall slow = call("hash-a", NOW.minusSeconds(120));
        CallStore.NewCall quick = call("hash-b", NOW.minusSeconds(100));
        CallStore.NewCall limited = call("hash-c", NOW.minusSeconds(90));
        for (CallStore.NewCall call : List.of(slow, quick, limited)) {
            store.admit(call, usage -> Optional.empty());
        }
        store.finish(slow.id(), new CallStore.CallResult(
                CallStore.Outcome.FAILED, 500, null, null, null, NOW.minusSeconds(10), null));
        store.finish(quick.id(), new CallStore.CallResult(
                CallStore.Outcome.REJECTED, 400, null, null, null, NOW.minusSeconds(99), null));
        store.finish(limited.id(), new CallStore.CallResult(
                CallStore.Outcome.RATE_LIMITED, 429, null, null, null, NOW.minusSeconds(89), NOW.plusSeconds(30)));

        assertThat(store.usage(NOW).latest()).containsExactly(
                new CallStore.Finished(CallStore.Outcome.FAILED, NOW.minusSeconds(10)),
                new CallStore.Finished(CallStore.Outcome.REJECTED, NOW.minusSeconds(99)));
        assertThat(store.usage(NOW).retryAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(store.usage(NOW.plusSeconds(30)).retryAt()).isNull();
    }

    @Test
    void aRefusedCallIsNotRecorded() {
        CallStore store = store();

        assertThat(store.admit(call("hash", NOW), usage -> Optional.of(Duration.ofSeconds(5))))
                .contains(Duration.ofSeconds(5));
        assertThat(store.usage(NOW).callsToday()).isZero();
    }

    @Test
    void callsMadeTogetherCannotPassTheLimit() throws Exception {
        CallStore store = store();
        Function<CallStore.Usage, Optional<Duration>> atMostThree =
                usage -> usage.callsToday() < 3 ? Optional.empty() : Optional.of(Duration.ofMinutes(1));
        List<Future<Optional<Duration>>> results = new ArrayList<>();

        try (var threads = Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 12; i++) {
                results.add(threads.submit(() -> store.admit(call("hash", NOW), atMostThree)));
            }
        }

        int admitted = 0;
        for (Future<Optional<Duration>> result : results) {
            admitted += result.get().isEmpty() ? 1 : 0;
        }
        assertThat(admitted).isEqualTo(3);
    }

    @Test
    void aRecordedCallSurvivesTheCallersRollback() {
        CallStore store = store();

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            store.admit(call("hash", NOW), usage -> Optional.empty());
            status.setRollbackOnly();
        });

        assertThat(store.usage(NOW).callsToday()).isEqualTo(1);
    }

    @Test
    void noRowHoldsAHintThatTheModelEchoed() throws Exception {
        try (LocalModel server = new LocalModel()) {
            server.reply("banking, because you typed solar roof secret");
            AiProperties properties = new AiProperties(true, "made-up/model", "made-up-key", server.baseUrl(),
                    3, 5, 1000, 4000, Duration.ofSeconds(5));
            var local = new GuardedLanguageModel(properties, store(), new ChatClient(properties),
                    Clock.fixed(NOW, ZoneOffset.UTC));
            ModelRequest request = new ModelRequest("interest-hint", "v1", "Name the topics.",
                    "solar roof secret", 100).withoutKeepingReply();

            assertThat(local.ask(request).text()).endsWith("solar roof secret");
        }

        assertThat(jdbc.sql("select reply = '' and discarded_at is not null from ai.model_call")
                .query(Boolean.class).list()).containsExactly(true);
        assertThat(jdbc.sql("select count(*) from ai.model_call m where m::text like '%solar roof%'")
                .query(Integer.class).single()).isZero();
    }

    @Test
    void onlyASuccessfulCallHoldsAReply() {
        CallStore store = store();
        CallStore.NewCall call = call("hash", NOW);
        store.admit(call, usage -> Optional.empty());

        assertThatThrownBy(() -> store.finish(call.id(),
                new CallStore.CallResult(CallStore.Outcome.FAILED, 500, null, null, "a reply", NOW, null)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static void succeed(CallStore store, String hash, String reply) {
        CallStore.NewCall call = call(hash, NOW);
        store.admit(call, usage -> Optional.empty());
        store.finish(call.id(), new CallStore.CallResult(CallStore.Outcome.OK, 200, 11, 7, reply, NOW, null));
    }

    private void add(CallStore store, Instant at, CallStore.Outcome outcome) {
        CallStore.NewCall call = call("hash", at);
        store.admit(call, usage -> Optional.empty());
        store.finish(call.id(), new CallStore.CallResult(outcome, null, null, null, null, at, null));
    }

    private static CallStore.NewCall call(String hash, Instant at) {
        return new CallStore.NewCall(UUID.randomUUID(), hash, "risk-notes", "made-up/model", "1", at);
    }

    private CallStore store() {
        return new JdbcCallStore(jdbc, transactions);
    }
}
