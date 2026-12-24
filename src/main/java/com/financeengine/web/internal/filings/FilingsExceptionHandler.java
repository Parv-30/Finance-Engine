package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.DocumentConflictException;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.InvalidDocumentException;
import com.financeengine.filings.api.InvalidReadException;
import com.financeengine.filings.api.InvalidSiteException;
import com.financeengine.filings.api.InvalidStatementException;
import com.financeengine.filings.api.PageNotFoundException;
import com.financeengine.filings.api.ReadConflictException;
import com.financeengine.filings.api.ReadNotFoundException;
import com.financeengine.filings.api.SiteNotPermittedException;
import com.financeengine.filings.api.StatementConflictException;
import com.financeengine.filings.api.StatementNotFoundException;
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
 * the refusals of filings, which are written to be shown.
 */
@RestControllerAdvice(assignableTypes = {SiteController.class, DocumentController.class, StatementController.class,
        ReadController.class, AccuracyController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
class FilingsExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(FilingsExceptionHandler.class);

    private static final int MAX_CAUSES = 10;

    @ExceptionHandler({InvalidSiteException.class, InvalidDocumentException.class,
            InvalidStatementException.class, InvalidReadException.class})
    ProblemDetail invalid(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler({CompanyNotFoundException.class, DocumentNotFoundException.class,
            StatementNotFoundException.class, ReadNotFoundException.class, PageNotFoundException.class})
    ProblemDetail notFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler({SiteNotPermittedException.class, DocumentConflictException.class,
            StatementConflictException.class, ReadConflictException.class})
    ProblemDetail conflict(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    // A database's message can quote a row, so only the types are logged, without messages or traces.
    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Filing request failed: {}", Stream.<Throwable>iterate(e, cause -> cause != null,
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
