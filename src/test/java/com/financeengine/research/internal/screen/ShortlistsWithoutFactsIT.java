package com.financeengine.research.internal.screen;

import static com.financeengine.research.internal.screen.MadeUp.AS_OF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.api.ScreeningUnavailableException;
import com.financeengine.research.api.Shortlists;
import com.financeengine.support.DatabaseTest;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** The application as it is until figures and prices are stored. */
@DatabaseTest
class ShortlistsWithoutFactsIT {

    private static final ScreenRules RULES = new ScreenRules(Set.of(), Map.of(), Set.of(), false);

    @Autowired
    private Shortlists shortlists;

    @Autowired
    private CompanyScores scores;

    @Test
    void screeningSaysItIsNotAvailableRatherThanAnsweringWithNothing() {
        assertThatThrownBy(() -> shortlists.screen(RULES, AS_OF))
                .isInstanceOf(ScreeningUnavailableException.class);
        assertThatThrownBy(() -> shortlists.save("June", RULES, AS_OF))
                .isInstanceOf(ScreeningUnavailableException.class);
        assertThatThrownBy(() -> scores.score(UUID.randomUUID(), AS_OF))
                .isInstanceOf(ScreeningUnavailableException.class);
        assertThat(shortlists.shortlists(10)).isEmpty();
    }

    @Test
    void ruleSetsNeedNoFigures() {
        shortlists.addRuleSet("Steady", RULES);

        assertThat(shortlists.ruleSets(10)).hasSize(1);
    }
}
