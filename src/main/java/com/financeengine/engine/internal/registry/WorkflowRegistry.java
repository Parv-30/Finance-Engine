package com.financeengine.engine.internal.registry;

import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.WorkflowDefinition;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Every registered workflow. A faulty set of definitions stops startup. */
@Component
public class WorkflowRegistry {

    private record Key(String name, int version) {
    }

    private final Map<Key, WorkflowDefinition> definitions = new HashMap<>();

    public WorkflowRegistry(List<WorkflowDefinition> published) {
        Set<String> scheduledNames = new HashSet<>();
        for (WorkflowDefinition definition : published) {
            requireSteps(definition);
            requireDistinctStepNames(definition);
            if (definition.schedule().isPresent() && !scheduledNames.add(definition.name())) {
                throw new IllegalStateException(
                        "Workflow " + definition.name() + " has more than one scheduled version");
            }
            if (definitions.put(new Key(definition.name(), definition.version()), definition) != null) {
                throw new IllegalStateException(describe(definition) + " is defined twice");
            }
        }
    }

    public Collection<WorkflowDefinition> all() {
        return List.copyOf(definitions.values());
    }

    public Optional<WorkflowDefinition> find(String name, int version) {
        return Optional.ofNullable(definitions.get(new Key(name, version)));
    }

    /** The highest registered version of this name, which new runs use. */
    public Optional<WorkflowDefinition> latest(String name) {
        return definitions.values().stream()
                .filter(definition -> definition.name().equals(name))
                .max(Comparator.comparingInt(WorkflowDefinition::version));
    }

    private static void requireSteps(WorkflowDefinition definition) {
        if (definition.steps().isEmpty()) {
            throw new IllegalStateException(describe(definition) + " has no steps");
        }
    }

    private static void requireDistinctStepNames(WorkflowDefinition definition) {
        Set<String> names = new HashSet<>();
        for (StepDefinition step : definition.steps()) {
            if (!names.add(step.name())) {
                throw new IllegalStateException(describe(definition) + " has two steps named " + step.name());
            }
        }
    }

    private static String describe(WorkflowDefinition definition) {
        return "Workflow " + definition.name() + " version " + definition.version();
    }
}
