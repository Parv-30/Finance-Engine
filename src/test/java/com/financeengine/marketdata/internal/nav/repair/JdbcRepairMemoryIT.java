package com.financeengine.marketdata.internal.nav.repair;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.support.DatabaseTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@DatabaseTest
class JdbcRepairMemoryIT {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void keepsAndReplacesWhatIsKnownOfAHeader() {
        var memory = new JdbcRepairMemory(jdbc);
        var first = new RepairMemory.Header(1, "a fault", List.of(), false);
        var second = new RepairMemory.Header(2, null, List.of(1, 2, 3, 4, 5, 6, 7, 8), true);

        assertThat(memory.find(NavLayout.LATEST, "a;b")).isEmpty();
        memory.save(NavLayout.LATEST, "a;b", first);
        assertThat(memory.find(NavLayout.LATEST, "a;b")).contains(first);
        memory.save(NavLayout.LATEST, "a;b", second);
        assertThat(memory.find(NavLayout.LATEST, "a;b")).contains(second);
        assertThat(memory.find(NavLayout.HISTORY, "a;b")).isEmpty();
    }
}
