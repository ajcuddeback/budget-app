package com.budgetowl.admin.service;

import java.math.BigInteger;
import java.time.Instant;

/**
 * The last good backup, as {@code deploy/backup.sh} recorded it.
 *
 * @param state whether there is a record, and whether it could be read
 * @param finishedAt when the backup was complete and signed
 * @param sizeBytes the backup file's size
 * @param encrypted whether it was written encrypted (age or gpg)
 * @param label its label, e.g. {@code pre-upgrade}; null for a nightly backup
 * @param databaseDisk the database volume's space when the backup was taken, as {@code df} saw it
 *     inside the database container; null if the script could not say
 * @param backupDisk the backup folder's disk at the same moment; null if it could not say
 */
public record BackupRecord(
        State state,
        Instant finishedAt,
        Long sizeBytes,
        Boolean encrypted,
        String label,
        Disk databaseDisk,
        Disk backupDisk) {

    /** On the wire as its name. */
    public enum State {
        /** A record was read. */
        RECORDED,
        /** There is no record: no backup has run since this was built, or none is mounted. */
        NONE,
        /** A file is there but is not a record this server can read. */
        UNREADABLE
    }

    /** Free and total bytes on one filesystem. */
    public record Disk(long freeBytes, long totalBytes) {

        /**
         * The whole-number share that is free, rounded down so a cue is never late. In {@link
         * BigInteger}, so no pair of sizes can overflow it into a wrong answer; 0 to 100.
         */
        public int freePercent() {
            if (totalBytes <= 0 || freeBytes <= 0) {
                return 0;
            }
            long free = Math.min(freeBytes, totalBytes);
            return BigInteger.valueOf(free)
                    .multiply(BigInteger.valueOf(100))
                    .divide(BigInteger.valueOf(totalBytes))
                    .intValue();
        }
    }

    static BackupRecord none() {
        return new BackupRecord(State.NONE, null, null, null, null, null, null);
    }

    static BackupRecord unreadable() {
        return new BackupRecord(State.UNREADABLE, null, null, null, null, null, null);
    }

    static BackupRecord recorded(
            Instant finishedAt,
            long sizeBytes,
            boolean encrypted,
            String label,
            Disk databaseDisk,
            Disk backupDisk) {
        return new BackupRecord(
                State.RECORDED, finishedAt, sizeBytes, encrypted, label, databaseDisk, backupDisk);
    }
}
