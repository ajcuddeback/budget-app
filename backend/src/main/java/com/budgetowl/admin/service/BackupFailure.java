package com.budgetowl.admin.service;

import java.time.Instant;

/**
 * The latest backup attempt that did not finish, as {@code deploy/backup.sh} noted it
 * (docs/features/system-health.md, ADR-0070).
 *
 * @param state whether there is a note, and whether it could be read
 * @param failedAt when the attempt stopped
 * @param reason the stage it stopped at: one fixed word ({@code settings}, {@code database}, {@code
 *     dump}, {@code check}, {@code sign}, {@code rotation}), never a message. A word this server
 *     does not know is passed on for the clients to call "it stopped"
 */
public record BackupFailure(BackupRecord.State state, Instant failedAt, String reason) {

    static BackupFailure none() {
        return new BackupFailure(BackupRecord.State.NONE, null, null);
    }

    static BackupFailure unreadable() {
        return new BackupFailure(BackupRecord.State.UNREADABLE, null, null);
    }

    static BackupFailure recorded(Instant failedAt, String reason) {
        return new BackupFailure(BackupRecord.State.RECORDED, failedAt, reason);
    }

    /**
     * Whether this failure is the latest news about backups: there is no good backup, or this
     * attempt did not come before the last good one. A good backup deletes the note too; this is
     * the rule for a note left by an older script, or by a rotation that failed after a good backup
     * in the same run (which is news, and which the same second does not hide).
     */
    public boolean isLatest(BackupRecord backup) {
        if (state != BackupRecord.State.RECORDED) {
            return false;
        }
        return backup.state() != BackupRecord.State.RECORDED
                || !failedAt.isBefore(backup.finishedAt());
    }
}
