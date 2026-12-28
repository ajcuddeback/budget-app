package com.budgetowl.common.web;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.logs.domain.CorrelationIds;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.MDC;

/**
 * Builds the one error shape this API returns: RFC 7807 {@code application/problem+json}.
 *
 * <p>The {@code code} and its {@code params} are the contract — <b>the client renders the
 * sentence</b> (ADR-0023), so a translation ships without a backend release. {@code title} and
 * {@code detail} are English developer-facing fallbacks for logs and are never the string a user
 * sees.
 *
 * <p>A plain map rather than Spring's {@code ProblemDetail} for one reason: not every error is
 * produced by a controller. An unauthenticated request is refused by the filter chain, before any
 * {@code @RestControllerAdvice} exists to handle it, and that response has to be byte-identical in
 * shape to the ones the advice builds. Two renderers of "the same" object drift; one builder
 * cannot.
 *
 * <p>Nothing here ever carries a stack trace, a SQL fragment, a class name or a value the caller
 * submitted. The {@code correlationId} is what ties a user's report to the real error in the logs,
 * and it is the only thing that does.
 */
public final class ApiProblem {

    private static final String TYPE_PREFIX = "https://budgetowl.app/errors/";

    private ApiProblem() {}

    /** A path segment this long that is not an id is almost certainly a secret. */
    private static final int OPAQUE_SEGMENT_LENGTH = 20;

    private static final java.util.regex.Pattern UUID_SEGMENT =
            java.util.regex.Pattern.compile(
                    "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /**
     * The path to report as {@code instance} — <b>never the raw request URI</b>.
     *
     * <p>{@code POST /api/invitations/{token}/accept} carries a credential in its path, so echoing
     * the URI would put a working invitation link in an error body, and from there into whatever
     * logs or bug reports the body reaches. It would also make four failures that must be
     * indistinguishable (used, revoked, expired, never existed) distinguishable by their instance.
     *
     * <p>The handler's matched pattern is used when there is one, which is already template-shaped
     * and cannot contain a secret. Before routing — a CSRF refusal, an unauthenticated request —
     * there is no pattern, so any long opaque segment is redacted instead. Ids are left alone: a
     * UUID in a path is not a credential, and support needs to see which row was asked for.
     */
    public static String instanceOf(HttpServletRequest request) {
        Object pattern =
                request.getAttribute(
                        "org.springframework.web.servlet.HandlerMapping.bestMatchingPattern");
        if (pattern instanceof String matched && !matched.isBlank()) {
            return matched;
        }
        return redactOpaqueSegments(request.getRequestURI());
    }

    static String redactOpaqueSegments(String uri) {
        String[] segments = uri.split("/", -1);
        StringBuilder redacted = new StringBuilder(uri.length());
        for (int index = 0; index < segments.length; index++) {
            if (index > 0) {
                redacted.append('/');
            }
            String segment = segments[index];
            boolean opaque =
                    segment.length() >= OPAQUE_SEGMENT_LENGTH
                            && !UUID_SEGMENT.matcher(segment).matches();
            redacted.append(opaque ? "{redacted}" : segment);
        }
        return redacted.toString();
    }

    /**
     * The request's own correlation id when it has one ({@code CorrelationIdFilter} puts it in MDC
     * for every request), so the id an error shows finds every log line of that request in Admin →
     * Logs; a fresh one otherwise.
     */
    public static String newCorrelationId() {
        String current = MDC.get(CorrelationIds.MDC_KEY);
        return CorrelationIds.isValid(current) ? current : CorrelationIds.fresh();
    }

    public static Map<String, Object> of(
            ErrorCode errorCode,
            String instancePath,
            Map<String, Object> params,
            String correlationId) {
        Map<String, Object> problem =
                build(
                        errorCode.status(),
                        errorCode.code(),
                        errorCode.title(),
                        instancePath,
                        correlationId);
        if (!params.isEmpty()) {
            problem.put("params", params);
        }
        return problem;
    }

    public static Map<String, Object> ofFieldErrors(
            String instancePath, List<FieldProblem> errors, String correlationId) {
        Map<String, Object> problem =
                build(
                        ErrorCode.VALIDATION_FAILED.status(),
                        ErrorCode.VALIDATION_FAILED.code(),
                        ErrorCode.VALIDATION_FAILED.title(),
                        instancePath,
                        correlationId);
        problem.put("errors", errors);
        return problem;
    }

    public static Map<String, Object> build(
            int status, String code, String title, String instancePath, String correlationId) {
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", TYPE_PREFIX + code);
        problem.put("title", title);
        problem.put("status", status);
        problem.put("detail", title + ".");
        if (instancePath != null) {
            problem.put("instance", instancePath);
        }
        problem.put("code", code);
        problem.put("correlationId", correlationId);
        return problem;
    }

    /**
     * One invalid field. The message is a developer-facing fallback like the title; it names the
     * rule that failed and never echoes the value that failed it — a validation message that quotes
     * the input is how a password reaches a log.
     */
    public record FieldProblem(String field, String message) {}
}
