package com.financeengine.marketdata.internal.nav.workflow;

import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.internal.nav.fetch.AmfiNavSource;
import com.financeengine.marketdata.internal.nav.fetch.AmfiSettings;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.profile.ReadingProfiles;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(NavProperties.class)
class NavConfiguration {

    /** With the 5 second online check that may follow, this ends well inside the step's timeout. */
    static final Duration DOWNLOAD_DEADLINE = Duration.ofMinutes(2);

    @Bean
    NavSource navSource(NavProperties nav, Clock clock, ReadingProfiles profiles) {
        var settings = new AmfiSettings(nav.latestUrl(), nav.historyUrl(), nav.cacheDir(), nav.maxBytes(),
                DOWNLOAD_DEADLINE);
        return new AmfiNavSource(settings, clock, profiles);
    }

    @Bean
    NavLoader navLoader(NavProperties nav, JdbcTemplate jdbc, Clock clock) {
        return new NavLoader(jdbc, clock, nav.zone(), new NavChecks(nav.minRows(), nav.maxHeldPercent(),
                nav.maxJumpPercent(), nav.jumpMaxGapDays()));
    }

    @Bean
    WorkflowDefinition navCollectionWorkflow(NavProperties nav, NavSource source, NavLoader loader,
            JdbcTemplate jdbc, Clock clock) {
        var coverage = new NavCoverage(JdbcClient.create(jdbc));
        return new NavCollectionWorkflow(source, loader, coverage, clock, nav).definition();
    }

    @Bean
    NavStatus navStatus(JdbcClient jdbc) {
        return new JdbcNavStatus(jdbc);
    }
}
