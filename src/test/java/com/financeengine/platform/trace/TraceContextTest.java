package com.financeengine.platform.trace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class TraceContextTest {

    @AfterEach
    void clear() {
        MDC.clear();
    }

    @Test
    void runsTheBlockUnderTheGivenIdAndLeavesNoneBehind() {
        var seen = new String[1];

        TraceContext.runWith("stored-id", () -> seen[0] = MDC.get("traceId"));

        assertThat(seen[0]).isEqualTo("stored-id");
        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    void restoresThePreviousIdEvenWhenTheBlockFails() {
        MDC.put("traceId", "outer");

        assertThatThrownBy(() -> TraceContext.runWith("inner", () -> {
            throw new IllegalStateException("boom");
        })).hasMessage("boom");
        assertThat(MDC.get("traceId")).isEqualTo("outer");
    }

    @Test
    void currentIdIsEmptyOutsideATrace() {
        assertThat(TraceContext.currentId()).isEmpty();
    }

    @Test
    void newIdIs32HexCharactersAndDiffersEachTime() {
        assertThat(TraceContext.newId()).matches("[0-9a-f]{32}").isNotEqualTo(TraceContext.newId());
    }

    @Test
    void callsTheBlockUnderTheGivenIdAndReturnsItsResult() throws Exception {
        Optional<String> seen = TraceContext.callWith("stored-id", TraceContext::currentId);

        assertThat(seen).contains("stored-id");
        assertThat(TraceContext.currentId()).isEmpty();
    }

    @Test
    void callRestoresThePreviousIdAfterAnUncheckedException() {
        MDC.put("traceId", "outer");

        assertThatThrownBy(() -> TraceContext.callWith("inner", () -> {
            throw new IllegalStateException("boom");
        })).hasMessage("boom");
        assertThat(TraceContext.currentId()).contains("outer");
    }

    @Test
    void callPassesOnACheckedExceptionAndRestoresThePreviousId() {
        MDC.put("traceId", "outer");
        var failure = new IOException("boom");

        assertThatThrownBy(() -> TraceContext.callWith("inner", () -> {
            throw failure;
        })).isSameAs(failure);
        assertThat(TraceContext.currentId()).contains("outer");
    }
}
