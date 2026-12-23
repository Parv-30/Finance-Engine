package com.financeengine.web.internal.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunDetail;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunSummary;
import com.financeengine.engine.api.WorkflowSummary;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

class EngineApiProblemsTest {

    private static final String INTERNAL = "connection to jdbc:postgresql://localhost refused";

    private static class BrokenRuns implements EngineRuns {

        @Override
        public List<WorkflowSummary> workflows() {
            throw new IllegalStateException(INTERNAL);
        }

        @Override
        public List<RunSummary> runs(RunQuery query) {
            throw new IllegalArgumentException(INTERNAL);
        }

        @Override
        public Optional<RunDetail> run(UUID runId) {
            throw new IllegalStateException(INTERNAL);
        }

        @Override
        public void retry(UUID runId) {
            throw new IllegalStateException(INTERNAL);
        }
    }

    @Test
    void anUnexpectedFailureIsAProblemThatSaysNothingAboutTheInside() throws Exception {
        var mvc = MockMvcBuilders
                .standaloneSetup(new EngineController(new BrokenRuns(), (name, key, input) -> UUID.randomUUID()))
                .setControllerAdvice(new EngineExceptionHandler())
                .build();

        String run = "/api/v1/runs/00000000-0000-0000-0000-000000000001";

        for (var request : List.of(get("/api/v1/workflows"), get("/api/v1/runs"), get(run),
                post(run + "/retry"))) {
            var response = mvc.perform(request).andReturn().getResponse();

            assertThat(response.getStatus()).isEqualTo(500);
            assertThat(response.getContentType()).isEqualTo("application/problem+json");
            assertThat(response.getContentAsString()).doesNotContain("jdbc", "refused", "Exception");
        }
    }

    // An advice also takes an exception by its cause, so the first one asked decides.
    @Test
    void theGeneralHandlerDoesNotTakeAFailureFromTheEnginesHandler() throws Exception {
        EngineRuns runs = new BrokenRuns() {
            @Override
            public List<WorkflowSummary> workflows() {
                throw new IllegalStateException(INTERNAL,
                        new ResponseStatusException(HttpStatus.I_AM_A_TEAPOT, INTERNAL));
            }
        };
        var mvc = MockMvcBuilders
                .standaloneSetup(new EngineController(runs, (name, key, input) -> UUID.randomUUID()))
                .setControllerAdvice(new RefusedRequestHandler(), new EngineExceptionHandler())
                .build();

        var response = mvc.perform(get("/api/v1/workflows")).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("jdbc", "refused");
    }
}
