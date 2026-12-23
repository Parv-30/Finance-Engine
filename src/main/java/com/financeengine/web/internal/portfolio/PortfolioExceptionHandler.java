package com.financeengine.web.internal.portfolio;

import com.financeengine.portfolio.api.InvalidPortfolioEntryException;
import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.PortfolioEntryNotFoundException;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Errors as {@code application/problem+json}. The only exception messages that reach the caller are
 * the portfolio's refusals, which are written for the owner and hold no amount.
 */
@RestControllerAdvice(assignableTypes = PortfolioController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class PortfolioExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(PortfolioExceptionHandler.class);

    private static final int MAX_CAUSES = 10;

    @ExceptionHandler
    ProblemDetail invalid(InvalidPortfolioEntryException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail notFound(PortfolioEntryNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail conflict(PortfolioConflictException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    // A database's message can quote a row, so only the types are logged, without messages or traces.
    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Portfolio request failed: {}", Stream.<Throwable>iterate(e, cause -> cause != null,
                        Throwable::getCause)
                .limit(MAX_CAUSES)
                .map(cause -> cause.getClass().getName())
                .collect(Collectors.joining(" caused by ")));
        return ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    /** Spring's own wording repeats the value that could not be converted. */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException e, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(e,
                ProblemDetail.forStatusAndDetail(status, "The request could not be read"), headers, status, request);
    }
}
