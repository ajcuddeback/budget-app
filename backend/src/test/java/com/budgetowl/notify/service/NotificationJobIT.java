package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import com.budgetowl.config.NotificationProperties;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.notify.persistence.NotificationRecords;
import com.budgetowl.notify.persistence.NotificationSettingsRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/** The scheduled sender against the stub destination (rules 13 to 19, ADR-0074 decision 6). */
class NotificationJobIT extends NotificationTestBase {

    @Autowired private NotificationJob job;
    @Autowired private NotificationRecords records;
    @Autowired private NotificationSettingsRepository settings;
    @Autowired private InstanceSettingsRepository instance;
    @Autowired private AlertFinder alerts;
    @Autowired private NotificationSender sender;
    @Autowired private NotificationOutcomes outcomes;
    @Autowired private SecretSealer sealer;
    @Autowired private Clock clock;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private NotificationProperties properties;
    @Autowired private BackgroundJobs jobs;

    private static LocalDate tomorrow() {
        return LocalDate.now(ZoneOffset.UTC).plusDays(1);
    }

    private void billDueTomorrow(ApiClient owner, String name, String amount) {
        ApiResponse created =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, tomorrow().getDayOfMonth()));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    /** A second job over the same database: what a restart, or a second process, would be. */
    private NotificationJob restarted() {
        return new NotificationJob(
                records,
                settings,
                instance,
                alerts,
                sender,
                outcomes,
                sealer,
                clock,
                transactions,
                new BackgroundJobs(clock),
                properties);
    }

    @Test
    void aBillDueTomorrowIsSentOnceAndNeverAgainAfterARestart() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "SENTINELRENT", "1234.56");
        saveNtfy(household.member(), "budget", null);

        NotificationJob.Pass first = job.runDueWork();
        NotificationJob.Pass again = job.runDueWork();
        NotificationJob.Pass afterRestart = restarted().runDueWork();

        assertThat(first.sent()).isEqualTo(1);
        assertThat(again.sent()).isZero();
        assertThat(afterRestart.sent()).isZero();
        assertThat(STUB.requests).hasSize(1);
        assertThat(STUB.requests.getFirst().body())
                .isEqualTo("A bill is due tomorrow. Open Budget Owl to see it.")
                .doesNotContain("SENTINELRENT")
                .doesNotContain("1234");
        assertThat(jdbc.queryForObject("SELECT status FROM notification_deliveries", String.class))
                .isEqualTo("SENT");
    }

    @Test
    void namesAndAmountsAreSentOnlyWhenTheMemberTurnsThemOn() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        saveNtfy(household.member(), "budget", null);
        long version = household.member().get("/api/notification-settings").numberField("version");
        household
                .member()
                .patch(
                        "/api/notification-settings",
                        "{\"includeDetails\":true,\"version\":%d}".formatted(version));

        job.runDueWork();

        assertThat(STUB.requests.getFirst().body()).isEqualTo("Rent is due tomorrow: 1200.00 GBP.");
    }

    @Test
    void eachMemberGetsTheirOwnReminder() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        saveNtfy(household.member(), "grace", null);
        saveNtfy(household.viewer(), "alan", null);

        job.runDueWork();

        assertThat(STUB.requests)
                .extracting(StubDestination.Seen::path)
                .containsExactlyInAnyOrder("/grace", "/alan");
    }

    @Test
    void aBillAlertSwitchedOffSendsNothing() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        saveNtfy(household.member(), "budget", null);
        long version = household.member().get("/api/notification-settings").numberField("version");
        household
                .member()
                .patch(
                        "/api/notification-settings",
                        "{\"billsDue\":false,\"version\":%d}".formatted(version));

        job.runDueWork();

        assertThat(STUB.requests).isEmpty();
    }

    @Test
    void nothingIsSentWhileTheInstanceSwitchIsOff() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        saveNtfy(household.member(), "budget", null);
        jdbc.update("UPDATE instance_settings SET notifications_enabled = false WHERE id = 1");

        NotificationJob.Pass pass = job.runDueWork();

        assertThat(pass.skipped()).isTrue();
        assertThat(STUB.requests).isEmpty();
    }

    private static int closedPort() throws Exception {
        try (java.net.ServerSocket socket =
                new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private void clearBackoff() {
        jdbc.update("UPDATE notification_settings SET retry_after = now() - interval '1 minute'");
        jdbc.update(
                "UPDATE notification_deliveries SET next_attempt_at = now() - interval '1 minute'");
    }

    @Test
    void aSendThatNeverConnectedBacksOffShowsAndIsRetriedOnceDue() throws Exception {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        household
                .member()
                .put(
                        "/api/notification-settings/destination",
                        "{\"kind\":\"NTFY\",\"serverUrl\":\"https://%s:%d\",\"topic\":\"budget\"}"
                                .formatted(StubDestination.HOST, closedPort()));

        NotificationJob.Pass failed = job.runDueWork();
        NotificationJob.Pass backingOff = job.runDueWork();

        assertThat(failed.failed()).isEqualTo(1);
        assertThat(backingOff.sent() + backingOff.failed()).isZero();
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"lastFailure\":\"UNREACHABLE\"")
                .contains("\"retryAfter\":\"");
        assertThat(jdbc.queryForObject("SELECT status FROM notification_deliveries", String.class))
                .isEqualTo("FAILED");

        saveNtfy(household.member(), "budget", null);
        clearBackoff();
        NotificationJob.Pass retried = job.runDueWork();

        assertThat(retried.sent()).isEqualTo(1);
        assertThat(STUB.requests).hasSize(1);
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"lastSuccessAt\":\"");
    }

    @Test
    void aRefusedAnswerIsFinalAndNeverSentAgain() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        saveNtfy(household.member(), "budget", null);
        STUB.answer(new StubDestination.Answer(503, null, java.time.Duration.ZERO, 0));

        job.runDueWork();
        STUB.answer(StubDestination.Answer.ok());
        clearBackoff();
        job.runDueWork();

        assertThat(STUB.requests).hasSize(1);
        assertThat(household.member().get("/api/notification-settings").body())
                .contains("\"lastFailure\":\"REJECTED\"")
                .contains("\"lastFailureStatus\":503");
        assertThat(jdbc.queryForObject("SELECT status FROM notification_deliveries", String.class))
                .isEqualTo("GAVE_UP");
    }

    @Test
    void aLateAnswerMayHaveArrivedSoItIsNeverSentAgain() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        saveNtfy(household.member(), "budget", null);
        STUB.answer(new StubDestination.Answer(200, null, java.time.Duration.ofSeconds(8), 2));

        job.runDueWork();
        STUB.answer(StubDestination.Answer.ok());
        clearBackoff();
        job.runDueWork();

        assertThat(STUB.requests).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT status FROM notification_deliveries", String.class))
                .isEqualTo("GAVE_UP");
    }

    @Test
    void aClaimLeftSendingByACrashIsNeverSentAgain() {
        Household household = seedHousehold();
        switchNotificationsOn();
        billDueTomorrow(household.owner(), "Rent", "1200.00");
        saveNtfy(household.member(), "budget", null);
        job.runDueWork();
        jdbc.update("UPDATE notification_deliveries SET status = 'SENDING'");

        restarted().runDueWork();

        assertThat(STUB.requests).hasSize(1);
    }

    @Test
    void theAdministratorHearsOnceADayThatASystemHealthJobFailed() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.owner(), "admin", null);
        JobRecorder broken =
                jobs.register("TEST_BROKEN_" + System.nanoTime(), java.time.Duration.ofMinutes(5));
        broken.run(() -> JobResult.FAILED, result -> result);

        job.runDueWork();
        broken.run(() -> JobResult.FAILED, result -> result);
        job.runDueWork();

        assertThat(STUB.requests).hasSize(1);
        assertThat(STUB.requests.getFirst().body())
                .contains("background job")
                .contains("Open Admin, System health to see")
                .doesNotContain("test broken");
    }

    @Test
    void aMemberWhoIsNotTheAdministratorNeverHearsAboutSystemHealth() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.member(), "grace", null);
        jdbc.update(
                "UPDATE notification_settings SET system_health = true WHERE user_id = ?",
                userIdOf(MEMBER_EMAIL));
        JobRecorder broken =
                jobs.register("TEST_BROKEN_" + System.nanoTime(), java.time.Duration.ofMinutes(5));
        broken.run(() -> JobResult.FAILED, result -> result);

        job.runDueWork();

        assertThat(STUB.requests).isEmpty();
    }

    @Test
    void theSenderIsOnSystemHealthAndReadsOffWhileSwitchedOff() {
        job.runDueWork();

        JobStatus status =
                jobs.statuses().stream()
                        .filter(candidate -> candidate.key().equals(NotificationJob.JOB_KEY))
                        .findFirst()
                        .orElseThrow();
        assertThat(status.lastResult()).isEqualTo(JobResult.SKIPPED);
    }

    @Test
    void aMemberWhoLeavesTheHouseholdTakesTheirSettingsWithThem() {
        Household household = seedHousehold();
        switchNotificationsOn();
        saveNtfy(household.viewer(), "alan", null);

        jdbc.update("DELETE FROM household_members WHERE user_id = ?", userIdOf(VIEWER_EMAIL));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_settings", Integer.class))
                .isZero();
    }
}
