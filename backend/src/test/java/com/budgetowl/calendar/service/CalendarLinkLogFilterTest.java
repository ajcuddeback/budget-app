package com.budgetowl.calendar.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Every way a calendar link can reach a log line, through a real Logback context. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CalendarLinkLogFilterTest {

    private static final String LINK = "GET /cal/" + "A".repeat(43) + ".ics";

    private final LoggerContext context = new LoggerContext();
    private final ListAppender<ILoggingEvent> written = new ListAppender<>();
    private Logger log;

    @BeforeEach
    void wireTheFilterInFrontOfALogger() {
        CalendarLinkLogFilter filter = new CalendarLinkLogFilter();
        filter.setContext(context);
        filter.start();
        context.addTurboFilter(filter);
        written.setContext(context);
        written.start();
        log = context.getLogger("test");
        log.addAppender(written);
    }

    @Test
    void drops_a_link_in_the_message() {
        log.warn("refused " + LINK);

        assertThat(written.list).isEmpty();
    }

    @Test
    void drops_a_link_in_an_argument() {
        log.info("path={}", LINK);

        assertThat(written.list).isEmpty();
    }

    @Test
    void drops_a_link_in_an_exception_passed_as_the_last_argument() {
        // How ApiExceptionHandler logs a 500: the filter sees the exception among the arguments.
        log.error("x {}", 1, new IllegalStateException(LINK));

        assertThat(written.list).isEmpty();
    }

    @Test
    void drops_a_link_in_an_exceptions_cause() {
        log.error("failed", new IllegalStateException("outer", new RuntimeException(LINK)));
        log.error("x {}", 1, new IllegalStateException("outer", new RuntimeException(LINK)));

        assertThat(written.list).isEmpty();
    }

    @Test
    void keeps_everything_else() {
        log.error("x {}", 1, new IllegalStateException("GET /api/accounts"));
        log.info("calendar feed fetched feedId={}", "8d0c");

        assertThat(written.list).hasSize(2);
    }
}
