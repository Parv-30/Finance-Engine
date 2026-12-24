package com.financeengine.filings.internal.accuracy;

import com.financeengine.filings.api.Accuracy;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Reads;
import com.financeengine.filings.internal.extract.ReaderRules;
import com.financeengine.filings.internal.extract.StatementReader;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.filings.internal.statement.StatementStore;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AccuracyConfiguration {

    @Bean
    Accuracy accuracy(Companies companies, Reads reads, StatementStore store,
            @Value("${finance.filings.auto-accept-reader-version:}") String switchedOnVersion) {
        // A reading of no pages says only which version the reader is.
        String current = new StatementReader(ReaderRules.load())
                .read(ReportingKind.GENERAL, LocalDate.EPOCH, "none", List.of())
                .readerVersion();
        return new MeasuredAccuracy(companies, reads, store, current, switchedOnVersion);
    }
}
