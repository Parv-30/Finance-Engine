package com.financeengine.filings.internal.acceptance;

import com.financeengine.filings.internal.statement.StatementStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AcceptanceConfiguration {

    @Bean
    AutoAcceptance autoAcceptance(StatementStore store,
            @Value("${finance.filings.auto-accept-reader-version:}") String readerVersion) {
        return new AutoAcceptance(store, readerVersion);
    }
}
