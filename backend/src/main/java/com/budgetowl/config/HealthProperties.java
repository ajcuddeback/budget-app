package com.budgetowl.config;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.health.*}: where System health finds the last backup's record, and when it
 * starts pointing at something (docs/features/system-health.md, ADR-0070).
 *
 * <p>The thresholds are cues, not alarms: each one adds a gently worded line to the page and
 * changes nothing else. They are configuration rather than admin settings because nobody has asked
 * to change them, and a setting nobody asked for is one more thing to explain.
 *
 * @param backupStatusFile the small file {@code deploy/backup.sh} writes after each good backup,
 *     mounted read-only into the api container by {@code docker-compose.yml}. Absent means "No
 *     backup record", never an error. Its path is never sent to a client
 * @param backupStaleAfter a backup older than this is pointed at. Two days: a nightly backup that
 *     failed once is not yet worth a word; two in a row is
 * @param diskFreeWarningPercent free space on a disk below this share of it is pointed at
 */
@ConfigurationProperties("budgetowl.health")
public record HealthProperties(
        @DefaultValue("/var/lib/budgetowl/status/last-backup") Path backupStatusFile,
        @DefaultValue("48h") Duration backupStaleAfter,
        @DefaultValue("10") int diskFreeWarningPercent) {

    public HealthProperties {
        if (backupStaleAfter.isNegative() || backupStaleAfter.isZero()) {
            throw new IllegalArgumentException(
                    "budgetowl.health.backup-stale-after must be above zero");
        }
        if (diskFreeWarningPercent < 1 || diskFreeWarningPercent > 99) {
            throw new IllegalArgumentException(
                    "budgetowl.health.disk-free-warning-percent must be between 1 and 99");
        }
    }
}
