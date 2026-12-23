package com.financeengine.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.lang.ArchRule;
import java.util.Collection;
import org.springframework.boot.SpringApplication;

/** Keeps test code from going around the check that stops it changing the real database. */
final class TestConnectionRule {

    private TestConnectionRule() {
    }

    static ArchRule outsideSupport(String base) {
        return noClasses()
                .that().resideOutsideOfPackage(base + ".support..")
                // By name, because class literals here would break the rule themselves.
                .should().dependOnClassesThat().haveNameMatching(String.join("|",
                        "java\\.sql\\.DriverManager",
                        "org\\.springframework\\.jdbc\\.datasource\\.SimpleDriverDataSource",
                        "org\\.springframework\\.boot\\.jdbc\\.DataSourceBuilder"))
                .orShould().callMethod(SpringApplication.class, "setInitializers", Collection.class)
                .because("database tests must take connections from the application, where they are checked");
    }
}
