package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.NewEvent;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** The payload of {@code engine.step-dead}. It carries no error text, which may hold data. */
public record StepDied(UUID runId, String stepName) {

    public static final String TYPE = "engine.step-dead";
    public static final int VERSION = 1;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static StepDied parse(String json) {
        return JSON.readValue(json, StepDied.class);
    }

    NewEvent event() {
        return new NewEvent(TYPE, VERSION, runId.toString(), JSON.writeValueAsString(this));
    }
}
