package com.financeengine.engine.internal.run;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.RetryPolicy;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class BackoffTest {

    private final RetryPolicy retry = new RetryPolicy(5, Duration.ofMinutes(5), 3.0, Duration.ofHours(2));

    @Test
    void growsByTheMultiplierUpToTheMaximum() {
        assertThat(Delays.backoff(retry, 1)).isEqualTo(Duration.ofMinutes(5));
        assertThat(Delays.backoff(retry, 2)).isEqualTo(Duration.ofMinutes(15));
        assertThat(Delays.backoff(retry, 3)).isEqualTo(Duration.ofMinutes(45));
        assertThat(Delays.backoff(retry, 4)).isEqualTo(Duration.ofHours(2));
        assertThat(Delays.backoff(retry, 10_000)).isEqualTo(Duration.ofHours(2));
    }

    @Test
    void staysWithinZeroAndAYear() {
        RetryPolicy endless = new RetryPolicy(
                5, Duration.ofSeconds(Long.MAX_VALUE), 2.0, Duration.ofSeconds(Long.MAX_VALUE));
        RetryPolicy negative = new RetryPolicy(5, Duration.ofMinutes(-1), 2.0, Duration.ofHours(1));

        assertThat(Delays.backoff(endless, 3)).isEqualTo(Duration.ofDays(365));
        assertThat(Delays.backoff(negative, 3)).isEqualTo(Duration.ZERO);
    }
}
