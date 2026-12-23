package com.financeengine.web.internal.events;

import com.financeengine.engine.api.DeadDeliveryNotFoundException;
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
@RestControllerAdvice(assignableTypes = DeadEventController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class DeadEventExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(DeadEventExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail notFound(DeadDeliveryNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No dead delivery matches");
    }

    // Only the type is logged: a message may hold private values.
    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Request failed with {}", e.getClass().getName());
        return ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
