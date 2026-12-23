package com.financeengine.platform.trace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
}
