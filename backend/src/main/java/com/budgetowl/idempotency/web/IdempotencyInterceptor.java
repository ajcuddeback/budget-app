package com.budgetowl.idempotency.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.idempotency.service.IdempotencyKey;
import com.budgetowl.idempotency.service.IdempotencyService;
import com.budgetowl.idempotency.service.IdempotencyService.Claim;
import com.budgetowl.idempotency.service.IdempotencyService.Outcome;
import com.budgetowl.idempotency.service.IdempotencyService.Proceed;
import com.budgetowl.idempotency.service.IdempotencyService.Replay;
import com.budgetowl.idempotency.service.RequestFingerprint;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.WebUtils;

/**
 * Retry-safe money writes (ADR-0063): for a handler marked {@link Idempotent} that was sent an
 * {@code Idempotency-Key}, claims the key and runs the handler in one database transaction.
 *
 * <ol>
 *   <li>{@code preHandle} — validates the header, fingerprints the request, and asks {@link
 *       IdempotencyService#begin}. A repeat of the same request is answered here from the stored
 *       response, with {@code Idempotent-Replayed: true}, and the handler never runs. The same key
 *       on a different request is a {@code 422}. A caller who may not write is a {@code 403} before
 *       anything is stored.
 *   <li>{@code postHandle} — a {@code 2xx} response is stored and the transaction commits, so the
 *       write, the key and the stored response become visible together. The client's response is
 *       held back by {@link IdempotencyFilter} until after this.
 *   <li>{@code afterCompletion} — anything still open is rolled back, key row included: a handler
 *       that threw, a {@code 4xx} or {@code 5xx} answer, a client that went away. A retry then runs
 *       fresh, which is what a retry after a failure should do.
 * </ol>
 *
 * <p>A request without the header returns at the first line and is untouched: no transaction here,
 * no row, no cost.
 *
 * <p>Both credential transports reach this the same way. The caller is the {@code
 * TransportAuthentication} Spring Security put in the context, whichever credential produced it,
 * and the household comes from that user's verified membership, never from the request.
 */
final class IdempotencyInterceptor implements HandlerInterceptor {

    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private static final String CLAIM = IdempotencyInterceptor.class.getName() + ".claim";

    private final IdempotencyService idempotency;

    IdempotencyInterceptor(IdempotencyService idempotency) {
        this.idempotency = idempotency;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod method)
                || !method.hasMethodAnnotation(Idempotent.class)) {
            return true;
        }
        Optional<IdempotencyKey> key =
                IdempotencyKey.fromHeader(
                        Collections.list(request.getHeaders(IdempotencyKey.HEADER)));
        if (key.isEmpty()) {
            return true;
        }
        TransportAuthentication caller =
                TransportAuthentication.current()
                        .orElseThrow(
                                () ->
                                        // Spring Security refuses an unauthenticated request
                                        // before it gets here. Refused rather than waved through,
                                        // so a future authentication type cannot skip the check.
                                        new AuthenticationCredentialsNotFoundException(
                                                "no transport authentication"));
        ReplayableRequest replayable = WebUtils.getNativeRequest(request, ReplayableRequest.class);
        HoldableResponse holdable = WebUtils.getNativeResponse(response, HoldableResponse.class);
        if (replayable == null || holdable == null) {
            // IdempotencyFilter wraps every POST and PUT that carries the header. Not wrapped means
            // the wiring is broken, and an unprotected write is not an acceptable fallback.
            throw new IllegalStateException("idempotency filter is not in the chain");
        }

        String fingerprint =
                RequestFingerprint.of(
                        request.getMethod(),
                        String.valueOf(
                                request.getAttribute(
                                        HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)),
                        pathVariables(request),
                        query(request),
                        body(replayable));

        Outcome outcome = idempotency.begin(caller.userId(), key.get(), fingerprint);
        switch (outcome) {
            case Replay replay -> {
                replay(response, replay);
                return false;
            }
            case Proceed proceed -> {
                request.setAttribute(CLAIM, proceed.claim());
                // Only now, and only for this handler: its body is kept back until the commit.
                holdable.hold();
                return true;
            }
        }
    }

    @Override
    public void postHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            ModelAndView modelAndView) {
        if (!(request.getAttribute(CLAIM) instanceof Claim claim)) {
            return;
        }
        int status = response.getStatus();
        if (status < 200 || status > 299) {
            // Left open: afterCompletion rolls it back, key row included.
            return;
        }
        HoldableResponse held = WebUtils.getNativeResponse(response, HoldableResponse.class);
        try {
            if (held == null || !held.isHolding()) {
                throw new IllegalStateException("the response is not being held");
            }
            idempotency.complete(
                    claim, status, new String(held.heldBody(), StandardCharsets.UTF_8));
        } catch (RuntimeException failure) {
            // The commit failed after the handler built a success response. Nothing was written,
            // so nothing of that response may reach the client: not the body, and not the headers
            // either (a Location naming a record that does not exist). Neither has been sent, so
            // the whole response is reset and the exception becomes the answer.
            if (held != null) {
                held.reset();
            }
            throw failure;
        }
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception failure) {
        if (request.getAttribute(CLAIM) instanceof Claim claim) {
            request.removeAttribute(CLAIM);
            idempotency.abort(claim);
        }
    }

    private static void replay(HttpServletResponse response, Replay replay) throws IOException {
        response.setStatus(replay.status());
        response.setHeader(REPLAYED_HEADER, "true");
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getOutputStream().write(replay.body().getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] body(ReplayableRequest request) {
        try {
            return request.body();
        } catch (IOException unreadable) {
            throw new UncheckedIOException("could not read the request body", unreadable);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> pathVariables(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return variables instanceof Map<?, ?> map ? (Map<String, String>) map : Map.of();
    }

    private static Map<String, List<String>> query(HttpServletRequest request) {
        String raw = request.getQueryString();
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        MultiValueMap<String, String> parameters =
                UriComponentsBuilder.newInstance().query(raw).build().getQueryParams();
        return new HashMap<>(parameters);
    }
}
