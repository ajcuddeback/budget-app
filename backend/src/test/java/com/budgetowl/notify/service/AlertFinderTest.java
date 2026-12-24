package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.service.BankViews;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AlertFinderTest {

    private static final Instant NOW = Instant.parse("2026-12-24T09:00:00Z");

    private static BankViews.Connection connection(
            ConnectionStatus status, Instant lastSync, Instant lastSuccess) {
        return new BankViews.Connection(
                UUID.randomUUID(),
                status,
                null,
                true,
                lastSync,
                lastSuccess,
                List.of(),
                List.of(),
                0,
                null,
                null,
                List.of());
    }

    @Test
    void aConnectionThatHasStoppedIsReportedAtOnce() {
        assertThat(AlertFinder.trouble(connection(ConnectionStatus.NEEDS_RECONNECT, NOW, NOW), NOW))
                .contains(Alert.BankTrouble.NEEDS_RELINKING);
        assertThat(AlertFinder.trouble(connection(ConnectionStatus.SUSPENDED, NOW, NOW), NOW))
                .contains(Alert.BankTrouble.PAUSED);
        assertThat(AlertFinder.trouble(connection(ConnectionStatus.KEY_UNAVAILABLE, NOW, NOW), NOW))
                .contains(Alert.BankTrouble.KEY_MISSING);
    }

    @Test
    void aConnectionThatIsStrugglingIsReportedOnlyAfterADayWithoutSuccess() {
        Instant recent = NOW.minus(Duration.ofHours(3));
        Instant old = NOW.minus(Duration.ofHours(25));

        assertThat(
                        AlertFinder.trouble(
                                connection(ConnectionStatus.PROVIDER_DOWN, NOW, recent), NOW))
                .isEmpty();
        assertThat(AlertFinder.trouble(connection(ConnectionStatus.PROVIDER_DOWN, NOW, old), NOW))
                .contains(Alert.BankTrouble.NOT_SYNCING);
        assertThat(AlertFinder.trouble(connection(ConnectionStatus.PARTIAL, NOW, null), NOW))
                .contains(Alert.BankTrouble.NOT_SYNCING);
    }

    @Test
    void aHealthyConnectionIsNotReported() {
        assertThat(AlertFinder.trouble(connection(ConnectionStatus.OK, NOW, NOW), NOW)).isEmpty();
    }

    @Test
    void aFailedJobIsOneAlertPerJobPerDayAndAHealthyOneIsNone() {
        JobStatus failed =
                new JobStatus(
                        "BANK_SYNC",
                        Duration.ofMinutes(10),
                        false,
                        NOW,
                        NOW,
                        JobResult.FAILED,
                        null,
                        3);
        JobStatus fine =
                new JobStatus(
                        "METAL_PRICES",
                        Duration.ofMinutes(5),
                        false,
                        NOW,
                        NOW,
                        JobResult.SUCCEEDED,
                        NOW,
                        0);
        JobStatus off =
                new JobStatus(
                        "INVESTMENT_PRICES",
                        Duration.ofMinutes(15),
                        false,
                        NOW,
                        NOW,
                        JobResult.SKIPPED,
                        NOW,
                        0);

        List<Alert> alerts = AlertFinder.health(List.of(failed, fine, off));

        assertThat(alerts).extracting(Alert::key).containsExactly("HEALTH:BANK_SYNC:2026-12-24");
        assertThat(alerts.getFirst().name()).isEqualTo("bank sync");
    }
}
