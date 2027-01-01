package com.financeengine.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/** The module boundaries of RFC 0001, RFC 0007 and RFC 0008, for any base package so that fixtures can be checked too. */
final class ModuleRules {

    static final List<String> MODULES =
            List.of("engine", "marketdata", "filings", "research", "portfolio", "ai", "interests", "web");

    // Changing this table needs an RFC.
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "engine", Set.of(),
            "ai", Set.of("engine"),
            "marketdata", Set.of("engine", "ai"),
            "filings", Set.of("engine", "ai"),
            "research", Set.of("engine", "marketdata", "filings", "ai"),
            "portfolio", Set.of("engine", "marketdata"),
            // Never portfolio: what the owner holds is not an input to suggestions.
            "interests", Set.of("engine", "marketdata", "filings", "research", "ai"),
            "web", Set.of("engine", "marketdata", "filings", "research", "portfolio", "interests"));

    private ModuleRules() {
    }

    static ArchRule allowedModuleDependencies(String base) {
        return forEachModule(module -> noClasses()
                .that().resideInAPackage(tree(base, module))
                .should().dependOnClassesThat().resideInAnyPackage(forbiddenFor(base, module))
                .allowEmptyShould(true));
    }

    static ArchRule noForeignInternals(String base) {
        return forEachModule(module -> noClasses()
                .that().resideInAnyPackage(packages(base, others(module), ""))
                .should().dependOnClassesThat().resideInAPackage(tree(base, module + ".internal"))
                .allowEmptyShould(true));
    }

    static ArchRule apiIndependentOfInternals(String base) {
        return noClasses()
                .that().resideInAnyPackage(packages(base, MODULES, ".api"))
                .should().dependOnClassesThat().resideInAnyPackage(packages(base, MODULES, ".internal"))
                .allowEmptyShould(true);
    }

    static ArchRule platformIndependentOfModules(String base) {
        return noClasses()
                .that().resideInAPackage(tree(base, "platform"))
                .should().dependOnClassesThat().resideInAnyPackage(packages(base, MODULES, ""))
                .allowEmptyShould(true);
    }

    static ArchRule classesInKnownPackages(String base) {
        List<String> known = new ArrayList<>();
        known.add(tree(base, "platform"));
        for (String module : MODULES) {
            known.add(tree(base, module + ".internal"));
            // web is only an entry point: nothing may depend on it, so it has no api.
            if (!module.equals("web")) {
                known.add(tree(base, module + ".api"));
            }
        }
        String applicationClass = Pattern.quote(base + ".FinanceEngineApplication") + "(\\$.*)?";
        return classes()
                .that().resideInAPackage(base + "..")
                .and().haveNameNotMatching(applicationClass)
                .and().doNotHaveSimpleName("package-info")
                .should().resideInAnyPackage(known.toArray(String[]::new))
                .allowEmptyShould(true);
    }

    static ArchRule webWithoutDatabaseAccess(String base) {
        return noClasses()
                .that().resideInAPackage(tree(base, "web"))
                .should().dependOnClassesThat()
                .resideInAnyPackage("java.sql..", "javax.sql..", "org.springframework.jdbc..")
                .allowEmptyShould(true);
    }

    static ArchRule neo4jOnlyInGraph(String base) {
        return noClasses()
                .that().resideInAPackage(base + "..")
                .and().resideOutsideOfPackage(tree(base, "interests.internal.graph"))
                .should().dependOnClassesThat().resideInAPackage("org.neo4j..")
                .allowEmptyShould(true);
    }

    private static ArchRule forEachModule(Function<String, ArchRule> rule) {
        CompositeArchRule all = CompositeArchRule.of(rule.apply(MODULES.getFirst()));
        for (String module : MODULES.subList(1, MODULES.size())) {
            all = all.and(rule.apply(module));
        }
        return all;
    }

    private static String[] forbiddenFor(String base, String module) {
        List<String> forbidden = others(module).stream()
                .filter(other -> !ALLOWED.get(module).contains(other))
                .toList();
        return packages(base, forbidden, "");
    }

    private static List<String> others(String module) {
        return MODULES.stream().filter(other -> !other.equals(module)).toList();
    }

    private static String[] packages(String base, List<String> modules, String suffix) {
        return modules.stream().map(module -> tree(base, module + suffix)).toArray(String[]::new);
    }

    private static String tree(String base, String name) {
        return base + "." + name + "..";
    }
}
