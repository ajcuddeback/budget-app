package com.budgetowl.common.web;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.slf4j.Marker;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Drops any log line carrying a credential that travels in a URL, from any logger at any level.
 *
 * <p>Two credentials do: a calendar link, {@code /cal/{token}.ics} (ADR-0075), and an invitation,
 * {@code /api/invitations/{token}/accept} and the {@code /join/{token}} link it is sent as (#157).
 * A token in a query string is dropped too, on any route, though no route takes one. {@code
 * FilterChainProxy} and {@code DispatcherServlet} print request lines at {@code DEBUG}, and a
 * logger level would be one environment variable from undone, so this sits in front of all of them,
 * as {@code HttpClientLogSilencer} does for the bank client. A whole line is dropped rather than
 * rewritten: a turbo filter cannot rewrite one. Never {@code toString}s an argument.
 */
@Component
public class CredentialPathLogFilter extends TurboFilter implements SmartInitializingSingleton {

    /** Bounds the walk, so a cycle of causes cannot loop. */
    private static final int MAXIMUM_CAUSES = 16;

    /**
     * A token-length segment after {@code cal/} or {@code join/}; anything at all after {@code
     * api/invitations/}, whose one segment is the token; a query parameter named like a token
     * ({@code token}, {@code access_token}, {@code setupToken}). The leading slash is optional,
     * because Spring drops it in some messages ("No static resource api/invitations/..."), but a
     * word may not run into it, so {@code historical/} is not {@code cal/}.
     */
    private static final Pattern CREDENTIAL =
            Pattern.compile(
                    "(?<![A-Za-z0-9_-])(?:cal|join)/[A-Za-z0-9_-]{20,}"
                            + "|(?<![A-Za-z0-9_-])api/invitations/[^/\\s]"
                            + "|[?&][A-Za-z0-9_-]*(?i:token)=[^&\\s]");

    @Override
    public void afterSingletonsInstantiated() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context
                && context.getTurboFilterList().stream()
                        .noneMatch(CredentialPathLogFilter.class::isInstance)) {
            setContext(context);
            start();
            context.addTurboFilter(this);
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
        if (carriesACredential(format) || throwableCarriesACredential(failure)) {
            return FilterReply.DENY;
        }
        if (params != null) {
            for (Object param : params) {
                // log.error("x {}", a, ex) reaches a turbo filter with the exception among the
                // arguments, not as the throwable: ApiExceptionHandler logs every 500 that way.
                if (param instanceof CharSequence text && carriesACredential(text.toString())
                        || param instanceof Throwable thrown
                                && throwableCarriesACredential(thrown)) {
                    return FilterReply.DENY;
                }
            }
        }
        return FilterReply.NEUTRAL;
    }

    /** An exception's message, or any of its causes', bounded so a cycle cannot loop. */
    private static boolean throwableCarriesACredential(Throwable failure) {
        int depth = 0;
        for (Throwable cause = failure;
                cause != null && depth < MAXIMUM_CAUSES;
                cause = cause.getCause(), depth++) {
            if (carriesACredential(cause.getMessage())) {
                return true;
            }
        }
        return false;
    }

    /** Every log call reaches this, enabled or not, so the cheap test comes first. */
    static boolean carriesACredential(String text) {
        return text != null
                && (text.contains("cal/")
                        || text.contains("join/")
                        || text.contains("invitations/")
                        || text.contains("oken=")
                        || text.contains("OKEN="))
                && CREDENTIAL.matcher(text).find();
    }
}
