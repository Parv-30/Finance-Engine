package com.financeengine.repairscore;

import com.financeengine.ai.api.ModelNotConfiguredException;
import com.financeengine.ai.api.ModelRejectedException;
import com.financeengine.ai.api.ModelUnavailableException;
import com.financeengine.engine.api.FailedStep;
import com.financeengine.engine.api.ProposedBy;
import com.financeengine.engine.api.RepairOutcome;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepRepair;
import java.io.Reader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The NAV repair with its own rules left out, so that the model's share can be scored. The reading of
 * the table, the question, the verification and the proposal are the application's own, reached by
 * reflection so that the application has no switch that leaves out its rules.
 */
final class ModelAlone implements StepRepair {

    private final StepRepair repair;
    private boolean on;

    ModelAlone(StepRepair repair) {
        this.repair = repair;
    }

    void use(boolean alone) {
        on = alone;
    }

    @Override
    public String workflow() {
        return repair.workflow();
    }

    @Override
    public Runnable apply(UUID repairId, String patchJson) {
        return repair.apply(repairId, patchJson);
    }

    @Override
    public RepairOutcome examine(FailedStep step) {
        if (!on || !step.step().startsWith("load-")) {
            return repair.examine(step);
        }
        try {
            return ask(step);
        } catch (InvocationTargetException e) {
            return refused(e.getCause());
        } catch (ReflectiveOperationException | java.io.IOException e) {
            throw new IllegalStateException("The NAV repair no longer has the shape this score reaches into", e);
        }
    }

    private static RepairOutcome refused(Throwable cause) {
        if (cause instanceof ModelUnavailableException unavailable && unavailable.retryAfter().isPositive()) {
            throw new StepDeferredException("Waiting for the model", unavailable.retryAfter());
        }
        if (cause instanceof ModelRejectedException || cause instanceof ModelNotConfiguredException) {
            return new RepairOutcome.NotRepairable("model-alone", cause.getMessage());
        }
        throw new IllegalStateException(cause);
    }

    private RepairOutcome ask(FailedStep step) throws ReflectiveOperationException, java.io.IOException {
        JsonNode input = JsonMapper.shared().readTree(step.inputJson());
        String path = input.path("path").asString("");
        String layout = step.step().equals("load-latest") ? "LATEST" : "HISTORY";
        Object source = value("source");
        Method text = accessible(Class.forName("com.financeengine.marketdata.internal.nav.fetch.NavSource")
                .getMethod("text", String.class));
        Optional<?> table;
        try (Reader reader = (Reader) text.invoke(source, path)) {
            table = (Optional<?>) method(type("TableFile"), "read").invoke(null, reader);
        }
        if (table.isEmpty()) {
            return new RepairOutcome.NotRepairable("model-alone", "The file does not look like a table of prices");
        }
        Object layoutValue = Arrays.stream(Class.forName("com.financeengine.marketdata.internal.nav.parse.NavLayout")
                        .getEnumConstants())
                .filter(one -> one.toString().equals(layout))
                .findFirst()
                .orElseThrow();
        Optional<?> columns = (Optional<?>) method(type("ModelColumns"), "ask")
                .invoke(value("model"), layoutValue, table.get());
        if (columns.isEmpty()) {
            return new RepairOutcome.NotRepairable("model-alone", "The model gave no usable answer");
        }
        Constructor<?> fault = type("NavRepair$Fault").getDeclaredConstructors()[0];
        fault.setAccessible(true);
        Object found = fault.newInstance(layoutValue, table.get(), path, date(input, "coversFrom"),
                date(input, "coversThrough"));
        return (RepairOutcome) method(type("NavRepair"), "propose")
                .invoke(repair, found, (Map<?, ?>) columns.get(), ProposedBy.MODEL);
    }

    private Object value(String name) throws ReflectiveOperationException {
        Field field = type("NavRepair").getDeclaredField(name);
        field.setAccessible(true);
        return field.get(repair);
    }

    private static LocalDate date(JsonNode input, String name) {
        String text = input.path(name).asString("");
        return text.isEmpty() ? null : LocalDate.parse(text);
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName("com.financeengine.marketdata.internal.nav.repair." + name);
    }

    // Each of these classes has one method of the name.
    private static Method method(Class<?> type, String name) {
        return accessible(Arrays.stream(type.getDeclaredMethods())
                .filter(one -> one.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(type.getSimpleName() + " has no " + name)));
    }

    private static Method accessible(Method method) {
        method.setAccessible(true);
        return method;
    }
}
