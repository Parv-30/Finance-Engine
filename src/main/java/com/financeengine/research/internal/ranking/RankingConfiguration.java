package com.financeengine.research.internal.ranking;

import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.research.api.FundRankings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class RankingConfiguration {

    @Bean
    FundRankings fundRankings(FundCatalogue catalogue) {
        return new RankingService(catalogue);
    }
}
