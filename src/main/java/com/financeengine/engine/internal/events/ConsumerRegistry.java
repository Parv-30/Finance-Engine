package com.financeengine.engine.internal.events;

import com.financeengine.engine.api.EventHandler;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Every registered consumer. A consumer name used twice stops startup. */
@Component
class ConsumerRegistry {

    private final Map<String, EventHandler> byName = new LinkedHashMap<>();

    ConsumerRegistry(List<EventHandler> handlers) {
        for (EventHandler handler : handlers) {
            // The name alone says which consumer a delivery is for.
            if (byName.put(handler.consumerName(), handler) != null) {
                throw new IllegalStateException(
                        "Event consumer " + handler.consumerName() + " is registered twice");
            }
        }
    }

    List<EventHandler> consumersOf(String eventType, int eventVersion) {
        return byName.values().stream()
                .filter(handler -> handler.eventType().equals(eventType)
                        && handler.eventVersion() == eventVersion)
                .toList();
    }

    String[] names() {
        return byName.keySet().toArray(String[]::new);
    }

    EventHandler named(String consumerName) {
        return byName.get(consumerName);
    }
}
