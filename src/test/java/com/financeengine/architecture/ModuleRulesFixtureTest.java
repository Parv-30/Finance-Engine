package com.financeengine.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** Shows that each rule fails on deliberately wrong classes, so none passes by matching nothing. */
class ModuleRulesFixtureTest {

    private static final String FIXTURES = "com.archfixture.";

    @Test
    void moduleDependencyOutsideTheTableFails() {
        assertThat(failure("moduledependency", ModuleRules::allowedModuleDependencies))
                .contains("UsesMarketdata");
    }

    @Test
    void portfolioUsingAiFails() {
        assertThat(failure("portfolioai", ModuleRules::allowedModuleDependencies))
                .contains("PortfolioUsesAi");
    }

    @Test
    void aiUsingPortfolioFails() {
        assertThat(failure("aiportfolio", ModuleRules::allowedModuleDependencies))
                .contains("AiUsesPortfolio");
    }

    @Test
    void webUsingAiFails() {
        assertThat(failure("webai", ModuleRules::allowedModuleDependencies))
                .contains("WebUsesAi");
    }

    @Test
    void marketdataUsingPortfolioFails() {
        assertThat(failure("marketdataportfolio", ModuleRules::allowedModuleDependencies))
                .contains("MarketdataUsesPortfolio");
    }

    @Test
    void interestsUsingPortfolioFails() {
        assertThat(failure("interestsportfolio", ModuleRules::allowedModuleDependencies))
                .contains("InterestsUsesPortfolio");
    }

    @Test
    void anotherModuleUsingInterestsFails() {
        assertThat(failure("researchinterests", ModuleRules::allowedModuleDependencies))
                .contains("ResearchUsesInterests");
    }

    @Test
    void neo4jOutsideTheGraphPackageFails() {
        assertThat(failure("neo4joutside", ModuleRules::neo4jOnlyInGraph))
                .contains("TopicsUsesNeo4j", "WebUsesNeo4j");
    }

    @Test
    void useOfForeignInternalFails() {
        assertThat(failure("foreigninternal", ModuleRules::noForeignInternals))
                .contains("UsesQuoteStore");
    }

    @Test
    void apiUsingItsOwnInternalFails() {
        assertThat(failure("apiinternal", ModuleRules::apiIndependentOfInternals))
                .contains("LeaksScheduler");
    }

    @Test
    void platformUsingAModuleFails() {
        assertThat(failure("platformdependency", ModuleRules::platformIndependentOfModules))
                .contains("UsesLauncher");
    }

    @Test
    void classOutsideKnownPackagesFails() {
        assertThat(failure("placement", ModuleRules::classesInKnownPackages))
                .contains("InUnknownPackage", "InModuleRoot", "InWebApi", "LooseInBase")
                .doesNotContain(
                        "PlacedIn",
                        "Class <com.archfixture.placement.engine.package-info>",
                        "Class <com.archfixture.placement.FinanceEngineApplication>");
    }

    @Test
    void databaseAccessFromWebFails() {
        assertThat(failure("webjdbc", ModuleRules::webWithoutDatabaseAccess))
                .contains("UsesConnection", "UsesDataSource", "UsesJdbcClient");
    }

    @Test
    void dependenciesPermittedByTheTablePassEveryRule() {
        String base = FIXTURES + "allowed";
        JavaClasses classes = new ClassFileImporter().importPackages(base);
        List<ArchRule> rules = List.of(
                ModuleRules.allowedModuleDependencies(base),
                ModuleRules.noForeignInternals(base),
                ModuleRules.apiIndependentOfInternals(base),
                ModuleRules.platformIndependentOfModules(base),
                ModuleRules.classesInKnownPackages(base),
                ModuleRules.webWithoutDatabaseAccess(base),
                ModuleRules.neo4jOnlyInGraph(base));

        assertThat(classes).isNotEmpty();
        rules.forEach(rule -> rule.check(classes));
    }

    private static String failure(String fixture, Function<String, ArchRule> rule) {
        String base = FIXTURES + fixture;
        JavaClasses classes = new ClassFileImporter().importPackages(base);
        AssertionError error = catchThrowableOfType(
                AssertionError.class, () -> rule.apply(base).check(classes));
        assertThat(error).as("rule should fail on %s", base).isNotNull();
        return error.getMessage();
    }
}
