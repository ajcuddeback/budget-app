package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * An invitation link never reaches the log, at the level an operator turns on when something is
 * wrong (#157).
 *
 * <p>The token is in the path of {@code POST /api/invitations/{token}/accept}, and Spring Security
 * and Spring MVC print request lines at {@code DEBUG}. Whoever holds the token can join the
 * household, so a log shared in a bug report would hand out a working invitation. Every captured
 * event is searched in full: the message, its raw arguments, its MDC and every exception attached
 * to it, causes and stack frames included. Before the fix both tests failed on {@code
 * FilterChainProxy} and {@code DispatcherServlet}, and on nothing else.
 */
class InvitationLogDisclosureIT extends ApiTestBase {

    private static final String JOINER_EMAIL = "chris@example.com";
    private static final String JOINER_SECRET = "chris-example-passphrase";

    @Test
    void acceptingAnInvitationWritesNoTokenToTheLog() {
        createFirstUser();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        ApiResponse created;
        ApiResponse accepted;
        String token;
        List<String> lines;
        List<String> carryingToken;
        List<String> carryingLink;
        try (LogCapture log = LogCapture.at(Level.DEBUG)) {
            created =
                    owner.post(
                            "/api/households/current/invitations",
                            "{\"email\":\"%s\",\"role\":\"MEMBER\"}".formatted(JOINER_EMAIL));
            token = created.stringField("token");
            accepted = acceptInvitation(token, "Chris", JOINER_SECRET);
            lines = log.lines();
            carryingToken = log.carrying(token);
            carryingLink = log.carrying(created.stringField("acceptPath"));
        }

        assertThat(created.status()).isEqualTo(201);
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(lines)
                .as("the capture is working, and sees the framework at DEBUG")
                .anyMatch(line -> line.contains("Securing POST /api/households/current"))
                .anyMatch(line -> line.startsWith("org.springframework.web.servlet"))
                .anyMatch(line -> line.contains("invitation accepted"));
        assertThat(carryingToken).as("no event may carry the invitation token").isEmpty();
        assertThat(carryingLink).as("no event may carry the invitation link").isEmpty();
    }

    @Test
    void everyRefusalOnTheRouteWritesNoTokenToTheLog() {
        createFirstUser();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        String spent = invite(owner, JOINER_EMAIL, "MEMBER");
        String unspent = invite(owner, "dana@example.com", "VIEWER");
        assertThat(acceptInvitation(spent, "Chris", JOINER_SECRET).status()).isEqualTo(200);
        String body = "{\"displayName\":\"Dana\",\"password\":\"%s\"}".formatted(JOINER_SECRET);

        List<Integer> statuses = new ArrayList<>();
        List<String> carryingSpent;
        List<String> carryingUnspent;
        try (LogCapture log = LogCapture.at(Level.DEBUG)) {
            // Spent: refused by the service.
            statuses.add(acceptInvitation(spent, "Chris", JOINER_SECRET).status());
            // Signed in, without and with a CSRF token: refused before the token is spent.
            statuses.add(
                    signIn(OWNER_EMAIL, OWNER_SECRET)
                            .withoutCsrfToken()
                            .post(acceptPath(unspent), body)
                            .status());
            statuses.add(owner.post(acceptPath(unspent), body).status());
            // An unreadable body, a body that fails validation, the wrong method, no action,
            // a token in the query string as well as the path.
            statuses.add(anonymous().post(acceptPath(unspent), "{\"displayName\":").status());
            statuses.add(
                    anonymous().post(acceptPath(unspent), "{\"password\":\"short\"}").status());
            statuses.add(anonymous().get(acceptPath(unspent)).status());
            statuses.add(anonymous().get("/api/invitations/" + unspent).status());
            // Signed in, a route with no handler reaches MVC, which names the path it lacks.
            statuses.add(owner.get("/api/invitations/" + unspent).status());
            statuses.add(
                    anonymous()
                            .send(
                                    "POST",
                                    acceptPath(unspent) + "?token=" + unspent,
                                    "{\"password\":\"short\"}",
                                    Map.of())
                            .status());
            carryingSpent = log.carrying(spent);
            carryingUnspent = log.carrying(unspent);
        }

        assertThat(statuses).hasSize(9).doesNotContain(200, 500);
        assertThat(carryingSpent).as("no event may carry a spent token").isEmpty();
        assertThat(carryingUnspent).as("no event may carry a live token").isEmpty();
    }

    /**
     * At {@code TRACE} Spring MVC prints a handler's arguments, the bare token among them, with no
     * path for the filter to see. The {@code HandlerMethod} pin in {@code application.yml} is what
     * holds here.
     */
    @Test
    void acceptingAtTraceWritesNoTokenToTheLog() {
        createFirstUser();
        String token = invite(signIn(OWNER_EMAIL, OWNER_SECRET), JOINER_EMAIL, "MEMBER");
        ApiResponse accepted;
        List<String> carrying;
        try (LogCapture log = LogCapture.at(Level.TRACE)) {
            accepted = acceptInvitation(token, "Chris", JOINER_SECRET);
            carrying = log.carrying(token);
        }

        assertThat(accepted.status()).isEqualTo(200);
        assertThat(carrying).as("no event may carry the invitation token").isEmpty();
    }

    private static String acceptPath(String token) {
        return "/api/invitations/" + token + "/accept";
    }
}
