package com.budgetowl.bank.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import org.slf4j.LoggerFactory;
import org.slf4j.Marker;

/**
 * Drops Apache HttpClient's logging below {@code WARN}, whatever levels are configured (control
 * C10).
 *
 * <p>At {@code DEBUG} it writes the request line (the claim URL's path is the setup token), the
 * {@code Authorization} header and the whole response body (which, for a claim, is the access URL).
 * A level set in {@code application.yml} would be undone by one environment variable, so this is a
 * filter in front of every logger instead. The notification client (ADR-0074) installs it too: its
 * requests carry a member's token and URL.
 */
public final class HttpClientLogSilencer extends TurboFilter {

    private static final String PREFIX = "org.apache.hc.";

    /** Idempotent, and cheap enough to call before every exchange. */
    public static void install() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context
                && context.getTurboFilterList().stream()
                        .noneMatch(HttpClientLogSilencer.class::isInstance)) {
            synchronized (HttpClientLogSilencer.class) {
                if (context.getTurboFilterList().stream()
                        .noneMatch(HttpClientLogSilencer.class::isInstance)) {
                    HttpClientLogSilencer filter = new HttpClientLogSilencer();
                    filter.setContext(context);
                    filter.start();
                    context.addTurboFilter(filter);
                }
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
        return logger.getName().startsWith(PREFIX) && !level.isGreaterOrEqual(Level.WARN)
                ? FilterReply.DENY
                : FilterReply.NEUTRAL;
    }
}
