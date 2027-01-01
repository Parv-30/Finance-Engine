package com.financeengine.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ModuleBoundaryTest {

    private static final String BASE = "com.financeengine";

    private static JavaClasses mainClasses;

    @BeforeAll
    static void importMainClasses() {
        mainClasses = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages(BASE);
    }

    @Test
    void mainClassesAreImported() {
        assertThat(mainClasses.contain(BASE + ".FinanceEngineApplication")).isTrue();
    }

    @Test
    void modulesDependOnlyOnAllowedModules() {
        check(ModuleRules.allowedModuleDependencies(BASE));
    }

    @Test
    void modulesDoNotTouchForeignInternals() {
        check(ModuleRules.noForeignInternals(BASE));
    }

    @Test
    void apiPackagesDoNotDependOnInternals() {
        check(ModuleRules.apiIndependentOfInternals(BASE));
    }

    @Test
    void platformDependsOnNoModule() {
        check(ModuleRules.platformIndependentOfModules(BASE));
    }

    @Test
    void everyClassIsInAKnownPackage() {
        check(ModuleRules.classesInKnownPackages(BASE));
    }

    @Test
    void webHasNoDatabaseAccess() {
        check(ModuleRules.webWithoutDatabaseAccess(BASE));
    }

    @Test
    void neo4jIsUsedOnlyInTheGraphPackage() {
        check(ModuleRules.neo4jOnlyInGraph(BASE));
    }

    private static void check(ArchRule rule) {
        rule.check(mainClasses);
    }
}
