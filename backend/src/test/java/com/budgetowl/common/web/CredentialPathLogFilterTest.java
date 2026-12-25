package com.budgetowl.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Every way a credential in a URL can reach a log line, through a real Logback context. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CredentialPathLogFilterTest {

    /** Token-shaped and obviously fake: the alphabet and length of an {@code OpaqueToken}. */
    private static final String FAKE = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

    private static final String LINK = "GET /cal/" + FAKE + ".ics";

    private final LoggerContext context = new LoggerContext();
    private final ListAppender<ILoggingEvent> written = new ListAppender<>();
    private Logger log;

    @BeforeEach
    void wireTheFilterInFrontOfALogger() {
        CredentialPathLogFilter filter = new CredentialPathLogFilter();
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

    /** What FilterChainProxy, DispatcherServlet and CsrfFilter print at DEBUG (#157). */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "Securing POST /api/invitations/" + FAKE + "/accept",
                "POST \"/api/invitations/" + FAKE + "/accept\", parameters={}",
                "Invalid CSRF token found for http://localhost/api/invitations/" + FAKE + "/accept",
                // Any segment on the route is the token, whatever its shape.
                "Securing GET /api/invitations/short",
                "Securing GET /api/invitations/" + FAKE,
                // Spring drops the leading slash in some messages.
                "No static resource api/invitations/" + FAKE + ".",
                "No static resource cal/" + FAKE + ".ics.",
                // The link as it is sent to a person, and as a browser's Referer would carry it.
                "Referer: https://owl.example/join/" + FAKE,
                // A token in a query string, on any route.
                "Securing GET /api/anything?token=" + FAKE,
                "Securing GET /api/anything?page=1&access_token=" + FAKE,
                "Securing GET /api/anything?setupToken=" + FAKE,
            })
    void drops_an_invitation_link_and_a_token_in_a_query(String line) {
        log.debug(line);
        log.info("request {}", line);

        assertThat(written.list).isEmpty();
    }

    @Test
    void keeps_everything_else() {
        log.error("x {}", 1, new IllegalStateException("GET /api/accounts"));
        log.info("calendar feed fetched feedId={}", "8d0c");
        // Revoking names the invitation by its id, which is not a credential.
        log.debug("Securing DELETE /api/households/current/invitations/" + FAKE);
        log.info("invitation accepted householdId={} created={}", "e1ba", true);
        log.debug("Securing GET /join");
        log.debug("Securing GET /api/anything?page=1&size=50");
        log.info("bearer token issued deviceId={}", "4f1c");
        // A word that ends in "cal" or "join" is not a link.
        log.debug("No static resource historical/" + FAKE + ".");

        assertThat(written.list).hasSize(8);
    }
}
