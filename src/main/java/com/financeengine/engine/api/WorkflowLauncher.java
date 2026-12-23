package com.financeengine.engine.api;

import java.util.UUID;

public interface WorkflowLauncher {

    /**
     * Returns the existing run id if (workflowName, runKey) was already started.
     *
     * @throws UnknownWorkflowException if no workflow of this name is registered
     */
    UUID start(String workflowName, String runKey, String inputJson);
}
