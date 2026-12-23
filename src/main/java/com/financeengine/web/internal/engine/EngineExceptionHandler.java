package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.RunNotFailedException;
import com.financeengine.engine.api.RunNotFoundException;
import com.financeengine.engine.api.UnknownWorkflowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Errors as {@code application/problem+json}. The base class covers requests that could not be read.
 * The wording is fixed here, so no exception message reaches the caller.
 *
 * <p>Asked before {@link RefusedRequestHandler}, which would otherwise take a failure by its cause.
 */
@RestControllerAdvice(assignableTypes = EngineController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class EngineExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(EngineExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail unknownWorkflow(UnknownWorkflowException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No workflow has this name");
    }

    @ExceptionHandler
    ProblemDetail runNotFound(RunNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No run has this id");
    }

    @ExceptionHandler
    ProblemDetail runNotFailed(RunNotFailedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The run has not failed");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Request failed", e);
        return ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
