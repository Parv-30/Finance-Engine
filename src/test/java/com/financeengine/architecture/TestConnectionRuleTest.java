package com.financeengine.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * Test code gets its connections from the application, where the test database check is, so only the
 * {@code support} package may open its own or replace the initializers that install the check.
 */
class TestConnectionRuleTest {

    private static final String FIXTURE = "com.financeengine.architecture.connectionfixture";

    @Test
    void testClassesOutsideSupportOpenNoConnectionsOfTheirOwn() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
                .withImportOption(location -> !location.contains("/architecture/connectionfixture/"))
                .importPackages("com.financeengine", "com.archfixture");

        assertThat(classes.contain("com.financeengine.platform.db.ModuleMigrationIT")).isTrue();
        TestConnectionRule.outsideSupport("com.financeengine").check(classes);
    }

    @Test
    void eachWayAroundTheCheckFails() {
        JavaClasses classes = new ClassFileImporter().importPackages(FIXTURE);

        assertThatThrownBy(() -> TestConnectionRule.outsideSupport("com.financeengine").check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("UsesDriverManager")
                .hasMessageContaining("UsesSimpleDriverDataSource")
                .hasMessageContaining("UsesDataSourceBuilder")
                .hasMessageContaining("ReplacesInitializers");
    }
}
