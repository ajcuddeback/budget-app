package com.budgetowl.admin.service;

import com.budgetowl.config.HealthProperties;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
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

    private static final Pattern DIGITS = Pattern.compile("[0-9]{1,18}");
    private static final Pattern LABEL = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    private final Path file;

    public BackupRecordReader(HealthProperties properties) {
        this.file = properties.backupStatusFile();
    }

    /** What the record says now. Read on every call: it is tiny and changes nightly. */
    public BackupRecord read() {
        try {
            BasicFileAttributes attributes =
                    Files.readAttributes(
                            file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.size() > MAXIMUM_BYTES) {
                return unreadable("not a small regular file");
            }
            byte[] bytes;
            try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                bytes = in.readNBytes(MAXIMUM_BYTES + 1);
            }
            if (bytes.length > MAXIMUM_BYTES) {
                return unreadable("larger than expected");
            }
            return parse(new String(bytes, StandardCharsets.UTF_8));
        } catch (NoSuchFileException absent) {
            return BackupRecord.none();
        } catch (IOException | SecurityException failure) {
            // The type only: an I/O message carries the path, and the path stays here.
            return unreadable(failure.getClass().getSimpleName());
        }
    }

    /** The record's text to its fields, or {@code UNREADABLE}. Package-private for its test. */
    static BackupRecord parse(String text) {
        Map<String, String> values = new HashMap<>();
        for (String raw : text.split("\n", -1)) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int equals = line.indexOf('=');
            if (equals <= 0) {
                return BackupRecord.unreadable();
            }
            values.put(line.substring(0, equals), line.substring(equals + 1));
        }
        if (!"1".equals(values.get("format"))) {
            return BackupRecord.unreadable();
        }
        Instant finishedAt;
        try {
            finishedAt = Instant.parse(values.getOrDefault("finished_at", ""));
        } catch (DateTimeParseException malformed) {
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

    private static BackupRecord unreadable(String why) {
        log.warn("backup record not readable reason={}", why);
        return BackupRecord.unreadable();
    }
}
