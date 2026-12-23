package com.financeengine.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.nameMatching;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.AccessTarget.CodeUnitAccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchRule;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.boot.SpringApplication;

/** Keeps test code from going around the check that stops it changing the real database. */
final class TestConnectionRule {

    private TestConnectionRule() {
    }

    static ArchRule outsideSupport(String base) {
        return noClasses()
                .that().resideOutsideOfPackage(base + ".support..")
                // By name, because class literals here would break the rule themselves.
                .should().dependOnClassesThat(opensConnections())
                .orShould().accessTargetWhere(changesWhereConnectionsComeFrom())
                .because("database tests must take connections from the application, where they are checked");
    }

    // Accesses rather than calls, so that method references count too.
    private static DescribedPredicate<JavaAccess<?>> changesWhereConnectionsComeFrom() {
        return method(SpringApplication.class, "setInitializers", Collection.class)
                .or(method(FluentConfiguration.class, "dataSource", String.class, String.class, String.class))
                // These may carry flyway.url.
                .or(method(FluentConfiguration.class, "configuration", Map.class))
                .or(method(FluentConfiguration.class, "configuration", Properties.class))
                .or(method(FluentConfiguration.class, "envVars"))
                .or(method(FluentConfiguration.class, "loadDefaultConfigurationFiles"))
                .or(method(FluentConfiguration.class, "loadDefaultConfigurationFiles", String.class))
                .or(method(ClassicConfiguration.class, "setDataSource", String.class, String.class, String.class))
                .or(method(ClassicConfiguration.class, "setUrl", String.class))
                .or(method(ClassicConfiguration.class, "configure", Map.class))
                .or(method(ClassicConfiguration.class, "configure", Properties.class))
                .or(method(ClassicConfiguration.class, "configureUsingEnvVars"));
    }

    private static DescribedPredicate<JavaAccess<?>> method(Class<?> owner, String name, Class<?>... parameters) {
        List<String> parameterNames = Arrays.stream(parameters).map(Class::getName).toList();
        return DescribedPredicate.describe(
                "use " + owner.getSimpleName() + "." + name,
                access -> access.getTarget() instanceof CodeUnitAccessTarget target
                        && target.getName().equals(name)
                        && target.getOwner().isAssignableTo(owner)
                        && target.getRawParameterTypes().stream().map(JavaClass::getName).toList()
                                .equals(parameterNames));
    }

    // assignableTo also covers subclasses, such as SingleConnectionDataSource.
    private static DescribedPredicate<JavaClass> opensConnections() {
        return assignableTo("org.springframework.jdbc.datasource.AbstractDriverBasedDataSource")
                .or(assignableTo("com.zaxxer.hikari.HikariDataSource"))
                .or(assignableTo("org.postgresql.ds.common.BaseDataSource"))
                .or(nameMatching(String.join("|",
                        "java\\.sql\\.DriverManager",
                        "org\\.springframework\\.boot\\.jdbc\\.DataSourceBuilder",
                        "com\\.zaxxer\\.hikari\\.pool\\.HikariPool",
                        "org\\.postgresql\\.Driver",
                        "org\\.postgresql\\..*DataSourceFactory",
                        "org\\.flywaydb\\.core\\.internal\\.jdbc\\.DriverDataSource")));
    }
}
