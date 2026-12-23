package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.HeldRowNotAllowedException;
import com.financeengine.marketdata.api.HeldRowNotFoundException;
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
 * Errors as {@code application/problem+json}. No exception message reaches the caller, except why a
 * decision on a held row is refused, which is written for the owner.
 */
@RestControllerAdvice(assignableTypes = {NavController.class, NavHistoryController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
class NavExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(NavExceptionHandler.class);

    @ExceptionHandler(HeldRowNotFoundException.class)
    ProblemDetail notFound(HeldRowNotFoundException e) {
        return ProblemDetail.forStatus(HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(HeldRowNotAllowedException.class)
    ProblemDetail notAllowed(HeldRowNotAllowedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Request failed", e);
        return ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
