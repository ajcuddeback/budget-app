package com.budgetowl.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.admin.service.BackupRecord.State;
import com.budgetowl.config.HealthProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The backup record is written by another program on the host, so it is read as untrusted: held to
 * its exact shape, or not believed at all (ADR-0070).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BackupRecordReaderTest {

    /** Exactly what deploy/backup.sh writes; tools/deploy-check.sh proves the script's half. */
    static final String WRITTEN_BY_THE_SCRIPT =
            """
            # Written by deploy/backup.sh after each good backup. Read by Admin, System health.
            format=1
            finished_at=2026-12-22T03:00:12Z
            size_bytes=48213
            encrypted=yes
            label=
            database_disk_free_bytes=40000000000
            database_disk_total_bytes=100000000000
            backup_disk_free_bytes=5000000000
            backup_disk_total_bytes=100000000000
            """;

    /** The server's clock in these tests: the morning after the record was written. */
    static final Instant NOW = Instant.parse("2026-12-22T09:00:00Z");

    @TempDir Path folder;

    private BackupRecordReader readerOf(Path file) {
        return new BackupRecordReader(
                new HealthProperties(file, Duration.ofHours(48), 10),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void reads_what_the_backup_script_writes() {
        BackupRecord record = BackupRecordReader.parse(WRITTEN_BY_THE_SCRIPT, NOW);

        assertThat(record.state()).isEqualTo(State.RECORDED);
        assertThat(record.finishedAt()).isEqualTo(Instant.parse("2026-12-22T03:00:12Z"));
        assertThat(record.sizeBytes()).isEqualTo(48213L);
        assertThat(record.encrypted()).isTrue();
        assertThat(record.label()).isNull();
        assertThat(record.databaseDisk().freePercent()).isEqualTo(40);
        assertThat(record.backupDisk().freePercent()).isEqualTo(5);
    }

    @Test
    void no_file_is_no_record_and_not_an_error() {
        assertThat(readerOf(folder.resolve("last-backup")).read().state()).isEqualTo(State.NONE);
    }

    @Test
    void a_file_is_read_from_disk() throws IOException {
        Path file = Files.writeString(folder.resolve("last-backup"), WRITTEN_BY_THE_SCRIPT);

        assertThat(readerOf(file).read().sizeBytes()).isEqualTo(48213L);
    }

    @Test
    void a_label_is_kept_when_it_has_the_scripts_shape() {
        BackupRecord record =
                BackupRecordReader.parse(
                        WRITTEN_BY_THE_SCRIPT.replace("label=", "label=pre-upgrade"), NOW);

        assertThat(record.label()).isEqualTo("pre-upgrade");
    }

    @Test
    void a_disk_figure_that_does_not_add_up_is_left_out_rather_than_believed() {
        BackupRecord record =
                BackupRecordReader.parse(
                        WRITTEN_BY_THE_SCRIPT
                                .replace(
                                        "database_disk_total_bytes=100000000000",
                                        "database_disk_total_bytes=0")
                                .replace(
                                        "backup_disk_free_bytes=5000000000",
                                        "backup_disk_free_bytes=-1"),
                        NOW);

        assertThat(record.state()).isEqualTo(State.RECORDED);
        assertThat(record.databaseDisk()).isNull();
        assertThat(record.backupDisk()).isNull();
    }

    @Test
    void anything_off_its_shape_is_unreadable_and_nothing_of_it_is_passed_on() {
        for (String broken :
                new String[] {
                    "",
                    "root:x:0:0:root:/root:/bin/bash\n",
                    WRITTEN_BY_THE_SCRIPT.replace("format=1", "format=2"),
                    WRITTEN_BY_THE_SCRIPT.replace("2026-12-22T03:00:12Z", "last night"),
                    WRITTEN_BY_THE_SCRIPT.replace("size_bytes=48213", "size_bytes=48 kB"),
                    WRITTEN_BY_THE_SCRIPT.replace("encrypted=yes", "encrypted=maybe"),
                    WRITTEN_BY_THE_SCRIPT.replace("label=", "label=/mnt/backups/<b>"),
                    WRITTEN_BY_THE_SCRIPT + "a line with no equals sign\n"
                }) {
            BackupRecord record = BackupRecordReader.parse(broken, NOW);

            assertThat(record.state()).as(broken).isEqualTo(State.UNREADABLE);
            assertThat(record.label()).isNull();
            assertThat(record.finishedAt()).isNull();
        }
    }

    @Test
    void a_link_is_not_followed() throws IOException {
        Path elsewhere = Files.writeString(folder.resolve("elsewhere"), WRITTEN_BY_THE_SCRIPT);
        Path link = Files.createSymbolicLink(folder.resolve("last-backup"), elsewhere);

        assertThat(readerOf(link).read().state()).isEqualTo(State.UNREADABLE);
    }

    @Test
    void a_file_far_larger_than_a_record_is_not_read() throws IOException {
        Path file =
                Files.writeString(
                        folder.resolve("last-backup"),
                        WRITTEN_BY_THE_SCRIPT + "#".repeat(BackupRecordReader.MAXIMUM_BYTES));

        assertThat(readerOf(file).read().state()).isEqualTo(State.UNREADABLE);
    }

    @Test
    void a_folder_where_the_file_should_be_is_unreadable() throws IOException {
        Path directory = Files.createDirectory(folder.resolve("last-backup"));

        assertThat(readerOf(directory).read().state()).isEqualTo(State.UNREADABLE);
    }

    // ------------------------------------------------------------ times, sizes and slow reads

    @Test
    void a_time_must_be_exactly_the_scripts_shape() {
        for (String time :
                new String[] {
                    "+1000000000-01-01T00:00:00Z",
                    "2026-12-22T03:00:12.5Z",
                    "2026-12-22T03:00:12+01:00",
                    "2026-13-22T03:00:12Z",
                    "2026-12-22 03:00:12Z"
                }) {
            BackupRecord record =
                    BackupRecordReader.parse(
                            WRITTEN_BY_THE_SCRIPT.replace("2026-12-22T03:00:12Z", time), NOW);

            assertThat(record.state()).as(time).isEqualTo(State.UNREADABLE);
        }
    }

    @Test
    void a_time_ahead_of_the_servers_clock_is_believed_only_within_the_skew() {
        String nearlyNow = NOW.plus(BackupRecordReader.FUTURE_SKEW).toString().replace(".000", "");
        String tooFar = NOW.plus(BackupRecordReader.FUTURE_SKEW).plusSeconds(1).toString();

        assertThat(
                        BackupRecordReader.parse(
                                        WRITTEN_BY_THE_SCRIPT.replace(
                                                "2026-12-22T03:00:12Z", nearlyNow),
                                        NOW)
                                .state())
                .isEqualTo(State.RECORDED);
        assertThat(
                        BackupRecordReader.parse(
                                        WRITTEN_BY_THE_SCRIPT.replace(
                                                "2026-12-22T03:00:12Z", tooFar),
                                        NOW)
                                .state())
                .isEqualTo(State.UNREADABLE);
    }

    @Test
    void a_size_longer_than_fifteen_digits_is_not_believed() {
        assertThat(
                        BackupRecordReader.parse(
                                        WRITTEN_BY_THE_SCRIPT.replace(
                                                "size_bytes=48213", "size_bytes=9999999999999999"),
                                        NOW)
                                .state())
                .isEqualTo(State.UNREADABLE);
        BackupRecord record =
                BackupRecordReader.parse(
                        WRITTEN_BY_THE_SCRIPT
                                .replace(
                                        "database_disk_free_bytes=40000000000",
                                        "database_disk_free_bytes=999999999999999999")
                                .replace(
                                        "database_disk_total_bytes=100000000000",
                                        "database_disk_total_bytes=999999999999999999"),
                        NOW);
        assertThat(record.databaseDisk()).isNull();
    }

    @Test
    void the_free_share_cannot_overflow_into_a_wrong_answer() {
        long huge = 999_999_999_999_999_999L;

        assertThat(new BackupRecord.Disk(huge, huge).freePercent()).isEqualTo(100);
        assertThat(new BackupRecord.Disk(huge / 10, huge).freePercent()).isEqualTo(9);
        assertThat(new BackupRecord.Disk(Long.MAX_VALUE, Long.MAX_VALUE).freePercent())
                .isEqualTo(100);
        assertThat(new BackupRecord.Disk(999_999_999_999_999L, 999_999_999_999_999L).freePercent())
                .isEqualTo(100);
        assertThat(new BackupRecord.Disk(5, 0).freePercent()).isZero();
    }

    @Test
    void a_read_that_does_not_come_back_in_time_is_unreadable() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            String answer =
                    BackupRecordReader.withTimeout(
                            executor,
                            () -> {
                                Thread.sleep(5_000);
                                return "late";
                            },
                            Duration.ofMillis(200),
                            "unreadable");
            String failed =
                    BackupRecordReader.withTimeout(
                            executor,
                            () -> {
                                throw new java.io.IOException("/srv/secret/path");
                            },
                            Duration.ofSeconds(1),
                            "unreadable");

            assertThat(answer).isEqualTo("unreadable");
            assertThat(failed).isEqualTo("unreadable");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void a_pipe_where_the_record_should_be_is_unreadable_and_does_not_block() throws Exception {
        Path pipe = folder.resolve("last-backup");
        Path tool = Path.of("/usr/bin/mkfifo");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isExecutable(tool), "needs mkfifo");
        Process mkfifo = new ProcessBuilder(tool.toString(), pipe.toString()).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(mkfifo.waitFor() == 0, "needs mkfifo");

        long started = System.nanoTime();
        assertThat(readerOf(pipe).read().state()).isEqualTo(State.UNREADABLE);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    }

    // ------------------------------------------------------------------------- failure note

    static final String FAILURE_WRITTEN_BY_THE_SCRIPT =
            """
            # Written by deploy/backup.sh when a backup fails. Read by Admin -> System health.
            format=1
            failed_at=2026-12-22T03:00:40Z
            reason=dump
            """;

    @Test
    void reads_the_failure_note_the_script_writes() {
        BackupFailure failure = BackupRecordReader.parseFailure(FAILURE_WRITTEN_BY_THE_SCRIPT, NOW);

        assertThat(failure.state()).isEqualTo(State.RECORDED);
        assertThat(failure.failedAt()).isEqualTo(Instant.parse("2026-12-22T03:00:40Z"));
        assertThat(failure.reason()).isEqualTo("dump");
    }

    @Test
    void the_failure_note_is_read_beside_the_record_and_by_the_same_rules() throws IOException {
        Path record = folder.resolve("last-backup");
        BackupRecordReader reader = readerOf(record);
        assertThat(reader.readFailure().state()).isEqualTo(State.NONE);

        Files.writeString(folder.resolve("last-backup-failure"), FAILURE_WRITTEN_BY_THE_SCRIPT);
        assertThat(reader.readFailure().reason()).isEqualTo("dump");

        Files.delete(folder.resolve("last-backup-failure"));
        Files.createSymbolicLink(
                folder.resolve("last-backup-failure"),
                Files.writeString(folder.resolve("elsewhere"), FAILURE_WRITTEN_BY_THE_SCRIPT));
        assertThat(reader.readFailure().state()).isEqualTo(State.UNREADABLE);
    }

    @Test
    void a_failure_note_off_its_shape_is_unreadable_and_nothing_of_it_is_passed_on() {
        for (String broken :
                new String[] {
                    "",
                    FAILURE_WRITTEN_BY_THE_SCRIPT.replace("format=1", "format=2"),
                    FAILURE_WRITTEN_BY_THE_SCRIPT.replace(
                            "2026-12-22T03:00:40Z", "+1000000000-01-01T00:00:00Z"),
                    FAILURE_WRITTEN_BY_THE_SCRIPT.replace(
                            "2026-12-22T03:00:40Z", "2027-01-01T00:00:00Z"),
                    FAILURE_WRITTEN_BY_THE_SCRIPT.replace(
                            "reason=dump", "reason=pg_dump: connection to /var/run failed"),
                    FAILURE_WRITTEN_BY_THE_SCRIPT.replace("reason=dump", "reason="),
                    FAILURE_WRITTEN_BY_THE_SCRIPT.replace("reason=dump\n", ""),
                    FAILURE_WRITTEN_BY_THE_SCRIPT + "error: something\n"
                }) {
            BackupFailure failure = BackupRecordReader.parseFailure(broken, NOW);

            assertThat(failure.state()).as(broken).isEqualTo(State.UNREADABLE);
            assertThat(failure.reason()).isNull();
        }
    }
}
