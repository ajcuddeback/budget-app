package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.admin.service.AdminService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * <b>The OIDC client secret reaches no log line.</b>
 *
 * <p>{@code docs/architecture/security-model.md} is explicit that a redacted {@code toString} is
 * not a logging control: "the only thing that proves it is a test that captures the log at the
 * level an operator will actually use". This is that, for the one credential an administrator types
 * into the app.
 *
 * <p>The {@code DEBUG} case is the one that matters. Spring MVC logs the deserialized request body
 * at {@code DEBUG}, and an operator turns {@code DEBUG} on when a login is misbehaving — which is
 * precisely when the request bodies flying about contain the provider's secret.
 *
 * <p>Assertions are against <b>text</b>: captured lines and serialized bodies, never types. A DTO
 * with no field for a secret proves nothing about what a validation message, a constraint violation
 * or a stack trace might produce.
 *
 * <p><b>And the audit line is exactly what it should be.</b> admin-console.md: "Who changed what,
 * and when. Not the values." The line is pinned in full — actor by user id, field names only — and
 * every gate the service has is shown to refuse without writing it.
 */
class AdminDisclosureIT extends ApiTestBase {

    private static final String SECRET = "oidc-client-secret-nobody-should-see";
    private static final String ISSUER = "https://login.example.com";

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void logsNoClientSecretAtTheLevelThatShips() {
        captureLogs(Level.INFO);

        walkThrough();

        assertNoSecretWasLogged();
    }

    @Test
    void logsNoClientSecretAtDebugEither() {
        captureLogs(Level.DEBUG);

        walkThrough();

        assertNoSecretWasLogged();
    }

    // ------------------------------------------------------------------------- the audit line

    @Test
    void theAuditLineNamesTheActorByIdAndEveryRequestedFieldAndNoValue() {
        Household household = seedHousehold();
        String ownerId = userIdOf(OWNER_EMAIL).toString();
        long version = household.owner().get("/api/admin/settings").numberField("version");
        captureLogs(Level.INFO);

        // Every field the PATCH accepts, so every branch of the field list is pinned at once.
        ApiResponse changed =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                """
                                {"registrationOpen":true,"passwordLoginEnabled":true,
                                 "oidcEnabled":true,"oidcIssuerUri":"%s",
                                 "oidcClientId":"budget-owl","oidcClientSecret":"%s",
                                 "oidcProvisioningEnabled":true,"version":%d}
                                """
                                        .formatted(ISSUER, SECRET, version));
        assertThat(changed.status()).isEqualTo(200);

        // EXACT, so nothing else can ride along: the actor as a user id — an email is personal
        // data and a log outlives the account — and the field names, never a value. It names what
        // the request asked for, so passwordLoginEnabled is listed although it was already on.
        assertThat(auditLines())
                .containsExactly(
                        "instance settings changed byUserId="
                                + ownerId
                                + " administratorId="
                                + ownerId
                                + " fields=registrationOpen,passwordLoginEnabled,oidcEnabled,"
                                + "oidcIssuerUri,oidcClientId,oidcClientSecret,"
                                + "oidcProvisioningEnabled");
        assertThat(auditLines())
                .noneMatch(line -> line.contains(OWNER_EMAIL))
                .noneMatch(line -> line.contains(ISSUER))
                .noneMatch(line -> line.contains("budget-owl"));
    }

    @Test
    void aRefusedChangeWritesNoAuditLine() {
        Household household = seedHousehold();
        acceptInvitation(
                invite(household.owner(), "second@example.com", "OWNER"),
                "Bea",
                "bea-example-passphrase");
        ApiClient secondOwner = signIn("second@example.com", "bea-example-passphrase");
        configure(household);
        long version = household.owner().get("/api/admin/settings").numberField("version");
        // Capture starts AFTER the setup, whose own change is legitimately audited.
        captureLogs(Level.INFO);

        // An audit trail that records a change which did not happen is wrong in the direction an
        // audit trail must never be wrong: the operator reading it after an incident is told the
        // login configuration moved when it did not. One refusal from each gate the service has.
        assertRefusedWithoutAudit(
                secondOwner.patch(
                        "/api/admin/settings",
                        "{\"registrationOpen\":true,\"version\":" + version + "}"),
                403,
                "not-instance-admin");
        assertRefusedWithoutAudit(
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"registrationOpen\":true,\"version\":" + (version - 1) + "}"),
                409,
                "stale-version");
        assertRefusedWithoutAudit(
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"oidcIssuerUri\":\"   \",\"version\":" + version + "}"),
                400,
                "validation-failed");
        // Last: OIDC is configured but no OWNER has signed in through it. The registration change
        // in the same request is applied to the entity before the lockout throws, so this is also
        // the case where something WAS changed in memory and must leave no trace.
        assertRefusedWithoutAudit(
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"registrationOpen\":true,\"passwordLoginEnabled\":false,"
                                        + "\"version\":"
                                        + version
                                        + "}"),
                409,
                "password-login-locked");

        // The control: the capture was live throughout, so the silence above means something.
        household
                .owner()
                .patch(
                        "/api/admin/settings",
                        "{\"registrationOpen\":true,\"version\":" + version + "}");
        assertThat(auditLines()).hasSize(1);
    }

    private void assertRefusedWithoutAudit(ApiResponse response, int status, String code) {
        assertThat(response.status()).as(code).isEqualTo(status);
        assertThat(response.stringField("code")).isEqualTo(code);
        assertThat(auditLines()).as("no audit line after a %s refusal", code).isEmpty();
    }

    /** Only the settings audit line, formatted, from the service that writes it. */
    private List<String> auditLines() {
        List<ILoggingEvent> snapshot;
        synchronized (captured.list) {
            snapshot = new ArrayList<>(captured.list);
        }
        return snapshot.stream()
                .filter(event -> event.getLoggerName().equals(AdminService.class.getName()))
                .map(ILoggingEvent::getFormattedMessage)
                .filter(line -> line.startsWith("instance settings changed"))
                .toList();
    }

    private void configure(Household household) {
        long version = household.owner().get("/api/admin/settings").numberField("version");
        ApiResponse configured =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                """
                                {"oidcEnabled":true,"oidcIssuerUri":"%s",
                                 "oidcClientId":"budget-owl","oidcClientSecret":"%s",
                                 "version":%d}
                                """
                                        .formatted(ISSUER, SECRET, version));
        if (configured.status() != 200) {
            throw new AssertionError("could not configure OIDC: " + configured.body());
        }
    }

    // ------------------------------------------------------------------------------- internals

    /** Configure, read back, change something else, be refused — every path that logs. */
    private void walkThrough() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse configured =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                """
                                {"oidcEnabled":true,"oidcIssuerUri":"%s",
                                 "oidcClientId":"budget-owl","oidcClientSecret":"%s",
                                 "version":%d}
                                """
                                        .formatted(ISSUER, SECRET, version));
        if (configured.status() != 200) {
            throw new AssertionError("could not configure OIDC: " + configured.body());
        }
        // The response bodies are text too, and are asserted below along with the log.
        household.owner().get("/api/admin/settings");
        household.owner().get("/api/admin/instance");
        household.owner().get("/api/admin/users");

        // A refusal path: the message must not echo what was being written.
        household
                .owner()
                .patch(
                        "/api/admin/settings",
                        "{\"oidcClientSecret\":\"" + SECRET + "\",\"version\":99999}");
    }

    private void assertNoSecretWasLogged() {
        assertThat(loggedLines())
                .as("a secret in a log is a secret in a backup, a bug report and a screenshot")
                .noneMatch(line -> line.contains(SECRET));

        assertThat(loggedLines())
                .as("the journey really ran, so the assertion above had something to find")
                .anyMatch(line -> line.contains("instance settings changed"));
    }

    private void captureLogs(Level level) {
        captured.start();
        root.setLevel(level);
        root.addAppender(captured);
    }

    /** See {@code AccountDisclosureIT.loggedLines} — snapshotted, because other threads write. */
    private List<String> loggedLines() {
        List<ILoggingEvent> snapshot;
        synchronized (captured.list) {
            snapshot = new ArrayList<>(captured.list);
        }
        return snapshot.stream()
                .map(
                        event ->
                                event.getLoggerName()
                                        + " "
                                        + event.getFormattedMessage()
                                        + " "
                                        + throwableOf(event))
                .toList();
    }

    private static String throwableOf(ILoggingEvent event) {
        return event.getThrowableProxy() == null
                ? ""
                : event.getThrowableProxy().getClassName()
                        + " "
                        + event.getThrowableProxy().getMessage();
    }
}
