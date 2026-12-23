package com.financeengine.engine.api;

public class UnknownWorkflowException extends RuntimeException {

    public UnknownWorkflowException(String workflowName) {
        super("No workflow is registered as " + workflowName);
    }
}
