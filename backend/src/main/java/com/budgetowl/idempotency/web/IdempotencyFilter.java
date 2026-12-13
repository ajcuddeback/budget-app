package com.budgetowl.idempotency.web;

import com.budgetowl.idempotency.service.IdempotencyKey;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Makes the two halves of a request inspectable for {@link IdempotencyInterceptor} (ADR-0063): the
 * body can be read twice, and the response is held back until the transaction it belongs to has
 * committed.
 *
 * <p>Only a {@code POST} or {@code PUT} carrying the header is wrapped, so a request without it —
 * every request today — goes through untouched and pays nothing. The wrapper does nothing by
 * itself: the body is buffered only if the handler turns out to be {@link Idempotent}, and the
 * response body is held back only for such a handler ({@link HoldableResponse} passes everything
 * straight through until the interceptor asks it to hold). What was held is sent in {@code
 * finally}, after the interceptor's {@code postHandle} has committed.
 *
 * <p>Registered after Spring Security's chain, so an unauthenticated request is refused before it
 * reaches here.
 */
final class IdempotencyFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean writes = "POST".equals(request.getMethod()) || "PUT".equals(request.getMethod());
        if (!writes || request.getHeader(IdempotencyKey.HEADER) == null) {
            chain.doFilter(request, response);
            return;
        }
        HoldableResponse held = new HoldableResponse(response);
        try {
            chain.doFilter(new ReplayableRequest(request), held);
        } finally {
            held.release();
        }
    }
}
