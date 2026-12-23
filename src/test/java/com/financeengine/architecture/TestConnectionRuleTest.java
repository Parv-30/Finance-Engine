package com.financeengine.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

    /** One class at a time, so a case that stops failing cannot hide behind the others. */
    @ParameterizedTest
    @ValueSource(strings = {
        "UsesDriverManager",
        "UsesSimpleDriverDataSource",
        "UsesDataSourceBuilder",
        "UsesDriverManagerDataSource",
        "UsesHikariDataSource",
        "UsesPostgresSimpleDataSource",
        "UsesAnotherPostgresDataSource",
        "UsesPostgresDataSourceFactory",
        "UsesPostgresDriver",
        "GivesFlywayAUrl",
        "GivesFlywayAUrlInAMap",
        "GivesFlywayAUrlInProperties",
        "GivesClassicFlywayADataSource",
        "GivesClassicFlywayAUrl",
        "UsesFlywayDataSource",
        "ConfiguresClassicFlywayFromAMap",
        "ConfiguresClassicFlywayFromProperties",
        "LoadsFlywayEnvironmentVariables",
        "LoadsFlywayDefaultFiles",
        "LoadsFlywayDefaultFilesWithAnEncoding",
        "LoadsClassicFlywayEnvironmentVariables",
        "UsesHikariPool",
        "ReferencesInitializerReplacement",
        "ReferencesFlywayUrlSetter",
        "ReplacesInitializers"
    })
    void eachWayAroundTheCheckFails(String fixture) {
        JavaClasses classes = new ClassFileImporter()
                .importPackages(FIXTURE)
                .that(JavaClass.Predicates.simpleName(fixture));

        assertThat(classes).hasSize(1);
        assertThatThrownBy(() -> TestConnectionRule.outsideSupport("com.financeengine").check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("$" + fixture);
    }
}
