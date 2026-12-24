package com.budgetowl.calendar.service;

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
 * Drops any log line carrying a calendar link, from any logger at any level (ADR-0075). {@code
 * FilterChainProxy} and {@code DispatcherServlet} print request paths at {@code DEBUG}, and a
 * logger level would be one environment variable from undone, so this sits in front of all of them,
 * as {@code HttpClientLogSilencer} does for the bank client. Never {@code toString}s an argument.
 */
@Component
public class CalendarLinkLogFilter extends TurboFilter implements SmartInitializingSingleton {

    private static final String MARK = "/cal/";

    /** Bounds the walk, so a cycle of causes cannot loop. */
    private static final int MAXIMUM_CAUSES = 16;

    /** A token-length segment after {@code /cal/}: what a link looks like in a request line. */
    private static final Pattern LINK = Pattern.compile("/cal/[A-Za-z0-9_-]{20,}");

    @Override
    public void afterSingletonsInstantiated() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context
                && context.getTurboFilterList().stream()
                        .noneMatch(CalendarLinkLogFilter.class::isInstance)) {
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
        if (carriesALink(format) || throwableCarriesALink(failure)) {
            return FilterReply.DENY;
        }
        if (params != null) {
            for (Object param : params) {
                // log.error("x {}", a, ex) reaches a turbo filter with the exception among the
                // arguments, not as the throwable: ApiExceptionHandler logs every 500 that way.
                if (param instanceof CharSequence text && carriesALink(text.toString())
                        || param instanceof Throwable thrown && throwableCarriesALink(thrown)) {
                    return FilterReply.DENY;
                }
            }
        }
        return FilterReply.NEUTRAL;
    }

    /** An exception's message, or any of its causes', bounded so a cycle cannot loop. */
    private static boolean throwableCarriesALink(Throwable failure) {
        int depth = 0;
        for (Throwable cause = failure;
                cause != null && depth < MAXIMUM_CAUSES;
                cause = cause.getCause(), depth++) {
            if (carriesALink(cause.getMessage())) {
                return true;
            }
        }
        return false;
    }

    static boolean carriesALink(String text) {
        return text != null && text.contains(MARK) && LINK.matcher(text).find();
    }
}
