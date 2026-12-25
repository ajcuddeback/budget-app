package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretContext;
import com.budgetowl.bank.service.ConnectionsKeySource;
import com.budgetowl.bank.service.SecretSealer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

/**
 * Where the connections key comes from (ADR-0077): the variable wins, else the server's own key
 * file, made once with owner-only permissions; anything doubtful leaves the feature unavailable and
 * the server running. The key is never in the log.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ConnectionsKeyFileTest {

    private static final String ENVIRONMENT_KEY =
            Base64.getEncoder().encodeToString("ENVIRONMENT-KEY-0123456789abcdef".getBytes());

    @TempDir Path temporary;

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(ConnectionsKeyFile.class);
    private final ConnectionsKeyFile keys = new ConnectionsKeyFile();

    private Path folder;

    @BeforeEach
    void capture() throws IOException {
        // Under /tmp, which is root's and sticky: allowed above the key folder, as in
        // deploy/lib.sh.
        Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rwx------"));
        folder = temporary.resolve("keys");
        captured.start();
        logger.addAppender(captured);
        logger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void release() {
        logger.detachAppender(captured);
        logger.setLevel(null);
    }

    @Test
    void the_variable_wins_and_no_file_is_made() {
        ConnectionsKeyFile.Resolved resolved = keys.resolve(ENVIRONMENT_KEY, folder.toString());

        assertThat(resolved.source()).isEqualTo(ConnectionsKeySource.ENVIRONMENT);
        assertThat(resolved.key()).isEqualTo(ENVIRONMENT_KEY);
        assertThat(folder).doesNotExist();
        assertThat(resolved.toString()).doesNotContain(ENVIRONMENT_KEY);
        assertKeyNeverLogged(ENVIRONMENT_KEY);
    }

    @Test
    void the_variable_wins_over_an_existing_file_and_says_the_file_is_unused() {
        String made = keys.resolve("", folder.toString()).key();

        ConnectionsKeyFile.Resolved resolved = keys.resolve(ENVIRONMENT_KEY, folder.toString());

        assertThat(resolved.key()).isEqualTo(ENVIRONMENT_KEY);
        assertThat(messages()).anyMatch(line -> line.contains("is not used"));
        assertThat(read(folder.resolve(ConnectionsKeyFile.FILE_NAME))).isEqualTo(made);
        assertKeyNeverLogged(ENVIRONMENT_KEY);
        assertKeyNeverLogged(made);
    }

    @Test
    void a_key_is_made_once_with_owner_only_permissions_and_read_back_on_the_next_start()
            throws IOException {
        ConnectionsKeyFile.Resolved first = keys.resolve(null, folder.toString());

        assertThat(first.source()).isEqualTo(ConnectionsKeySource.MANAGED);
        assertThat(Base64.getDecoder().decode(first.key())).hasSize(32);
        Path file = folder.resolve(ConnectionsKeyFile.FILE_NAME);
        assertThat(mode(folder)).isEqualTo("rwx------");
        assertThat(mode(file)).isEqualTo("rw-------");
        assertThat(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).isTrue();
        assertThat(read(file)).isEqualTo(first.key());
        // Nothing left behind but the key itself.
        try (Stream<Path> inside = Files.list(folder)) {
            assertThat(inside.map(p -> p.getFileName().toString()))
                    .containsExactly(ConnectionsKeyFile.FILE_NAME);
        }

        ConnectionsKeyFile.Resolved second = keys.resolve("", folder.toString());

        assertThat(second.source()).isEqualTo(ConnectionsKeySource.MANAGED);
        assertThat(second.key()).isEqualTo(first.key());
        assertThat(messages()).filteredOn(line -> line.startsWith("Made a new")).hasSize(1);
        assertKeyNeverLogged(first.key());
    }

    @Test
    void the_made_key_opens_what_it_sealed_after_a_restart() throws Exception {
        String key = keys.resolve("", folder.toString()).key();
        SecretSealer before = SecretSealer.fromBase64(key, ConnectionsKeySource.MANAGED, "");
        SecretContext context =
                new SecretContext(ProviderId.SIMPLEFIN, UUID.randomUUID(), UUID.randomUUID());
        SealedSecret sealed = before.seal(Secret.of("access-url"), context);

        SecretSealer after =
                SecretSealer.fromBase64(
                        keys.resolve("", folder.toString()).key(),
                        ConnectionsKeySource.MANAGED,
                        "");

        assertThat(after.unseal(sealed, context).reveal()).isEqualTo("access-url");
        assertThat(after.source()).isEqualTo(ConnectionsKeySource.MANAGED);
    }

    @Test
    void an_existing_folder_is_used_as_it_is() throws IOException {
        Files.createDirectory(
                folder,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));

        assertThat(keys.resolve("", folder.toString()).source())
                .isEqualTo(ConnectionsKeySource.MANAGED);
    }

    @Test
    void a_folder_others_can_write_is_refused_and_nothing_is_written_in_it() throws IOException {
        Files.createDirectory(folder);
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxrwxrwx"));

        ConnectionsKeyFile.Resolved resolved = keys.resolve("", folder.toString());

        assertUnavailable(resolved, "can be changed by other users");
        try (Stream<Path> inside = Files.list(folder)) {
            assertThat(inside).isEmpty();
        }
    }

    @Test
    void a_group_writable_folder_is_refused() throws IOException {
        Files.createDirectory(folder);
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxrwx---"));

        assertUnavailable(keys.resolve("", folder.toString()), "can be changed by other users");
    }

    @Test
    void a_folder_above_that_others_can_write_is_refused() throws IOException {
        Path open = temporary.resolve("open");
        Files.createDirectory(open);
        Files.setPosixFilePermissions(open, PosixFilePermissions.fromString("rwxrwxrwx"));

        assertUnavailable(
                keys.resolve("", open.resolve("keys").toString()), "which holds the key folder");
    }

    @Test
    void a_key_file_others_can_read_is_refused_and_left_as_it_is() throws IOException {
        String made = keys.resolve("", folder.toString()).key();
        Path file = folder.resolve(ConnectionsKeyFile.FILE_NAME);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));

        assertUnavailable(keys.resolve("", folder.toString()), "can be read by other users");
        assertThat(read(file)).isEqualTo(made);
        assertKeyNeverLogged(made);
    }

    @Test
    void a_key_file_that_is_not_a_key_is_refused_never_replaced_and_never_quoted()
            throws IOException {
        Files.createDirectory(
                folder,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Path file = folder.resolve(ConnectionsKeyFile.FILE_NAME);
        Files.writeString(file, "SENTINEL-not-a-key\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));

        assertUnavailable(keys.resolve("", folder.toString()), "does not hold 32 bytes");
        assertThat(Files.readString(file)).isEqualTo("SENTINEL-not-a-key\n");
        assertKeyNeverLogged("SENTINEL");
    }

    @Test
    void a_key_file_that_is_a_link_is_refused() throws IOException {
        Path elsewhere = temporary.resolve("elsewhere");
        Files.writeString(elsewhere, Base64.getEncoder().encodeToString(new byte[32]) + "\n");
        Files.setPosixFilePermissions(elsewhere, PosixFilePermissions.fromString("rw-------"));
        Files.createDirectory(
                folder,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Files.createSymbolicLink(folder.resolve(ConnectionsKeyFile.FILE_NAME), elsewhere);

        assertUnavailable(keys.resolve("", folder.toString()), "not a regular file");
    }

    @Test
    void a_folder_that_cannot_be_made_leaves_the_feature_unavailable() {
        Path nowhere = temporary.resolve("missing").resolve("keys");

        assertUnavailable(keys.resolve("", nowhere.toString()), "could not make the key folder");
        assertThat(nowhere).doesNotExist();
    }

    @Test
    void a_key_folder_that_is_a_file_leaves_the_feature_unavailable() throws IOException {
        Files.writeString(folder, "not a folder");

        assertUnavailable(keys.resolve("", folder.toString()), "is not a folder");
    }

    @Test
    void a_relative_key_folder_is_refused() {
        assertUnavailable(keys.resolve("", "relative/keys"), "not an absolute path");
    }

    @Test
    void no_key_folder_means_no_key_of_the_servers_own() {
        ConnectionsKeyFile.Resolved resolved = keys.resolve("", "");

        assertThat(resolved.source()).isEqualTo(ConnectionsKeySource.UNAVAILABLE);
        assertThat(resolved.key()).isEmpty();
    }

    @Test
    void an_unavailable_key_gives_a_sealer_with_no_key_and_says_so() {
        ConnectionsKeyFile.Resolved resolved = keys.resolve("", "relative");

        SecretSealer sealer = SecretSealer.fromBase64(resolved.key(), resolved.source(), "");

        assertThat(sealer.isConfigured()).isFalse();
        assertThat(sealer.source()).isEqualTo(ConnectionsKeySource.UNAVAILABLE);
    }

    @Test
    void a_missing_key_is_never_replaced_while_sealed_rows_are_stored() {
        ConnectionsKeyFile.Resolved resolved =
                keys.resolve("", folder.toString(), () -> Set.of("0123456789abcdef"));

        assertUnavailable(resolved, "sealed with a key this server doesn't have");
        assertThat(messages())
                .anyMatch(
                        line -> line.contains("Restore BUDGETOWL_CONNECTIONS_KEY or the key file"));
        assertThat(folder.resolve(ConnectionsKeyFile.FILE_NAME)).doesNotExist();
    }

    @Test
    void no_key_is_made_when_the_stored_rows_cannot_be_checked() {
        ConnectionsKeyFile.Resolved resolved =
                keys.resolve(
                        "",
                        folder.toString(),
                        () -> {
                            throw new IllegalStateException("database down");
                        });

        assertUnavailable(resolved, "could not check for stored connections");
        assertThat(folder.resolve(ConnectionsKeyFile.FILE_NAME)).doesNotExist();
    }

    @Test
    void an_instance_that_has_sealed_nothing_still_gets_a_key() {
        ConnectionsKeyFile.Resolved resolved = keys.resolve("", folder.toString(), Set::of);

        assertThat(resolved.source()).isEqualTo(ConnectionsKeySource.MANAGED);
        assertThat(folder.resolve(ConnectionsKeyFile.FILE_NAME)).isRegularFile();
    }

    @Test
    void an_existing_key_file_is_read_whatever_is_stored() {
        String made = keys.resolve("", folder.toString()).key();

        ConnectionsKeyFile.Resolved again =
                keys.resolve("", folder.toString(), () -> Set.of("anything"));

        assertThat(again.key()).isEqualTo(made);
        assertThat(again.source()).isEqualTo(ConnectionsKeySource.MANAGED);
    }

    @Test
    void the_variable_beside_a_key_file_is_noted_as_leaving_the_file_unused() {
        keys.resolve("", folder.toString());

        assertThat(keys.resolve(ENVIRONMENT_KEY, folder.toString()).fileUnused()).isTrue();
        assertThat(keys.resolve(ENVIRONMENT_KEY, temporary.resolve("none").toString()).fileUnused())
                .isFalse();
    }

    @Test
    void a_key_that_opens_none_of_the_stored_rows_is_refused() {
        SecretSealer sealer = SecretSealer.fromBase64(ENVIRONMENT_KEY, "");
        SecretSealer withoutKey = SecretSealer.fromBase64("", "");

        SecretSealer chosen =
                ConnectionsKeyFile.matching(
                        sealer, () -> Set.of("0123456789abcdef"), () -> withoutKey);

        assertThat(chosen).isSameAs(withoutKey);
        assertThat(chosen.isConfigured()).isFalse();
        assertThat(messages()).anyMatch(line -> line.contains("opens none of the stored"));
        assertKeyNeverLogged(ENVIRONMENT_KEY);
    }

    @Test
    void a_key_that_opens_a_stored_row_is_kept_as_is_a_previous_one_while_rotating()
            throws Exception {
        String other = Base64.getEncoder().encodeToString(new byte[32]);
        SecretSealer old = SecretSealer.fromBase64(other, "");
        SealedSecret sealedUnderOld =
                old.seal(
                        Secret.of("x"),
                        new SecretContext(
                                ProviderId.SIMPLEFIN, UUID.randomUUID(), UUID.randomUUID()));
        SecretSealer rotating = SecretSealer.fromBase64(ENVIRONMENT_KEY, other);
        SecretSealer fresh = SecretSealer.fromBase64(ENVIRONMENT_KEY, "");

        assertThat(
                        ConnectionsKeyFile.matching(
                                old, () -> Set.of(sealedUnderOld.keyId()), () -> fresh))
                .isSameAs(old);
        assertThat(
                        ConnectionsKeyFile.matching(
                                rotating, () -> Set.of(sealedUnderOld.keyId()), () -> fresh))
                .isSameAs(rotating);
        assertThat(ConnectionsKeyFile.matching(fresh, Set::of, () -> old)).isSameAs(fresh);
    }

    @Test
    void a_key_that_cannot_be_compared_with_the_stored_rows_is_refused() {
        SecretSealer sealer = SecretSealer.fromBase64(ENVIRONMENT_KEY, "");
        SecretSealer withoutKey = SecretSealer.fromBase64("", "");

        SecretSealer chosen =
                ConnectionsKeyFile.matching(
                        sealer,
                        () -> {
                            throw new IllegalStateException("down");
                        },
                        () -> withoutKey);

        assertThat(chosen).isSameAs(withoutKey);
        assertThat(chosen.isConfigured()).isFalse();
        assertThat(captured.list)
                .filteredOn(event -> event.getLevel() == Level.WARN)
                .extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(
                        line ->
                                line.startsWith(
                                                "Bank connections and notifications are unavailable")
                                        && line.contains("could not compare"));
        assertKeyNeverLogged(ENVIRONMENT_KEY);
    }

    @Test
    void a_key_that_opens_only_some_stored_rows_is_kept_and_says_so_without_naming_them()
            throws Exception {
        SecretSealer sealer = SecretSealer.fromBase64(ENVIRONMENT_KEY, "");
        String opened =
                sealer.seal(
                                Secret.of("x"),
                                new SecretContext(
                                        ProviderId.SIMPLEFIN, UUID.randomUUID(), UUID.randomUUID()))
                        .keyId();
        String other = "0123456789abcdef";

        SecretSealer chosen =
                ConnectionsKeyFile.matching(
                        sealer, () -> Set.of(opened, other), () -> SecretSealer.fromBase64("", ""));

        assertThat(chosen).isSameAs(sealer);
        assertThat(captured.list)
                .filteredOn(event -> event.getLevel() == Level.WARN)
                .extracting(ILoggingEvent::getFormattedMessage)
                .singleElement()
                .satisfies(
                        line ->
                                assertThat(line)
                                        .startsWith("Some stored connections need another key")
                                        .doesNotContain(opened)
                                        .doesNotContain(other)
                                        .doesNotContainPattern("[0-9]"));
        assertKeyNeverLogged(ENVIRONMENT_KEY);
    }

    @Test
    void a_key_that_opens_every_stored_row_logs_nothing() throws Exception {
        SecretSealer sealer = SecretSealer.fromBase64(ENVIRONMENT_KEY, "");
        String opened =
                sealer.seal(
                                Secret.of("x"),
                                new SecretContext(
                                        ProviderId.SIMPLEFIN, UUID.randomUUID(), UUID.randomUUID()))
                        .keyId();

        assertThat(ConnectionsKeyFile.matching(sealer, () -> Set.of(opened), () -> null))
                .isSameAs(sealer);
        assertThat(captured.list).noneMatch(event -> event.getLevel() == Level.WARN);
    }

    @Test
    void only_a_refused_or_cross_device_link_falls_back_to_a_move() {
        assertThat(ConnectionsKeyFile.linksRefused(linkFailure("Operation not permitted")))
                .isTrue();
        assertThat(ConnectionsKeyFile.linksRefused(linkFailure("Invalid cross-device link")))
                .isTrue();
        assertThat(ConnectionsKeyFile.linksRefused(linkFailure("Operation not supported")))
                .isFalse();
        assertThat(ConnectionsKeyFile.linksRefused(linkFailure("Input/output error"))).isFalse();
        assertThat(ConnectionsKeyFile.linksRefused(linkFailure(null))).isFalse();
    }

    @Test
    void a_filesystem_that_refuses_hard_links_still_gets_one_owner_only_key() throws IOException {
        for (String reason : List.of("Operation not permitted", "Invalid cross-device link")) {
            Path here = temporary.resolve("keys-" + reason.length());
            ConnectionsKeyFile noLinks =
                    new ConnectionsKeyFile(
                            new SecureRandom(),
                            (file, existing) -> {
                                throw linkFailure(reason);
                            });

            ConnectionsKeyFile.Resolved resolved = noLinks.resolve("", here.toString());

            Path file = here.resolve(ConnectionsKeyFile.FILE_NAME);
            assertThat(resolved.source()).isEqualTo(ConnectionsKeySource.MANAGED);
            assertThat(read(file)).isEqualTo(resolved.key());
            assertThat(mode(file)).isEqualTo("rw-------");
            assertThat(listed(here)).containsExactly(ConnectionsKeyFile.FILE_NAME);
            assertKeyNeverLogged(resolved.key());
        }
    }

    @Test
    void a_filesystem_with_no_link_support_at_all_falls_back_to_a_move() throws IOException {
        ConnectionsKeyFile noLinks =
                new ConnectionsKeyFile(
                        new SecureRandom(),
                        (file, existing) -> {
                            throw new UnsupportedOperationException();
                        });

        ConnectionsKeyFile.Resolved resolved = noLinks.resolve("", folder.toString());

        assertThat(resolved.source()).isEqualTo(ConnectionsKeySource.MANAGED);
        assertThat(listed(folder)).containsExactly(ConnectionsKeyFile.FILE_NAME);
    }

    @Test
    void any_other_link_failure_makes_no_key_and_leaves_the_feature_unavailable()
            throws IOException {
        for (String reason : List.of("Operation not supported", "Input/output error")) {
            Path here = temporary.resolve("keys-" + reason.length());
            ConnectionsKeyFile failing =
                    new ConnectionsKeyFile(
                            new SecureRandom(),
                            (file, existing) -> {
                                throw linkFailure(reason);
                            });

            assertUnavailable(failing.resolve("", here.toString()), "could not write a key file");
            assertThat(listed(here)).isEmpty();
        }
    }

    @Test
    void a_key_file_that_differs_from_what_was_written_is_refused_and_left_as_it_is()
            throws Exception {
        Path file = temporary.resolve(ConnectionsKeyFile.FILE_NAME);
        byte[] written = (ENVIRONMENT_KEY + "\n").getBytes(StandardCharsets.US_ASCII);
        Files.write(file, "someone else's\n".getBytes(StandardCharsets.US_ASCII));

        assertThatThrownBy(() -> ConnectionsKeyFile.requireWritten(file, written))
                .isInstanceOf(ConnectionsKeyFile.Unusable.class)
                .hasMessageContaining("changed while it was being made")
                .hasMessageNotContaining(ENVIRONMENT_KEY);
        assertThat(read(file)).isEqualTo("someone else's");

        Files.write(file, written);
        assertThatCode(() -> ConnectionsKeyFile.requireWritten(file, written))
                .doesNotThrowAnyException();
    }

    private static FileSystemException linkFailure(String reason) {
        return new FileSystemException("connections.key", ".connections.key.0", reason);
    }

    private static List<String> listed(Path here) throws IOException {
        try (Stream<Path> names = Files.list(here)) {
            return names.map(path -> path.getFileName().toString()).toList();
        }
    }

    private void assertUnavailable(ConnectionsKeyFile.Resolved resolved, String why) {
        assertThat(resolved.source()).isEqualTo(ConnectionsKeySource.UNAVAILABLE);
        assertThat(resolved.key()).isEmpty();
        assertThat(captured.list)
                .filteredOn(event -> event.getLevel() == Level.WARN)
                .extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(
                        line ->
                                line.startsWith(
                                                "Bank connections and notifications are"
                                                        + " unavailable")
                                        && line.contains(why));
    }

    private void assertKeyNeverLogged(String key) {
        assertThat(messages()).noneMatch(line -> line.contains(key));
    }

    private List<String> messages() {
        return captured.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static String mode(Path path) throws IOException {
        return PosixFilePermissions.toString(
                Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS));
    }

    private static String read(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.US_ASCII).strip();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
