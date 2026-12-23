package com.budgetowl.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.admin.service.BackupRecord.State;
import com.budgetowl.config.HealthProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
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

    @TempDir Path folder;

    private BackupRecordReader readerOf(Path file) {
        return new BackupRecordReader(new HealthProperties(file, Duration.ofHours(48), 10));
    }

    @Test
    void reads_what_the_backup_script_writes() {
        BackupRecord record = BackupRecordReader.parse(WRITTEN_BY_THE_SCRIPT);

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
                        WRITTEN_BY_THE_SCRIPT.replace("label=", "label=pre-upgrade"));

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
                                        "backup_disk_free_bytes=-1"));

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
            BackupRecord record = BackupRecordReader.parse(broken);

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
}
