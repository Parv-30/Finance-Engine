package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunNotFoundException;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.WorkflowLauncher;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Paths are logged, so they hold nothing but workflow names and run IDs. */
@RestController
@RequestMapping("/api/v1")
class EngineController {

    private static final String RUN_KEY_FIELD = "runKey";

    /** Keeps the owner's keys apart from the scheduler's {@code daily:} keys. */
    private static final String MANUAL_PREFIX = "manual:";

    private static final Pattern RUN_KEY = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private static final Pattern WORKFLOW_NAME = Pattern.compile("[A-Za-z0-9._-]{1,100}");

    private static final int MAX_LIMIT = 200;

    private final EngineRuns runs;
    private final WorkflowLauncher launcher;

    EngineController(EngineRuns runs, WorkflowLauncher launcher) {
        this.runs = runs;
        this.launcher = launcher;
    }

    @GetMapping("/workflows")
    List<WorkflowResponse> workflows() {
        return runs.workflows().stream().map(WorkflowResponse::of).toList();
    }

    // The body is read as a map so that a misspelt field or a number is refused, not dropped or converted.
    @PostMapping("/workflows/{name}/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedRunResponse start(@PathVariable String name,
            @RequestBody(required = false) Map<String, Object> body) {
        String runKey = MANUAL_PREFIX + requestedRunKey(body).orElseGet(() -> UUID.randomUUID().toString());
        return new StartedRunResponse(launcher.start(name, runKey, "{}"));
    }

    @GetMapping("/runs")
    List<RunResponse> runs(@RequestParam(required = false) String workflow,
            @RequestParam(required = false) RunStatus status,
            @RequestParam(defaultValue = "50") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw invalid("limit must be from 1 to " + MAX_LIMIT);
        }
        RunQuery query = new RunQuery(workflowFilter(workflow), Optional.ofNullable(status), limit);
        return runs.runs(query).stream().map(RunResponse::of).toList();
    }

    @GetMapping("/runs/{runId}")
    RunDetailResponse run(@PathVariable UUID runId) {
        return runs.run(runId).map(RunDetailResponse::of).orElseThrow(() -> new RunNotFoundException(runId));
    }

    @PostMapping("/runs/{runId}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void retry(@PathVariable UUID runId) {
        runs.retry(runId);
    }

    private static Optional<String> requestedRunKey(Map<String, Object> body) {
        if (body == null) {
            return Optional.empty();
        }
        if (!body.keySet().stream().allMatch(RUN_KEY_FIELD::equals)) {
            throw invalid("The body may hold only " + RUN_KEY_FIELD);
        }
        Object runKey = body.get(RUN_KEY_FIELD);
        if (runKey == null) {
            return Optional.empty();
        }
        if (runKey instanceof String text && RUN_KEY.matcher(text).matches()) {
            return Optional.of(text);
        }
        throw invalid(RUN_KEY_FIELD + " must be 1 to 64 letters, digits or hyphens");
    }

    private static Optional<String> workflowFilter(String workflow) {
        if (workflow == null || workflow.isEmpty()) {
            return Optional.empty();
        }
        if (!WORKFLOW_NAME.matcher(workflow).matches()) {
            throw invalid("workflow is not a workflow name");
        }
        return Optional.of(workflow);
    }

    private static ResponseStatusException invalid(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
