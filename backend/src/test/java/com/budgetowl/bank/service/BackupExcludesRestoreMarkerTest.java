package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Restore detection rests on one line of the backup script (rule 4b, control C4). */
class BackupExcludesRestoreMarkerTest {

    @Test
    void leavesTheRestoreMarkersDataOutOfEveryDump() throws IOException {
        String script = Files.readString(Path.of("..", "deploy", "backup.sh"));

        assertThat(script).contains("--exclude-table-data=instance_restore_marker");
    }
}
