package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.engine.api.Repairs;
import com.financeengine.engine.api.StepRepair;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfiles;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import com.financeengine.marketdata.internal.nav.workflow.NavProperties;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
class RepairConfiguration {

    // Enough to include every open proposal of one workflow.
    private static final int RECENT_REPAIRS = 100;

    @Bean
    StepRepair navStepRepair(NavSource source, ReadingProfiles profiles, JdbcTemplate jdbc, LanguageModel model,
            // Looked up when used, as the engine's repairs need every StepRepair.
            ObjectProvider<Repairs> repairs, Clock clock, NavProperties nav) {
        return new NavRepair(source, profiles, new JdbcStoredNavs(jdbc), new JdbcRepairMemory(jdbc), model,
                () -> repairs.stream().findFirst().map(found -> found.repairs(RECENT_REPAIRS)).orElse(List.of()),
                clock, nav.zone(), new NavChecks(nav.minRows(), nav.maxHeldPercent()));
    }
}
