package com.budgetowl.common.web;

import com.budgetowl.logs.domain.CorrelationIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Gives every request a correlation id in MDC, ahead of Spring Security, so every line it logs —
 * and the error response it may get — carries the same id (docs/features/logs.md rule 7).
 *
 * <p><b>Never one the client sends.</b> An id from a header would let a caller write what it liked
 * into the log and tie its lines to somebody else's request. It is sent back as {@code
 * X-Correlation-Id}, which is the one a person quotes.
 *
 * <p>At {@code DEBUG} (Admin → Logs, Web requests) one line per request: the method, the <b>route
 * pattern</b> (never the path, which can hold an id or a token), the status and the time taken.
 * Registered by {@code CoreConfig}; not a component, so it is ordered explicitly.
 */
public final class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";

    private static final Logger log = LoggerFactory.getLogger(CorrelationIdFilter.class);

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = CorrelationIds.fresh();
        MDC.put(CorrelationIds.MDC_KEY, id);
        response.setHeader(HEADER, id);
        long started = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            if (log.isDebugEnabled()) {
                Object pattern =
                        request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                log.debug(
                        "request done method={} route={} status={} tookMs={}",
                        request.getMethod(),
                        pattern == null ? "(no route)" : pattern,
                        response.getStatus(),
                        (System.nanoTime() - started) / 1_000_000);
            }
            MDC.remove(CorrelationIds.MDC_KEY);
            MDC.remove(CorrelationIds.HOUSEHOLD_MDC_KEY);
        }
    }
}
