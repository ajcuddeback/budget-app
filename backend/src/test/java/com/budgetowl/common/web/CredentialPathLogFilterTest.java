package com.budgetowl.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.spi.FilterReply;
import com.budgetowl.common.OpaqueToken;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * What the filter drops and what it leaves alone. {@code CredentialPathLogIT} proves it against the
 * real framework loggers; this pins the matching rule and the cost rule.
 */
class CredentialPathLogFilterTest {

    private static final String TOKEN = OpaqueToken.generate().value();

    private final CredentialPathLogFilter filter = new CredentialPathLogFilter();
    private final Logger logger = (Logger) LoggerFactory.getLogger("org.example.Anything");

    @Test
    void drops_the_request_line_spring_security_and_spring_mvc_write() {
        assertThat(decide("Securing POST /api/invitations/" + TOKEN + "/accept"))
                .isEqualTo(FilterReply.DENY);
        assertThat(decide("POST \"/api/invitations/" + TOKEN + "/accept\", parameters={}"))
                .isEqualTo(FilterReply.DENY);
    }

    @Test
    void drops_a_full_url_and_the_leading_slash_less_form_spring_uses_for_a_missing_resource() {
        assertThat(decide("Saved request http://localhost/api/invitations/" + TOKEN + "/accept"))
                .isEqualTo(FilterReply.DENY);
        assertThat(decide("No static resource api/invitations/" + TOKEN + "/accept."))
                .isEqualTo(FilterReply.DENY);
    }

    @Test
    void drops_the_token_on_a_route_that_is_not_accept_because_it_is_still_a_live_link() {
        assertThat(decide("Securing GET /api/invitations/" + TOKEN)).isEqualTo(FilterReply.DENY);
    }

    @Test
    void drops_a_string_parameter_that_carries_the_path() {
        assertThat(decide("Securing {}", "POST /api/invitations/" + TOKEN + "/accept"))
                .isEqualTo(FilterReply.DENY);
    }

    @Test
    void drops_at_every_level_including_error() {
        String line = "/api/invitations/" + TOKEN + "/accept";
        for (Level level :
                new Level[] {Level.TRACE, Level.DEBUG, Level.INFO, Level.WARN, Level.ERROR}) {
            assertThat(filter.decide(null, logger, level, line, null, null))
                    .isEqualTo(FilterReply.DENY);
        }
    }

    @Test
    void leaves_the_route_template_and_the_revoke_route_alone() {
        assertThat(decide("Mapped POST /api/invitations/{token}/accept"))
                .isEqualTo(FilterReply.NEUTRAL);
        assertThat(
                        decide(
                                "Securing DELETE /api/households/current/invitations/"
                                        + "3f2b8a4e-2c1d-4f7a-9b0e-8d6c5a4b3f21"))
                .isEqualTo(FilterReply.NEUTRAL);
        assertThat(decide("Securing POST /api/auth/login")).isEqualTo(FilterReply.NEUTRAL);
    }

    @Test
    void leaves_a_level_check_with_no_message_alone() {
        // isDebugEnabled() reaches the filter with a null format; denying it would silence the
        // whole logger rather than the one line.
        assertThat(filter.decide(null, logger, Level.DEBUG, null, null, null))
                .isEqualTo(FilterReply.NEUTRAL);
    }

    @Test
    void never_calls_to_string_on_an_argument() {
        Object hostile =
                new Object() {
                    @Override
                    public String toString() {
                        throw new AssertionError("the filter must not format arguments");
                    }
                };

        assertThat(filter.decide(null, logger, Level.DEBUG, "{}", new Object[] {hostile}, null))
                .isEqualTo(FilterReply.NEUTRAL);
    }

    @Test
    void install_is_idempotent() {
        CredentialPathLogFilter.install();
        CredentialPathLogFilter.install();

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        assertThat(context.getTurboFilterList())
                .filteredOn(CredentialPathLogFilter.class::isInstance)
                .hasSize(1);
    }

    private FilterReply decide(String format, Object... params) {
        return filter.decide(null, logger, Level.DEBUG, format, params, null);
    }
}
