package com.financeengine.engine.internal.registry;

import com.financeengine.engine.api.RetryPolicy;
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
            definition.steps().forEach(step -> requireValid(definition, step));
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

    private static void requireValid(WorkflowDefinition definition, StepDefinition step) {
        String name = describe(definition) + " step " + step.name();
        require(step.handler() != null, name, "has no handler");
        require(step.timeout() != null && step.timeout().isPositive(), name, "needs a positive timeout");
        RetryPolicy retry = step.retry();
        require(retry != null, name, "has no retry policy");
        require(retry.maxAttempts() >= 1, name, "needs maxAttempts of at least 1");
        require(retry.initialBackoff() != null && !retry.initialBackoff().isNegative(),
                name, "needs an initialBackoff of zero or more");
        require(retry.maxBackoff() != null && retry.maxBackoff().compareTo(retry.initialBackoff()) >= 0,
                name, "needs a maxBackoff no shorter than its initialBackoff");
        require(Double.isFinite(retry.multiplier()) && retry.multiplier() >= 1,
                name, "needs a multiplier of at least 1");
    }

    private static void require(boolean valid, String step, String problem) {
        if (!valid) {
            throw new IllegalStateException(step + " " + problem);
        }
    }

    private static String describe(WorkflowDefinition definition) {
        return "Workflow " + definition.name() + " version " + definition.version();
    }
}
