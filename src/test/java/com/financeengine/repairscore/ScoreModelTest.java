package com.financeengine.repairscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.ai.api.ModelRequest;
import org.junit.jupiter.api.Test;

class ScoreModelTest {

    private final ScoreModel.Scripted scripted = new ScoreModel.Scripted();

    @Test
    void remembersThatTheCapRefusedACall() {
        ScoreModel.Real real = new ScoreModel.Real(scripted, 0);
        for (int i = 0; i < 30; i++) {
            real.ask(request("header " + i));
        }
        real.ask(request("header 0"));
        assertThat(real.capHit()).isFalse();
        assertThat(real.unanswered()).isZero();

        assertThatThrownBy(() -> real.ask(request("one more"))).hasMessageContaining("30 calls");

        assertThat(real.capHit()).isTrue();
        assertThat(real.unanswered()).isEqualTo(1);
    }

    @Test
    void countsACallTheModelDidNotAnswer() {
        ScoreModel off = new ScoreModel();
        ScoreModel.Real real = new ScoreModel.Real(off, 0);

        assertThatThrownBy(() -> real.ask(request("header"))).hasMessageContaining("AI is off");

        assertThat(real.unanswered()).isEqualTo(1);
        assertThat(real.capHit()).isFalse();
    }

    private static ModelRequest request(String text) {
        return new ModelRequest("score", "1", "Name the columns.", text, 100);
    }
}
