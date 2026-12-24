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
 * Drops any log line that carries a calendar link, from any logger at any level (ADR-0075).
 *
 * <p>The link's path is its credential and it never expires. Spring Security's {@code
 * FilterChainProxy} writes {@code "Securing GET /cal/<token>.ics"} at {@code DEBUG} and {@code
 * DispatcherServlet} writes the path again, and an operator turns {@code DEBUG} on exactly when
 * something is wrong. A level in {@code application.yml} would be undone by one environment
 * variable and would hide those loggers' useful output for every other route, so this is a filter
 * in front of every logger instead, as {@code HttpClientLogSilencer} is for the bank client.
 *
 * <p>Cheap by construction: a {@code contains} on the message format and on string arguments, and
 * the pattern only when that matches. Objects are never {@code toString}-ed here. {@code
 * CalendarFeedIT.the_token_never_reaches_the_log_even_at_debug} proves it, with the root logger at
 * {@code DEBUG}.
 */
@Component
public class CalendarLinkLogFilter extends TurboFilter implements SmartInitializingSingleton {

    private static final String MARK = "/cal/";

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
        if (carriesALink(format)) {
            return FilterReply.DENY;
        }
        if (params != null) {
            for (Object param : params) {
                if (param instanceof CharSequence text && carriesALink(text.toString())) {
                    return FilterReply.DENY;
                }
            }
        }
        return FilterReply.NEUTRAL;
    }

    static boolean carriesALink(String text) {
        return text != null && text.contains(MARK) && LINK.matcher(text).find();
    }
}
