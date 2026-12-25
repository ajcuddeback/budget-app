package com.budgetowl.config;

import com.budgetowl.bank.service.ConnectionsKeySource;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds the instance's connections key (ADR-0077), in this order:
 *
 * <ol>
 *   <li>{@code BUDGETOWL_CONNECTIONS_KEY}, when it is set and not empty. An install that has one
 *       keeps it, unchanged; a malformed one still stops start-up ({@code SecretSealer}).
 *   <li>Otherwise {@value #FILE_NAME} in the key folder ({@code BUDGETOWL_KEY_DIR}, by default
 *       {@code /var/lib/budgetowl/keys}, a volume of its own that no backup includes).
 *   <li>Otherwise a new key: 32 bytes from {@link SecureRandom}, written to a file of its own with
 *       mode 0600, then linked into place only if no key file is there yet, and read back.
 * </ol>
 *
 * <p>The folder and the file are held to the backup scripts' rules ({@code deploy/lib.sh}): the
 * folder is a real folder, the server's own or root's, that nobody else can write, and so is every
 * folder above it unless it is root's and sticky ({@code /tmp}). The file is a regular file (not a
 * link), the server's own, and readable by nobody else. Anything else, or any error, leaves bank
 * connections <b>unavailable</b> and the server running, with one line in the log saying why. An
 * existing file is never overwritten, changed or deleted: it may be the only copy of the key that
 * opens this instance's connections.
 *
 * <p>The key itself is never logged, and never in an exception message.
 */
final class ConnectionsKeyFile {

    static final String FILE_NAME = "connections.key";

    private static final int KEY_BYTES = 32;

    /** Base64 of 32 bytes is 44 characters; a little room for a newline or two. */
    private static final int MOST_BYTES_READ = 128;

    private static final int GROUP_OR_OTHER_WRITE = 0022;
    private static final int GROUP_OR_OTHER_ANY = 0077;
    private static final int STICKY = 01000;

    private static final Logger log = LoggerFactory.getLogger(ConnectionsKeyFile.class);

    /** The key, as base64, and where it came from. The key is empty when unavailable. */
    record Resolved(String key, ConnectionsKeySource source) {

        Resolved {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(source, "source");
        }

        static Resolved unavailable() {
            return new Resolved("", ConnectionsKeySource.UNAVAILABLE);
        }

        @Override
        public String toString() {
            return "Resolved[" + source + "]";
        }
    }

    /** Why the folder or the file cannot be used: a sentence for the log, never the key. */
    static final class Unusable extends Exception {
        Unusable(String why) {
            super(why, null, false, false);
        }
    }

    private final SecureRandom random;

    ConnectionsKeyFile() {
        this(new SecureRandom());
    }

    ConnectionsKeyFile(SecureRandom random) {
        this.random = random;
    }

    /**
     * @param environmentKey {@code BUDGETOWL_CONNECTIONS_KEY}; empty or null means not set
     * @param keyDir the key folder; empty or null means the server keeps no key of its own
     */
    Resolved resolve(String environmentKey, String keyDir) {
        if (environmentKey != null && !environmentKey.isEmpty()) {
            mentionAnUnusedFile(keyDir);
            return new Resolved(environmentKey, ConnectionsKeySource.ENVIRONMENT);
        }
        if (keyDir == null || keyDir.isBlank()) {
            log.info(
                    "Bank connections and notifications are unavailable: no"
                            + " BUDGETOWL_CONNECTIONS_KEY and no key folder (BUDGETOWL_KEY_DIR is"
                            + " empty).");
            return Resolved.unavailable();
        }
        Path folder = Path.of(keyDir);
        try {
            return new Resolved(keyIn(folder), ConnectionsKeySource.MANAGED);
        } catch (Unusable unusable) {
            log.warn(
                    "Bank connections and notifications are unavailable: {} Fix it and restart,"
                            + " or set BUDGETOWL_CONNECTIONS_KEY.",
                    unusable.getMessage());
            return Resolved.unavailable();
        }
    }

    /** The key in the folder, made first if there is none. */
    String keyIn(Path folder) throws Unusable {
        if (!folder.isAbsolute()) {
            throw new Unusable("the key folder " + folder + " is not an absolute path.");
        }
        Path real = usableFolder(folder);
        Path file = real.resolve(FILE_NAME);
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return read(file);
        }
        make(real, file);
        log.info(
                "Made a new connections key in {}. It locks bank connections and notification"
                        + " addresses, and no backup includes it.",
                file);
        return read(file);
    }

    private Path usableFolder(Path folder) throws Unusable {
        if (!Files.exists(folder, LinkOption.NOFOLLOW_LINKS)) {
            try {
                Files.createDirectory(
                        folder,
                        PosixFilePermissions.asFileAttribute(
                                PosixFilePermissions.fromString("rwx------")));
            } catch (FileAlreadyExistsException raced) {
                // Made by someone else in the meantime; it is checked below like any other.
            } catch (UnsupportedOperationException | IOException failed) {
                throw new Unusable(
                        "could not make the key folder " + folder + " (" + why(failed) + ").");
            }
        }
        Path real;
        try {
            real = folder.toRealPath();
        } catch (IOException failed) {
            throw new Unusable(
                    "could not read the key folder " + folder + " (" + why(failed) + ").");
        }
        if (!Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) {
            throw new Unusable("the key folder " + folder + " is not a folder.");
        }
        int ours = processUid();
        int mode = mode(real);
        int owner = uid(real);
        if (owner != ours && owner != 0) {
            throw new Unusable("the key folder " + real + " is not this server's or root's.");
        }
        if ((mode & GROUP_OR_OTHER_WRITE) != 0) {
            throw new Unusable(
                    "the key folder "
                            + real
                            + " can be changed by other users (mode "
                            + octal(mode)
                            + "). Fix it: chmod 700 "
                            + real);
        }
        for (Path up = real.getParent(); up != null; up = up.getParent()) {
            int upMode = mode(up);
            int upOwner = uid(up);
            if (upOwner != ours && upOwner != 0) {
                throw new Unusable(
                        up + ", which holds the key folder, is not this server's or root's.");
            }
            boolean rootSticky = upOwner == 0 && (upMode & STICKY) != 0;
            if ((upMode & GROUP_OR_OTHER_WRITE) != 0 && !rootSticky) {
                throw new Unusable(
                        up
                                + ", which holds the key folder, can be changed by other"
                                + " users (mode "
                                + octal(upMode)
                                + "). Fix it: chmod go-w "
                                + up);
            }
        }
        return real;
    }

    private String read(Path file) throws Unusable {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new Unusable(
                    "the key file " + file + " is not a regular file. It was left as it is.");
        }
        int mode = mode(file);
        if (uid(file) != processUid()) {
            throw new Unusable(
                    "the key file " + file + " is not this server's. It was left as it is.");
        }
        if ((mode & GROUP_OR_OTHER_ANY) != 0) {
            throw new Unusable(
                    "the key file "
                            + file
                            + " can be read by other users (mode "
                            + octal(mode)
                            + "). Fix it: chmod 600 "
                            + file);
        }
        byte[] raw = new byte[MOST_BYTES_READ + 1];
        int length = 0;
        try (SeekableByteChannel channel =
                Files.newByteChannel(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.wrap(raw);
            while (buffer.hasRemaining() && channel.read(buffer) > 0) {
                // Read until full or the end.
            }
            length = buffer.position();
        } catch (IOException failed) {
            Arrays.fill(raw, (byte) 0);
            throw new Unusable("could not read the key file " + file + " (" + why(failed) + ").");
        }
        try {
            if (length > MOST_BYTES_READ) {
                throw notAKey(file);
            }
            String text = new String(raw, 0, length, StandardCharsets.US_ASCII).strip();
            byte[] decoded;
            try {
                decoded = Base64.getDecoder().decode(text);
            } catch (IllegalArgumentException notBase64) {
                // Not chained: the decoder's message quotes a character of the file.
                throw notAKey(file);
            }
            try {
                if (decoded.length != KEY_BYTES) {
                    throw notAKey(file);
                }
            } finally {
                Arrays.fill(decoded, (byte) 0);
            }
            return text;
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    private static Unusable notAKey(Path file) {
        return new Unusable(
                "the key file "
                        + file
                        + " does not hold 32 bytes of base64. It was"
                        + " left as it is.");
    }

    /**
     * Writes the key to a file of its own, then links it into place: the link fails if a key file
     * appeared meanwhile, so an existing key is never replaced, and a crash leaves at most a stray
     * temporary file, never a half-written key.
     */
    private void make(Path folder, Path file) throws Unusable {
        byte[] key = new byte[KEY_BYTES];
        random.nextBytes(key);
        byte[] text =
                (Base64.getEncoder().encodeToString(key) + "\n")
                        .getBytes(StandardCharsets.US_ASCII);
        Arrays.fill(key, (byte) 0);
        byte[] suffix = new byte[8];
        random.nextBytes(suffix);
        Path temporary = folder.resolve("." + FILE_NAME + "." + HexFormat.of().formatHex(suffix));
        try {
            try (FileChannel channel =
                    FileChannel.open(
                            temporary,
                            EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                            PosixFilePermissions.asFileAttribute(
                                    PosixFilePermissions.fromString("rw-------")))) {
                ByteBuffer buffer = ByteBuffer.wrap(text);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            try {
                Files.createLink(file, temporary);
            } catch (FileAlreadyExistsException raced) {
                // Another start made one first: that one is the key.
            } catch (UnsupportedOperationException | FileSystemException noLinks) {
                // A filesystem without hard links: a rename that refuses an existing name.
                try {
                    Files.move(temporary, file);
                } catch (FileAlreadyExistsException raced) {
                    // As above.
                }
            }
            syncFolder(folder);
        } catch (UnsupportedOperationException | IOException failed) {
            throw new Unusable(
                    "could not write a key file in " + folder + " (" + why(failed) + ").");
        } finally {
            Arrays.fill(text, (byte) 0);
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                // A stray temporary file is harmless; the next start ignores it.
            }
        }
    }

    /** So the new name survives a power cut. Best effort: not every filesystem allows it. */
    private static void syncFolder(Path folder) {
        try (FileChannel channel = FileChannel.open(folder, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException | UnsupportedOperationException ignored) {
            // The file itself was forced; only its name may be lost to a crash, and then the
            // next start makes another before anything is sealed under this one.
        }
    }

    /** With the variable set, a key file beside it is not used: said once, so nobody is misled. */
    private void mentionAnUnusedFile(String keyDir) {
        if (keyDir == null || keyDir.isBlank()) {
            return;
        }
        Path file = Path.of(keyDir).resolve(FILE_NAME);
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            log.warn(
                    "BUDGETOWL_CONNECTIONS_KEY is set, so the key file {} is not used. Bank"
                            + " connections and notification addresses saved under that file's key"
                            + " stay unreadable until the variable is removed.",
                    file);
        }
    }

    private static int mode(Path path) throws Unusable {
        return (Integer) attribute(path, "unix:mode");
    }

    private static int uid(Path path) throws Unusable {
        return (Integer) attribute(path, "unix:uid");
    }

    private static Object attribute(Path path, String name) throws Unusable {
        try {
            return Files.getAttribute(path, name, LinkOption.NOFOLLOW_LINKS);
        } catch (UnsupportedOperationException | IllegalArgumentException unsupported) {
            throw new Unusable("this filesystem cannot say who owns " + path + ".");
        } catch (NoSuchFileException gone) {
            throw new Unusable(path + " disappeared while it was checked.");
        } catch (IOException failed) {
            throw new Unusable("could not check " + path + " (" + why(failed) + ").");
        }
    }

    /** The process's own uid: {@code /proc/self} is a link to its own folder, which it owns. */
    private static int processUid() throws Unusable {
        try {
            return (Integer) Files.getAttribute(Path.of("/proc/self"), "unix:uid");
        } catch (UnsupportedOperationException | IllegalArgumentException | IOException none) {
            throw new Unusable("this server cannot tell which user it runs as (no /proc/self).");
        }
    }

    private static String octal(int mode) {
        return Integer.toOctalString(mode & 07777);
    }

    /** The kind of failure, never its message, which could in principle quote a path's content. */
    private static String why(Exception failed) {
        return failed.getClass().getSimpleName();
    }
}
