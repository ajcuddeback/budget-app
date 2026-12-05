package com.budgetowl.idempotency.web;

import com.budgetowl.idempotency.service.IdempotencyKey;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Makes the two halves of a request inspectable for {@link IdempotencyInterceptor} (ADR-0063): the
 * body can be read twice, and the response is held back until the transaction it belongs to has
 * committed.
 *
 * <p>Only a {@code POST} or {@code PUT} carrying the header is wrapped, so a request without it —
 * every request today — goes through untouched and pays nothing. The wrapper does nothing by
 * itself: the body is buffered only if the handler turns out to be {@link Idempotent}, and the
 * response is copied to the client in {@code finally}, after the interceptor's {@code postHandle}
 * has committed.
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
        ContentCachingResponseWrapper held = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(new ReplayableRequest(request), held);
        } finally {
            held.copyBodyToResponse();
        }
    }
}
