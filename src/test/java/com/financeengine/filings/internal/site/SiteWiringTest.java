package com.financeengine.filings.internal.site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.ReportNotes;
import com.financeengine.filings.api.SiteRegister;
import com.financeengine.platform.time.ClockConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** The beans of filings fit together; no database is needed to see it. */
class SiteWiringTest {

    @Configuration(proxyBeanMethods = false)
    @Import(ClockConfiguration.class)
    @ComponentScan(basePackages = "com.financeengine.filings.internal",
            excludeFilters = @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = TestConfiguration.class))
    static class Filings {
    }

    @Test
    void publishesTheRegisterTheDocumentsAndTheWorkflows() {
        new ApplicationContextRunner()
                .withUserConfiguration(Filings.class)
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
                .withBean(WorkflowLauncher.class, () -> mock(WorkflowLauncher.class))
                .withBean(EngineRuns.class, () -> mock(EngineRuns.class))
                .withBean(LanguageModel.class, () -> mock(LanguageModel.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(SiteRegister.class).hasSingleBean(Documents.class)
                            .hasSingleBean(ReportNotes.class);
                    assertThat(context.getBeansOfType(WorkflowDefinition.class).values())
                            .extracting(WorkflowDefinition::name)
                            .containsExactlyInAnyOrder("filings.collect-site", "filings.read-pdf",
                                    "filings.risk-notes");
                });
    }
}
