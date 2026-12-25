package com.budgetowl.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.budgetowl.admin.service.SystemHealthView.Warning;
import com.budgetowl.admin.service.SystemHealthView.WarningCode;
import com.budgetowl.bank.service.ConnectionsKeyCheck;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import com.budgetowl.config.HealthProperties;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The cues System health gives, and where each one starts: a backup older than two days, a disk
 * under a tenth free, a job whose last run failed or that has stopped running
 * (docs/features/system-health.md).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SystemHealthWarningsTest {

    private static final Instant STARTED = Instant.parse("2026-12-20T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-23T12:00:00Z");

    private final SystemHealthService service =
            new SystemHealthService(
                    mock(AdministratorAccess.class),
                    mock(DatabaseHealthReader.class),
                    mock(BackupRecordReader.class),
                    new BackgroundJobs(Clock.fixed(STARTED, ZoneOffset.UTC)),
                    new SchemaAtStartup(),
                    new HealthProperties(Path.of("unused"), Duration.ofHours(48), 10),
                    SecretSealer.fromBase64("", ""),
                    mock(ConnectionsKeyCheck.class),
                    Clock.fixed(STARTED, ZoneOffset.UTC),
                    "0.7.0");

    private static BackupRecord backupAt(Instant finished) {
        return backup(finished, new BackupRecord.Disk(50, 100), new BackupRecord.Disk(50, 100));
    }

    private static BackupRecord backup(
            Instant finished, BackupRecord.Disk database, BackupRecord.Disk folder) {
        return BackupRecord.recorded(finished, 1000, true, null, database, folder);
    }

    private static JobStatus job(JobResult last, Instant finished) {
        return new JobStatus(
                "METAL_PRICES",
                Duration.ofMinutes(5),
                false,
                finished,
                finished,
                last,
                null,
                last == JobResult.SUCCEEDED ? 0 : 1);
    }

    private List<WarningCode> codes(BackupRecord backup, List<JobStatus> jobs) {
        return service.warnings(NOW, backup, BackupFailure.none(), jobs).stream()
                .map(Warning::code)
                .toList();
    }

    @Test
    void a_recent_backup_on_roomy_disks_and_jobs_that_worked_say_nothing() {
        assertThat(
                        codes(
                                backupAt(NOW.minus(Duration.ofHours(20))),
                                List.of(job(JobResult.SUCCEEDED, NOW))))
                .isEmpty();
    }

    @Test
    void no_record_and_an_unreadable_one_each_have_their_own_cue() {
        assertThat(codes(BackupRecord.none(), List.of()))
                .containsExactly(WarningCode.NO_BACKUP_RECORD);
        assertThat(codes(BackupRecord.unreadable(), List.of()))
                .containsExactly(WarningCode.BACKUP_UNREADABLE);
    }

    @Test
    void a_backup_is_old_after_two_days_and_not_a_minute_before() {
        assertThat(codes(backupAt(NOW.minus(Duration.ofHours(48))), List.of())).isEmpty();
        assertThat(codes(backupAt(NOW.minus(Duration.ofHours(48)).minusSeconds(60)), List.of()))
                .containsExactly(WarningCode.BACKUP_OLD);
    }

    @Test
    void a_disk_is_low_under_ten_percent_free() {
        BackupRecord tenPercent =
                backup(NOW, new BackupRecord.Disk(10, 100), new BackupRecord.Disk(10, 100));
        BackupRecord justUnder =
                backup(NOW, new BackupRecord.Disk(99, 1000), new BackupRecord.Disk(9, 100));

        assertThat(codes(tenPercent, List.of())).isEmpty();
        assertThat(codes(justUnder, List.of()))
                .containsExactly(WarningCode.DATABASE_DISK_LOW, WarningCode.BACKUP_DISK_LOW);
    }

    @Test
    void a_disk_the_script_could_not_read_is_not_guessed_at() {
        assertThat(codes(backup(NOW, null, null), List.of())).isEmpty();
    }

    @Test
    void a_job_whose_last_run_failed_or_partly_failed_names_itself() {
        List<Warning> failed =
                service.warnings(
                        NOW,
                        backupAt(NOW),
                        BackupFailure.none(),
                        List.of(job(JobResult.FAILED, NOW)));
        List<Warning> partly =
                service.warnings(
                        NOW,
                        backupAt(NOW),
                        BackupFailure.none(),
                        List.of(job(JobResult.PARTLY_FAILED, NOW)));
        List<Warning> off =
                service.warnings(
                        NOW,
                        backupAt(NOW),
                        BackupFailure.none(),
                        List.of(job(JobResult.SKIPPED, NOW)));

        assertThat(failed).containsExactly(new Warning(WarningCode.JOB_FAILED, "METAL_PRICES"));
        assertThat(partly).containsExactly(new Warning(WarningCode.JOB_FAILED, "METAL_PRICES"));
        assertThat(off).isEmpty();
    }

    @Test
    void a_job_that_has_not_finished_in_two_intervals_and_a_quarter_hour_is_overdue() {
        // Every five minutes: overdue once 25 minutes have passed since it last finished.
        Instant onTime = NOW.minus(Duration.ofMinutes(25));
        Instant late = onTime.minusSeconds(1);

        assertThat(codes(backupAt(NOW), List.of(job(JobResult.SUCCEEDED, onTime)))).isEmpty();
        assertThat(codes(backupAt(NOW), List.of(job(JobResult.SUCCEEDED, late))))
                .containsExactly(WarningCode.JOB_OVERDUE);
    }

    @Test
    void a_job_that_never_ran_is_overdue_counted_from_when_the_server_started() {
        JobStatus never =
                new JobStatus("BANK_SYNC", Duration.ofHours(6), false, null, null, null, null, 0);

        // Started three and a half days before NOW; twice six hours and a quarter has long passed.
        assertThat(codes(backupAt(NOW), List.of(never))).containsExactly(WarningCode.JOB_OVERDUE);
    }

    // ------------------------------------------------------------------- a failed attempt

    private List<Warning> withFailure(BackupRecord backup, BackupFailure failure) {
        return service.warnings(NOW, backup, failure, List.of());
    }

    @Test
    void a_failed_attempt_is_pointed_at_at_once_first_and_with_its_time() {
        Instant failedAt = NOW.minus(Duration.ofMinutes(10));
        List<Warning> found =
                withFailure(
                        backupAt(NOW.minus(Duration.ofHours(20))),
                        BackupFailure.recorded(failedAt, "dump"));

        // Not waiting for the last good backup to turn two days old.
        assertThat(found).containsExactly(new Warning(WarningCode.BACKUP_FAILED, null, failedAt));
    }

    @Test
    void a_later_good_backup_clears_it() {
        BackupFailure failure = BackupFailure.recorded(NOW.minus(Duration.ofHours(30)), "dump");

        assertThat(withFailure(backupAt(NOW.minus(Duration.ofHours(6))), failure)).isEmpty();
        assertThat(failure.isLatest(backupAt(NOW.minus(Duration.ofHours(6))))).isFalse();
    }

    @Test
    void a_failure_in_the_same_second_as_the_good_backup_is_still_news() {
        // A rotation that fails after a good backup, within one run.
        Instant same = NOW.minus(Duration.ofHours(1));

        assertThat(withFailure(backupAt(same), BackupFailure.recorded(same, "rotation")))
                .extracting(Warning::code)
                .containsExactly(WarningCode.BACKUP_FAILED);
    }

    @Test
    void with_no_good_backup_ever_the_failure_says_it_and_no_record_is_not_said_twice() {
        Instant failedAt = NOW.minus(Duration.ofMinutes(3));

        assertThat(withFailure(BackupRecord.none(), BackupFailure.recorded(failedAt, "database")))
                .containsExactly(new Warning(WarningCode.BACKUP_FAILED, null, failedAt));
    }

    @Test
    void an_unreadable_failure_note_is_named_once_and_nothing_of_it_is_guessed() {
        assertThat(withFailure(backupAt(NOW), BackupFailure.unreadable()))
                .extracting(Warning::code)
                .containsExactly(WarningCode.BACKUP_UNREADABLE);
        assertThat(withFailure(BackupRecord.unreadable(), BackupFailure.unreadable()))
                .extracting(Warning::code)
                .containsExactly(WarningCode.BACKUP_UNREADABLE);
        assertThat(withFailure(BackupRecord.none(), BackupFailure.unreadable()))
                .extracting(Warning::code)
                .containsExactly(WarningCode.BACKUP_UNREADABLE);
    }
}
