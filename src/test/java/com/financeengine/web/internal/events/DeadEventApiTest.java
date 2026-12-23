package com.financeengine.web.internal.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.engine.api.DeadDeliveries;
import com.financeengine.engine.api.DeadDelivery;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DeadEventApiTest {

    private static final String INTERNAL = "holding 98765.43 at jdbc:postgresql://localhost";

    @Test
    void anUnexpectedFailureSaysNothingAboutTheInside() throws Exception {
        DeadDeliveries broken = new DeadDeliveries() {
            @Override
            public List<DeadDelivery> dead(int limit) {
                throw new IllegalStateException(INTERNAL);
            }

            @Override
            public void retry(UUID eventId, String consumer) {
                throw new IllegalStateException(INTERNAL);
            }
        };
        var mvc = MockMvcBuilders.standaloneSetup(new DeadEventController(broken))
                .setControllerAdvice(new DeadEventExceptionHandler())
                .build();

        for (var request : List.of(get("/api/v1/events/dead"),
                post("/api/v1/events/dead/" + UUID.randomUUID() + "/test.first/retry"))) {
            var response = mvc.perform(request).andReturn().getResponse();

            assertThat(response.getStatus()).isEqualTo(500);
            assertThat(response.getContentType()).isEqualTo("application/problem+json");
            assertThat(response.getContentAsString()).doesNotContain("jdbc", "98765", "Exception");
        }
    }
}
