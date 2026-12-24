package com.budgetowl.admin.service;

import com.budgetowl.config.HealthProperties;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reads the record {@code deploy/backup.sh} leaves after each good backup
 * (docs/features/system-health.md, ADR-0070).
 *
 * <p>The file is on the host, in the checkout's {@code deploy/status/}, and reaches the api
 * container through a <b>read-only</b> bind mount. Nothing in the application writes it, and
 * nothing it holds is a secret: a time, a size, whether the backup was encrypted, its label, and
 * how full two disks were. <b>Not its path, and not the backup's</b>: the folder a person keeps
 * their backups in says something about their machine, and the page has no use for it.
 *
 * <p>Read defensively, because it is written by a different program on a different machine
 * boundary: a regular file and never a link, at most {@link #MAXIMUM_BYTES}, every value held to
 * its exact shape. Anything else is {@link BackupRecord.State#UNREADABLE}, never an error and never
 * a value passed through.
 */
@Component
public class BackupRecordReader {

    /** A real record is under 400 bytes. */
    static final int MAXIMUM_BYTES = 4096;

    private static final Logger log = LoggerFactory.getLogger(BackupRecordReader.class);

    /**
     * Fifteen digits: a petabyte is sixteen, so no real disk is turned away, and no product of two
     * of them or of one and a hundred can overflow a {@code long}.
     */
    private static final Pattern DIGITS = Pattern.compile("[0-9]{1,15}");

    /**
     * Exactly what {@code date -u +%Y-%m-%dT%H:%M:%SZ} writes. {@code Instant.parse} alone also
     * takes years like {@code +1000000000}, which then overflow the arithmetic that ages a backup.
     */
    private static final Pattern INSTANT =
            Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z");

    /** A host clock this far ahead of the server's is believed; further ahead is not a time. */
    static final Duration FUTURE_SKEW = Duration.ofMinutes(5);

    /**
     * How long one read may take. The files are a few hundred bytes on a local mount; a read that
     * takes longer is a file that is not what it should be (a pipe swapped in after the check that
     * it was a regular file blocks {@code open} until something writes to it).
     */
    static final Duration READ_TIMEOUT = Duration.ofSeconds(1);

    private static final Pattern LABEL = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    /** A failure's stage: one fixed word from {@code backup.sh}'s list, never a message. */
    private static final Pattern REASON = Pattern.compile("[a-z][a-z-]{0,31}");

    /** The name {@code deploy/backup.sh} gives the failure note, beside the record. */
    static final String FAILURE_FILE = "last-backup-failure";

    private final Path file;
    private final Path failureFile;
    private final Clock clock;

    /**
     * Two threads and a short queue, so reads that never return cannot pile up: once both are stuck
     * and the queue is full, a read is refused at once and reported {@code UNREADABLE}. Daemon
     * threads, so a stuck one never holds the application open on shutdown.
     */
    private final ExecutorService reads =
            new ThreadPoolExecutor(
                    2,
                    2,
                    0,
                    TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(4),
                    runnable -> {
                        Thread thread = new Thread(runnable, "backup-record-read");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy());

    public BackupRecordReader(HealthProperties properties, Clock clock) {
        this.file = properties.backupStatusFile();
        this.failureFile = file.resolveSibling(FAILURE_FILE);
        this.clock = clock;
    }

    @PreDestroy
    void stop() {
        reads.shutdownNow();
    }

    /** What the record says now. Read on every call: it is tiny and changes nightly. */
    public BackupRecord read() {
        return switch (readWithTimeout(file)) {
            case Small.Absent ignored -> BackupRecord.none();
            case Small.Unreadable ignored -> BackupRecord.unreadable();
            case Small.Text text -> parse(text.value(), clock.instant());
        };
    }

    /**
     * The note a backup that did not finish left: when, and at which stage. Read by the same rules
     * as the record, because it is written by the same program on the other side of the same mount.
     */
    public BackupFailure readFailure() {
        return switch (readWithTimeout(failureFile)) {
            case Small.Absent ignored -> BackupFailure.none();
            case Small.Unreadable ignored -> BackupFailure.unreadable();
            case Small.Text text -> parseFailure(text.value(), clock.instant());
        };
    }

    private Small readWithTimeout(Path path) {
        return withTimeout(reads, () -> readSmall(path), READ_TIMEOUT, new Small.Unreadable());
    }

    /**
     * {@code work}'s answer, or {@code fallback} if it is refused, fails or takes longer than
     * {@code timeout}. Package-private for its test.
     */
    static <T> T withTimeout(
            ExecutorService executor, Callable<T> work, Duration timeout, T fallback) {
        Future<T> pending;
        try {
            pending = executor.submit(work);
        } catch (RejectedExecutionException busy) {
            log.warn("backup record not read reason=reads-busy");
            return fallback;
        }
        try {
            return pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException slow) {
            pending.cancel(true);
            log.warn("backup record not read reason=timeout");
            return fallback;
        } catch (ExecutionException failed) {
            log.warn("backup record not read reason=failed");
            return fallback;
        } catch (InterruptedException interrupted) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            return fallback;
        }
    }

    /** A small file's text, or why there is none. */
    sealed interface Small {
        record Absent() implements Small {}

        record Unreadable() implements Small {}

        record Text(String value) implements Small {}
    }

    /** A regular file and never a link, at most {@link #MAXIMUM_BYTES}, or not read at all. */
    private static Small readSmall(Path path) {
        try {
            BasicFileAttributes attributes =
                    Files.readAttributes(
                            path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.size() > MAXIMUM_BYTES) {
                return unreadable("not a small regular file");
            }
            byte[] bytes;
            try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                bytes = in.readNBytes(MAXIMUM_BYTES + 1);
            }
            if (bytes.length > MAXIMUM_BYTES) {
                return unreadable("larger than expected");
            }
            return new Small.Text(new String(bytes, StandardCharsets.UTF_8));
        } catch (NoSuchFileException absent) {
            return new Small.Absent();
        } catch (IOException | SecurityException failure) {
            // The type only: an I/O message carries the path, and the path stays here.
            return unreadable(failure.getClass().getSimpleName());
        }
    }

    /**
     * {@code key=value} lines, comments and blanks skipped; null when a line is neither, or the
     * format is not one this server reads.
     */
    private static Map<String, String> fields(String text) {
        Map<String, String> values = new HashMap<>();
        for (String raw : text.split("\n", -1)) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int equals = line.indexOf('=');
            if (equals <= 0) {
                return null;
            }
            values.put(line.substring(0, equals), line.substring(equals + 1));
        }
        return "1".equals(values.get("format")) ? values : null;
    }

    /**
     * An instant in exactly the script's shape, no later than {@code now} and {@link #FUTURE_SKEW};
     * null for anything else.
     */
    private static Instant instant(String value, Instant now) {
        if (value == null || !INSTANT.matcher(value).matches()) {
            return null;
        }
        try {
            Instant at = Instant.parse(value);
            return at.isAfter(now.plus(FUTURE_SKEW)) ? null : at;
        } catch (DateTimeParseException malformed) {
            return null;
        }
    }

    /**
     * The failure note's text to its fields, or {@code UNREADABLE}. Package-private for its test.
     */
    static BackupFailure parseFailure(String text, Instant now) {
        Map<String, String> values = fields(text);
        if (values == null) {
            return BackupFailure.unreadable();
        }
        Instant failedAt = instant(values.get("failed_at"), now);
        String reason = values.get("reason");
        if (failedAt == null || reason == null || !REASON.matcher(reason).matches()) {
            return BackupFailure.unreadable();
        }
        return BackupFailure.recorded(failedAt, reason);
    }

    /** The record's text to its fields, or {@code UNREADABLE}. Package-private for its test. */
    static BackupRecord parse(String text, Instant now) {
        Map<String, String> values = fields(text);
        if (values == null) {
            return BackupRecord.unreadable();
        }
        Instant finishedAt = instant(values.get("finished_at"), now);
        if (finishedAt == null) {
            return BackupRecord.unreadable();
        }
        Long size = bytes(values.get("size_bytes"));
        String encrypted = values.get("encrypted");
        String label = values.getOrDefault("label", "");
        if (size == null
                || !("yes".equals(encrypted) || "no".equals(encrypted))
                || !(label.isEmpty() || LABEL.matcher(label).matches())) {
            return BackupRecord.unreadable();
        }
        return BackupRecord.recorded(
                finishedAt,
                size,
                "yes".equals(encrypted),
                label.isEmpty() ? null : label,
                disk(values, "database_disk"),
                disk(values, "backup_disk"));
    }

    /** Both halves, believable together, or nothing: a disk of zero bytes is not a reading. */
    private static BackupRecord.Disk disk(Map<String, String> values, String prefix) {
        Long free = bytes(values.get(prefix + "_free_bytes"));
        Long total = bytes(values.get(prefix + "_total_bytes"));
        if (free == null || total == null || total == 0 || free > total) {
            return null;
        }
        return new BackupRecord.Disk(free, total);
    }

    private static Long bytes(String value) {
        return value != null && DIGITS.matcher(value).matches() ? Long.valueOf(value) : null;
    }

    private static Small unreadable(String why) {
        log.warn("backup record not readable reason={}", why);
        return new Small.Unreadable();
    }
}
