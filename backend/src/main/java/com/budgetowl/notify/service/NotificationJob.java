package com.budgetowl.notify.service;

import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.common.DomainException;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.NotificationProperties;
import com.budgetowl.instance.domain.InstanceSettings;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.notify.domain.DeliveryStatus;
import com.budgetowl.notify.domain.NotificationEvent;
import com.budgetowl.notify.domain.NotificationSettings;
import com.budgetowl.notify.persistence.NotificationRecords;
import com.budgetowl.notify.persistence.NotificationSettingsRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The scheduled sender (docs/features/notifications.md rules 13 to 17, ADR-0074 decision 6).
 *
 * <p>For each member with a destination: work out their alerts as them ({@link AlertFinder}), leave
 * out what was already sent, given up or is being sent, <b>claim</b> the rest in {@code
 * notification_deliveries} — each claim its own committed statement — and only then send, one
 * message per kind. A run, a second process or a restart that finds a claim does nothing with it.
 *
 * <p>A system actor: each household comes from the member's own row, and every read of household
 * data goes through services that check the member's membership.
 *
 * <p>Registered with System health as {@code NOTIFICATIONS} (ADR-0070). With the switch off or no
 * key each pass is {@link JobResult#SKIPPED}, which the page shows as Off.
 */
@Service
public class NotificationJob {

    /** After this many failed attempts an alert is given up (rule 16). */
    static final int MAXIMUM_ATTEMPTS = 5;

    /** How old a claim may get before the job forgets it (rule 17). */
    static final Duration KEPT_FOR = Duration.ofDays(90);

    /** This job's key on the wire (System health, ADR-0070). */
    public static final String JOB_KEY = "NOTIFICATIONS";

    private static final Logger log = LoggerFactory.getLogger(NotificationJob.class);

    private final NotificationRecords records;
    private final NotificationSettingsRepository settings;
    private final InstanceSettingsRepository instance;
    private final AlertFinder alerts;
    private final NotificationSender sender;
    private final NotificationOutcomes outcomes;
    private final SecretSealer sealer;
    private final Clock clock;
    private final TransactionTemplate readOnly;

    /** The run record System health reads. */
    private final JobRecorder job;

    public NotificationJob(
            NotificationRecords records,
            NotificationSettingsRepository settings,
            InstanceSettingsRepository instance,
            AlertFinder alerts,
            NotificationSender sender,
            NotificationOutcomes outcomes,
            SecretSealer sealer,
            Clock clock,
            PlatformTransactionManager transactions,
            BackgroundJobs jobs,
            NotificationProperties properties) {
        this.records = records;
        this.settings = settings;
        this.instance = instance;
        this.alerts = alerts;
        this.sender = sender;
        this.outcomes = outcomes;
        this.sealer = sealer;
        this.clock = clock;
        this.readOnly = new TransactionTemplate(transactions);
        this.readOnly.setReadOnly(true);
        this.job = jobs.register(JOB_KEY, properties.checkInterval());
    }

    /** What one pass did: messages delivered and messages that failed. */
    public record Pass(boolean skipped, int sent, int failed) {

        JobResult result() {
            if (skipped) {
                return JobResult.SKIPPED;
            }
            if (failed == 0) {
                return JobResult.SUCCEEDED;
            }
            return sent == 0 ? JobResult.FAILED : JobResult.PARTLY_FAILED;
        }
    }

    /** Whether a pass would do anything: the switch is on and the key is set (rules 1 and 2). */
    public boolean enabled() {
        return sealer.isConfigured()
                && instance.findCurrent()
                        .map(InstanceSettings::isNotificationsEnabled)
                        .orElse(false);
    }

    public Pass runDueWork() {
        return job.run(this::pass, Pass::result);
    }

    private Pass pass() {
        if (!enabled()) {
            return new Pass(true, 0, 0);
        }
        Instant now = clock.instant();
        records.purgeBefore(now.minus(KEPT_FOR));
        LanHosts lan =
                instance.findCurrent()
                        .map(settings -> LanHosts.of(settings.notificationsLanHosts()))
                        .orElse(LanHosts.none());
        int sent = 0;
        int failed = 0;
        for (NotificationRecords.Target target : records.everyDestination()) {
            try {
                Pass member = runFor(target, lan, now);
                sent += member.sent();
                failed += member.failed();
            } catch (DomainException refused) {
                // Not a member any more, say: nothing to send them.
                log.info(
                        "notifications not worked out userId={} code={}",
                        target.userId(),
                        refused.errorCode().code());
            } catch (RuntimeException failure) {
                // One member must not stop the others. The type only: a message could quote data.
                failed++;
                log.warn(
                        "notifications failed userId={} type={}",
                        target.userId(),
                        failure.getClass().getSimpleName());
            }
        }
        return new Pass(false, sent, failed);
    }

    private Pass runFor(NotificationRecords.Target target, LanHosts lan, Instant now) {
        Optional<NotificationSettings> found =
                readOnly.execute(
                        status ->
                                settings.findByUserIdAndHouseholdId(
                                        target.userId(), target.householdId()));
        if (found == null || found.isEmpty() || !found.get().hasDestination()) {
            return new Pass(false, 0, 0);
        }
        NotificationSettings row = found.get();
        if (row.isBackingOff(now)) {
            return new Pass(false, 0, 0);
        }
        List<Alert> standing = alerts.find(row);
        if (standing.isEmpty()) {
            return new Pass(false, 0, 0);
        }
        Map<String, DeliveryStatus> known =
                records.statuses(
                        row.householdId(),
                        row.userId(),
                        standing.stream().map(Alert::key).toList());
        Map<NotificationEvent, List<Alert>> byKind = new EnumMap<>(NotificationEvent.class);
        for (Alert alert : standing) {
            DeliveryStatus status = known.get(alert.key());
            if (status == null || status == DeliveryStatus.FAILED) {
                byKind.computeIfAbsent(alert.kind(), kind -> new ArrayList<>()).add(alert);
            }
        }
        LocalDate today = alerts.today();
        int sent = 0;
        for (List<Alert> group : byKind.values()) {
            List<Alert> claimed = claim(row, group, known, now);
            if (claimed.isEmpty()) {
                continue;
            }
            List<String> keys = claimed.stream().map(Alert::key).toList();
            NotificationMessage message =
                    NotificationContent.of(claimed, row.includeDetails(), today);
            NotificationHttpClient.Outcome outcome = sender.send(row, message, lan);
            Optional<Instant> retryAt = outcomes.record(row.userId(), row.householdId(), outcome);
            if (outcome.delivered()) {
                records.markSent(row.householdId(), row.userId(), keys, clock.instant());
                sent++;
            } else if (outcome.retryable()) {
                records.markFailed(
                        row.householdId(),
                        row.userId(),
                        keys,
                        MAXIMUM_ATTEMPTS,
                        retryAt.orElse(now.plus(NotificationSettings.FIRST_BACKOFF)),
                        clock.instant());
            } else {
                // It may have arrived: a late or refused answer is final, never sent again.
                records.markGivenUp(row.householdId(), row.userId(), keys, clock.instant());
            }
            if (!outcome.delivered()) {
                log.info(
                        "notification not delivered userId={} failure={}",
                        row.userId(),
                        outcome.failure());
                // The destination is failing: the rest wait out its backoff with it.
                return new Pass(false, sent, 1);
            }
        }
        return new Pass(false, sent, 0);
    }

    /** Claims what nobody else has, each claim committed on its own before anything is sent. */
    private List<Alert> claim(
            NotificationSettings row,
            List<Alert> group,
            Map<String, DeliveryStatus> known,
            Instant now) {
        List<Alert> claimed = new ArrayList<>();
        for (Alert alert : group) {
            boolean mine =
                    known.get(alert.key()) == DeliveryStatus.FAILED
                            ? records.claimRetry(
                                    row.householdId(),
                                    row.userId(),
                                    alert.key(),
                                    MAXIMUM_ATTEMPTS,
                                    now)
                            : records.claimNew(
                                    row.householdId(),
                                    row.userId(),
                                    alert.kind(),
                                    alert.key(),
                                    now);
            if (mine) {
                claimed.add(alert);
            }
        }
        return claimed;
    }
}
