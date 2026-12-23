package com.financeengine.platform.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives each request a new ID, returned in {@code X-Trace-Id} and put in every log line. An incoming
 * value is ignored. Runs before security, so that refused requests have an ID too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class TraceIdFilter extends OncePerRequestFilter {

    private static final String HEADER = "X-Trace-Id";
    private static final String ATTRIBUTE = TraceIdFilter.class.getName() + ".traceId";

    private static final Logger log = LoggerFactory.getLogger(TraceIdFilter.class);

    /** The error page is a second pass through the filters, and belongs to the same request. */
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = traceIdOf(request);
        response.setHeader(HEADER, traceId);
        MDC.put(TraceContext.KEY, traceId);
        try {
            chain.doFilter(request, response);
            // Never the query string or the body, which may hold private values.
            log.info("{} {} {}", request.getMethod(), request.getRequestURI(), response.getStatus());
        } catch (IOException | ServletException | RuntimeException e) {
            // The server would log this only after the ID has been removed.
            log.error("{} {} failed", request.getMethod(), request.getRequestURI(), e);
            throw e;
        } finally {
            MDC.remove(TraceContext.KEY);
        }
    }

    private static String traceIdOf(HttpServletRequest request) {
        if (request.getAttribute(ATTRIBUTE) instanceof String traceId) {
            return traceId;
        }
        String traceId = UUID.randomUUID().toString().replace("-", "");
        request.setAttribute(ATTRIBUTE, traceId);
        return traceId;
    }
}
