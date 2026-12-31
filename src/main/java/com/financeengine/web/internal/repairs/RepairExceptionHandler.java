package com.financeengine.web.internal.repairs;

import com.financeengine.engine.api.RepairNotFoundException;
import com.financeengine.engine.api.RepairNotOpenException;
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
 * Errors as {@code application/problem+json}, with wording fixed here so that no exception message
 * reaches the caller.
 */
@RestControllerAdvice(assignableTypes = RepairController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class RepairExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(RepairExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail notFound(RepairNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No repair has this id");
    }

    @ExceptionHandler
    ProblemDetail notOpen(RepairNotOpenException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The repair is not waiting for a decision");
    }

    // Only the type is logged: a message may hold what a patch or a file held.
    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Request failed with {}", e.getClass().getName());
        return ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
