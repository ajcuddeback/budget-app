package com.budgetowl.notify.service;

import com.budgetowl.auth.domain.UserAccount;
import com.budgetowl.auth.persistence.UserAccountRepository;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.service.BankConnectionService;
import com.budgetowl.bank.service.BankViews;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.notify.domain.NotificationEvent;
import com.budgetowl.notify.domain.NotificationSettings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * What a member should hear about now (docs/features/notifications.md rules 11 and 12).
 *
 * <p><b>Worked out as the member.</b> Bills come from {@link BillService#list} and connections from
 * {@link BankConnectionService#list}, called with the member's own id: the same household-scoped,
 * membership-checked reads their own screens make. A member who has left gets a refusal there, and
 * so nothing; nothing here reads a table directly.
 *
 * <p>System health alerts are the instance administrator's alone, checked from the stored flag at
 * every pass, so one who stops being the administrator stops hearing about the server.
 */
@Service
public class AlertFinder {

    /** A connection that keeps failing in a way that may clear is reported after this long. */
    static final Duration NOT_SYNCING_AFTER = Duration.ofHours(24);

    private static final Set<ConnectionStatus> STOPPED =
            Set.of(
                    ConnectionStatus.NEEDS_RECONNECT,
                    ConnectionStatus.SUSPENDED,
                    ConnectionStatus.KEY_UNAVAILABLE);

    private static final Set<ConnectionStatus> STRUGGLING =
            Set.of(
                    ConnectionStatus.PROVIDER_DOWN,
                    ConnectionStatus.PARTIAL,
                    ConnectionStatus.RATE_LIMITED);

    private final BillService bills;
    private final BankConnectionService connections;
    private final SecretSealer sealer;
    private final BackgroundJobs jobs;
    private final UserAccountRepository users;
    private final InstanceSettingsRepository instance;
    private final Clock clock;

    public AlertFinder(
            BillService bills,
            BankConnectionService connections,
            SecretSealer sealer,
            BackgroundJobs jobs,
            UserAccountRepository users,
            InstanceSettingsRepository instance,
            Clock clock) {
        this.bills = bills;
        this.connections = connections;
        this.sealer = sealer;
        this.jobs = jobs;
        this.users = users;
        this.instance = instance;
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Every alert the member's switches ask for, standing now, in a stable order. */
    public List<Alert> find(NotificationSettings settings) {
        UUID member = settings.userId();
        List<Alert> found = new ArrayList<>();
        if (settings.billsDue() || settings.debtPaymentsDue()) {
            found.addAll(due(member, settings));
        }
        // With bank connections switched off nothing syncs, so nothing about a sync is news.
        if (settings.bankSync()
                && sealer.isConfigured()
                && instance.findBankConnectionsEnabled().orElse(false)) {
            found.addAll(bank(member));
        }
        if (settings.systemHealth() && isAdministrator(member)) {
            found.addAll(health(jobs.statuses()));
        }
        return List.copyOf(found);
    }

    private boolean isAdministrator(UUID member) {
        return users.findById(member).map(UserAccount::isInstanceAdministrator).orElse(false);
    }

    /**
     * A job whose last run failed, at most once per job per day (UTC): a job failing every ten
     * minutes is one message, not a hundred, and a restart, which clears the run records, cannot
     * repeat the day's.
     */
    static List<Alert> health(List<JobStatus> statuses) {
        List<Alert> found = new ArrayList<>();
        for (JobStatus status : statuses) {
            boolean failed =
                    status.lastResult() == JobResult.FAILED
                            || status.lastResult() == JobResult.PARTLY_FAILED;
            if (!failed || status.lastFinishedAt() == null) {
                continue;
            }
            LocalDate day = LocalDate.ofInstant(status.lastFinishedAt(), ZoneOffset.UTC);
            found.add(
                    Alert.job(
                            "HEALTH:" + status.key() + ":" + day,
                            NotificationContent.jobLabel(status.key())));
        }
        return List.copyOf(found);
    }

    private List<Alert> due(UUID member, NotificationSettings settings) {
        LocalDate today = today();
        LocalDate last = today.plusDays(settings.leadDays());
        Map<String, Alert> found = new LinkedHashMap<>();
        for (YearMonth month = YearMonth.from(today);
                !month.isAfter(YearMonth.from(last));
                month = month.plusMonths(1)) {
            for (BillView bill : bills.list(member, month, false).bills()) {
                if (!bill.active() || bill.ended()) {
                    continue;
                }
                boolean debt = bill.debt() != null;
                if (debt ? !settings.debtPaymentsDue() : !settings.billsDue()) {
                    continue;
                }
                for (OccurrenceView occurrence : bill.occurrences()) {
                    if (stillDue(occurrence, today, last)) {
                        String key = "BILL:" + bill.id() + ":" + occurrence.dueDate();
                        found.putIfAbsent(
                                key,
                                Alert.bill(
                                        debt
                                                ? NotificationEvent.DEBT_PAYMENT_DUE
                                                : NotificationEvent.BILL_DUE,
                                        key,
                                        occurrence.dueDate(),
                                        bill.name(),
                                        occurrence.expectedAmount()));
                    }
                }
            }
        }
        return List.copyOf(found.values());
    }

    private static boolean stillDue(OccurrenceView occurrence, LocalDate today, LocalDate last) {
        return occurrence.status() == OccurrenceStatus.DUE
                && !occurrence.beforeStart()
                && !occurrence.afterEnd()
                && !occurrence.dueDate().isBefore(today)
                && !occurrence.dueDate().isAfter(last);
    }

    private List<Alert> bank(UUID member) {
        Instant now = clock.instant();
        List<Alert> found = new ArrayList<>();
        for (BankViews.Connection connection : connections.list(member)) {
            Optional<Alert.BankTrouble> trouble = trouble(connection, now);
            if (trouble.isEmpty()) {
                continue;
            }
            String since =
                    connection.lastSuccessAt() == null
                            ? "never"
                            : Long.toString(connection.lastSuccessAt().getEpochSecond());
            found.add(
                    Alert.bank(
                            "BANK:" + connection.id() + ":" + trouble.get() + ":" + since,
                            connection.links().stream().map(BankViews.Link::accountName).toList(),
                            trouble.get()));
        }
        return List.copyOf(found);
    }

    static Optional<Alert.BankTrouble> trouble(BankViews.Connection connection, Instant now) {
        ConnectionStatus status = connection.status();
        if (STOPPED.contains(status)) {
            return Optional.of(
                    switch (status) {
                        case NEEDS_RECONNECT -> Alert.BankTrouble.NEEDS_RELINKING;
                        case SUSPENDED -> Alert.BankTrouble.PAUSED;
                        default -> Alert.BankTrouble.KEY_MISSING;
                    });
        }
        if (STRUGGLING.contains(status)) {
            Instant success = connection.lastSuccessAt();
            boolean stale =
                    success == null
                            ? connection.lastSyncAt() != null
                            : success.isBefore(now.minus(NOT_SYNCING_AFTER));
            return stale ? Optional.of(Alert.BankTrouble.NOT_SYNCING) : Optional.empty();
        }
        return Optional.empty();
    }
}
