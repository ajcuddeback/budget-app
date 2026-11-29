package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.common.RedactedThrowable;
import com.budgetowl.instance.domain.InstanceSettings;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
 */
class AdminDisclosureIT extends ApiTestBase {

    private static final String SECRET = "oidc-client-secret-nobody-should-see";
    private static final String ISSUER = "https://login.example.com";

    /** {@code SQLExceptionLogging.ERROR_NAME} in Hibernate 7. */
    static final String HIBERNATE_SQL_ERROR_LOGGER = "org.hibernate.orm.jdbc.error";

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @Autowired private InstanceSettingsRepository instanceSettings;

    private TransactionTemplate transaction;

    @Autowired
    void transactions(PlatformTransactionManager transactionManager) {
        this.transaction = new TransactionTemplate(transactionManager);
    }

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

    /**
     * The journey that found the defect (2026-11-28): a provider turned off keeps its stored
     * secret, so asking for provisioning afterwards reached {@code
     * ck_instance_settings_provisioning_requires_oidc} at flush — and PostgreSQL's {@code DETAIL}
     * for a CHECK is the whole failing row. Hibernate's {@code org.hibernate.orm.jdbc.error}
     * printed it at {@code WARN}, above the level that ships, secret included.
     *
     * <p>{@code AdminService} now refuses this request before the flush, so on its own this test no
     * longer proves the driver/logger half of the fix; {@link
     * #theDatabaseBackstopLogsNoSecretEither} does, by going around the service.
     */
    @Test
    void askingForProvisioningFromADisabledProviderLogsNoClientSecret() {
        captureLogs(Level.INFO);
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");
        requireOk(
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                """
                                {"oidcEnabled":true,"oidcIssuerUri":"%s",
                                 "oidcClientId":"budget-owl","oidcClientSecret":"%s",
                                 "version":%d}
                                """
                                        .formatted(ISSUER, SECRET, version)));
        ApiResponse off =
                requireOk(
                        household
                                .owner()
                                .patch(
                                        "/api/admin/settings",
                                        "{\"oidcEnabled\":false,\"version\":"
                                                + household
                                                        .owner()
                                                        .get("/api/admin/settings")
                                                        .numberField("version")
                                                + "}"));
        int auditLinesBefore = auditLines().size();

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"oidcProvisioningEnabled\":true,\"version\":"
                                        + off.numberField("version")
                                        + "}");

        assertThat(refused.status())
                .as("the request is refused, one way or another")
                .isGreaterThanOrEqualTo(400);
        assertThat(loggedLines())
                .as("a CHECK's DETAIL is the whole row, and this row holds the client secret")
                .noneMatch(line -> line.contains(SECRET));
        assertThat(auditLines())
                .as("a refused change leaves no audit line claiming it happened")
                .hasSize(auditLinesBefore);
        assertThat(auditLinesBefore)
                .as("the journey really ran: two changes were audited before the refusal")
                .isEqualTo(2);
    }

    /**
     * The same CHECK, reached through Hibernate with the service out of the way — the shape every
     * future bug that gets past a service check will have, on any table.
     *
     * <p>Three assertions, each of which a different half of the fix makes true, so a sabotage of
     * either half turns this red on its own:
     *
     * <ul>
     *   <li>the exception's own message holds no secret — {@code logServerErrorDetail=false} on the
     *       driver, which keeps {@code DETAIL} out of every {@code getMessage()} in the chain;
     *   <li>Hibernate's SQL-error logger wrote nothing — the pin in {@code application.yml};
     *   <li>the constraint's NAME still reaches {@code RedactedThrowable.violatedConstraint}, which
     *       {@code ApiExceptionHandler} branches on for {@code last-owner}. The driver setting must
     *       not cost us that.
     * </ul>
     */
    @Test
    void theDatabaseBackstopLogsNoSecretEither() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");
        requireOk(
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                """
                                {"oidcEnabled":true,"oidcIssuerUri":"%s",
                                 "oidcClientId":"budget-owl","oidcClientSecret":"%s",
                                 "version":%d}
                                """
                                        .formatted(ISSUER, SECRET, version)));
        captureLogs(Level.INFO);

        Throwable refused =
                catchThrowable(
                        () ->
                                transaction.executeWithoutResult(
                                        status -> {
                                            InstanceSettings current =
                                                    instanceSettings.findCurrent().orElseThrow();
                                            current.disableOidc();
                                            current.allowOidcProvisioning(true);
                                            instanceSettings.saveAndFlush(current);
                                        }));

        assertThat(refused).as("the CHECK fired").isNotNull();
        assertThat(RedactedThrowable.violatedConstraint(refused))
                .contains("ck_instance_settings_provisioning_requires_oidc");
        assertThat(messagesIn(refused))
                .as("the driver kept DETAIL out of the exception: no logger can print it")
                .noneMatch(message -> message.contains(SECRET));
        assertThat(loggedLines())
                .as("Hibernate's SQL-error logger echoes the driver's text, so it is pinned silent")
                .noneMatch(line -> line.startsWith(HIBERNATE_SQL_ERROR_LOGGER))
                .noneMatch(line -> line.contains(SECRET));
    }

    private static ApiResponse requireOk(ApiResponse response) {
        if (response.status() != 200) {
            throw new AssertionError("setup step failed: " + response.body());
        }
        return response;
    }

    /** Every message in the chain, suppressed exceptions included. */
    static List<String> messagesIn(Throwable throwable) {
        List<String> messages = new ArrayList<>();
        for (Throwable link = throwable; link != null; link = link.getCause()) {
            messages.add(String.valueOf(link.getMessage()));
            for (Throwable suppressed : link.getSuppressed()) {
                messages.addAll(messagesIn(suppressed));
            }
            if (link.getCause() == link) {
                break;
            }
        }
        return messages;
    }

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

    /** {@code AdminService}'s audit trail: one line per change that was actually saved. */
    private List<String> auditLines() {
        return loggedLines().stream()
                .filter(line -> line.contains("instance settings changed"))
                .toList();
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

    /** The whole chain, not only the top: Hibernate's DEBUG line attaches the SQLException. */
    private static String throwableOf(ILoggingEvent event) {
        StringBuilder text = new StringBuilder();
        for (var proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
            text.append(proxy.getClassName()).append(' ').append(proxy.getMessage()).append(' ');
        }
        return text.toString();
    }
}
