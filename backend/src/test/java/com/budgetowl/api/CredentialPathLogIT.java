package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.common.OpaqueToken;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * An invitation link never reaches the log, even with the root logger at {@code DEBUG}.
 *
 * <p>{@code POST /api/invitations/{token}/accept} carries a working credential in its path, and at
 * {@code DEBUG} Spring Security's {@code FilterChainProxy} and Spring MVC's {@code
 * DispatcherServlet} both log the request line. {@code CredentialPathLogFilter} drops those lines;
 * this proves it against the real framework loggers, over real HTTP, at the level an operator turns
 * on when something is wrong.
 */
class CredentialPathLogIT extends ApiTestBase {

    private static final String JOINER_EMAIL = "chris@example.com";
    private static final String JOINER_SECRET = "chris-example-passphrase";

    @Test
    void the_token_never_reaches_the_log_even_at_debug() {
        createFirstUser();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        String token = invite(owner, JOINER_EMAIL, "MEMBER");
        String tokenHash = OpaqueToken.sha256Hex(token);

        List<String> lines =
                capturedAtDebug(
                        () -> {
                            // Refused while the link is still live (an empty body fails
                            // validation), so the token keeps working after this line is logged.
                            assertThat(
                                            browser()
                                                    .post(
                                                            "/api/invitations/" + token + "/accept",
                                                            "{}")
                                                    .status())
                                    .isEqualTo(400);
                            // Accepted, then presented again: the success path and the refusal
                            // path log different things, and a used link is still the token.
                            assertThat(acceptInvitation(token, "Chris", JOINER_SECRET).status())
                                    .isEqualTo(200);
                            assertThat(acceptInvitation(token, "Chris", JOINER_SECRET).status())
                                    .isBetween(400, 499);
                            // A method the route does not take, so the request goes through
                            // the framework's other branches with the same path.
                            assertThat(owner.get("/api/invitations/" + token + "/accept").status())
                                    .isBetween(400, 499);
                            // And a request DEBUG does log, so the capture is known to be live.
                            owner.get("/api/auth/me");
                        });

        assertThat(lines)
                .as("the capture is at DEBUG and sees the framework's request lines")
                .anyMatch(line -> line.contains("Securing GET /api/auth/me"));
        assertThat(lines)
                .as("no log line carries the invitation token")
                .noneMatch(line -> line.contains(token));
        assertThat(lines)
                .as("nor its stored hash, which is the lookup key for the same link")
                .noneMatch(line -> line.contains(tokenHash));
    }

    /**
     * Every formatted message logged while {@code journey} ran, with the root logger at {@code
     * DEBUG}; the level and the appender are restored however the journey ends.
     */
    private static List<String> capturedAtDebug(Runnable journey) {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        Level before = root.getLevel();
        captured.start();
        root.addAppender(captured);
        root.setLevel(Level.DEBUG);
        try {
            journey.run();
        } finally {
            root.setLevel(before);
            root.detachAppender(captured);
            captured.stop();
        }
        // A snapshot: request threads append to this list (see CredentialDisclosureIT).
        List<ILoggingEvent> snapshot;
        synchronized (captured.list) {
            snapshot = new ArrayList<>(captured.list);
        }
        List<String> lines = new ArrayList<>();
        for (ILoggingEvent event : snapshot) {
            lines.add(event.getLoggerName() + " " + event.getFormattedMessage());
            if (event.getThrowableProxy() != null
                    && event.getThrowableProxy().getMessage() != null) {
                lines.add(event.getThrowableProxy().getMessage());
            }
        }
        return lines;
    }
}
