package com.budgetowl.common.web;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.slf4j.Marker;

/**
 * Drops, at every level and from every logger, any log line that carries a credential in a URL
 * path.
 *
 * <p>One route does today: {@code POST /api/invitations/{token}/accept}. The token is a live
 * invitation link. With the root logger at {@code DEBUG}, Spring Security's {@code
 * FilterChainProxy} writes "Securing POST /api/invitations/&lt;token&gt;/accept" and "Secured ...",
 * and {@code DispatcherServlet} writes the path again, so an operator turning {@code DEBUG} on to
 * troubleshoot would be writing working invitations to the log. Pinning those loggers in {@code
 * application.yml} would be undone by one environment variable, and would not cover the next
 * framework logger that prints a request line, so this sits in front of every logger instead.
 *
 * <p>The match is on the marker {@code api/invitations/} followed by at least {@value
 * #MIN_TOKEN_LENGTH} token characters, wherever it appears: a path, a full URL, or the
 * leading-slash -less form Spring's resource-not-found message uses. It deliberately does not
 * require {@code /accept} after it, so a mistyped or misrouted request carrying the same token is
 * dropped too. It does not match the route template ({@code {token}} starts with a brace) or {@code
 * /api/households/current/invitations/{id}}, whose id is not a credential.
 *
 * <p>It must be cheap, because Logback asks it about every log call, including the ones a level
 * would have discarded. It reads the format string and the {@code String} parameters only, with
 * {@code indexOf} and a character scan, and never calls {@code toString()} on an argument — that
 * would run arbitrary code on every log call and could itself print a secret. The residual: a line
 * whose only copy of the path is inside a non-{@code String} argument or a {@code Throwable}'s
 * message is not caught, and nor is a bare token with no path around it (at {@code TRACE}, {@code
 * InvocableHandlerMethod} logs the handler's arguments; the {@code HandlerMethod} pin in {@code
 * application.yml} holds that back). Nothing in the request path logs one that way today; {@code
 * CredentialPathLogIT} is what would notice if that changed.
 */
public final class CredentialPathLogFilter extends TurboFilter {

    /** No leading slash, so a full URL and Spring's "No static resource api/..." both match. */
    static final String INVITATION_PATH = "api/invitations/";

    /**
     * A real token is 43 characters ({@code OpaqueToken}). Short enough that a truncated one is
     * still caught, long enough that a word in prose is not.
     */
    static final int MIN_TOKEN_LENGTH = 16;

    /**
     * Adds the filter to Logback's context if it is not there already. Idempotent and thread-safe.
     *
     * <p>Spring Boot resets the Logback context when it initialises logging, which clears every
     * turbo filter, so this has to run after that and before the server accepts a request: {@code
     * CredentialLogFilterInstaller} calls it on {@code ApplicationEnvironmentPreparedEvent},
     * ordered straight after Spring Boot's own logging listener.
     *
     * @throws IllegalStateException if the logging backend is not Logback, because then nothing
     *     would stop the token reaching the log, and starting anyway would hide that
     */
    public static void install() {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (!(factory instanceof LoggerContext context)) {
            throw new IllegalStateException(
                    "Budget Owl keeps credentials out of its log with a Logback turbo filter, and"
                            + " the logging backend is "
                            + factory.getClass().getName());
        }
        synchronized (CredentialPathLogFilter.class) {
            if (context.getTurboFilterList().stream()
                    .noneMatch(CredentialPathLogFilter.class::isInstance)) {
                CredentialPathLogFilter filter = new CredentialPathLogFilter();
                filter.setContext(context);
                filter.start();
                context.addTurboFilter(filter);
            }
        }
    }

    @Override
    public FilterReply decide(
            Marker marker,
            Logger logger,
            Level level,
            String format,
            Object[] params,
            Throwable failure) {
        if (carriesCredential(format)) {
            return FilterReply.DENY;
        }
        if (params != null) {
            for (Object param : params) {
                if (param instanceof String text && carriesCredential(text)) {
                    return FilterReply.DENY;
                }
            }
        }
        return FilterReply.NEUTRAL;
    }

    /** True if {@code text} holds an invitation path with a token-shaped segment in it. */
    static boolean carriesCredential(String text) {
        if (text == null) {
            return false;
        }
        int from = 0;
        int at;
        while ((at = text.indexOf(INVITATION_PATH, from)) >= 0) {
            int start = at + INVITATION_PATH.length();
            int end = start;
            while (end < text.length() && isTokenCharacter(text.charAt(end))) {
                end++;
            }
            if (end - start >= MIN_TOKEN_LENGTH) {
                return true;
            }
            from = start;
        }
        return false;
    }

    /** Base64url's alphabet, which is what {@code OpaqueToken} produces. */
    private static boolean isTokenCharacter(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || c == '-'
                || c == '_';
    }
}
