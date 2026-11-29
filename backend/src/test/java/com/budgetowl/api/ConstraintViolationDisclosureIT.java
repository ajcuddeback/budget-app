package com.budgetowl.api;

import static com.budgetowl.api.AdminDisclosureIT.HIBERNATE_SQL_ERROR_LOGGER;
import static com.budgetowl.api.AdminDisclosureIT.messagesIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.auth.domain.PasswordCredential;
import com.budgetowl.auth.domain.UserAccount;
import com.budgetowl.common.RedactedThrowable;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * <b>A constraint the database refuses puts no column value in the log, on any table.</b>
 *
 * <p>PostgreSQL's error {@code DETAIL} for a {@code CHECK} is the entire failing row, and for a
 * unique violation it is the key ({@code docs/memory/gotchas.md}). {@code RedactedThrowable} keeps
 * that out of <em>our</em> log calls; this proves nothing else writes it either — in particular
 * Hibernate's {@code org.hibernate.orm.jdbc.error}, which printed the driver's message at {@code
 * WARN} until 2026-11-28 ({@code AdminDisclosureIT} has the journey that found it).
 *
 * <p>The violations are reached through Hibernate directly, with no service in front, because that
 * is the shape of the defect: a service check that a future change forgets. The users table is the
 * worst case the schema has — {@code ck_users_password_hash_encoded} exists precisely to refuse a
 * plaintext password, and the row it refuses contains one.
 *
 * <p>The log is captured at {@code INFO}, the level that ships, and at {@code DEBUG}, where
 * Hibernate additionally logs the whole exception.
 */
class ConstraintViolationDisclosureIT extends ApiTestBase {

    /** Shaped like a password a person would really choose, so a match is not a coincidence. */
    private static final String PLAINTEXT = "correct-horse-battery-example";

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @Autowired private EntityManager entityManager;

    private TransactionTemplate transaction;

    @Autowired
    void transactions(PlatformTransactionManager transactionManager) {
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    enum LogLevel {
        INFO(Level.INFO),
        DEBUG(Level.DEBUG);

        final Level level;

        LogLevel(Level level) {
            this.level = level;
        }
    }

    @ParameterizedTest
    @EnumSource(LogLevel.class)
    void aRefusedPlaintextPasswordIsNotWrittenToTheLog(LogLevel level) {
        createFirstUser();
        UUID owner = ownerId();
        captureLogs(level.level);

        Throwable refused =
                refusedFlush(em -> em.find(PasswordCredential.class, owner).replaceWith(PLAINTEXT));

        assertThat(RedactedThrowable.violatedConstraint(refused))
                .as("the backstop really fired, and its name survives")
                .contains("ck_users_password_hash_encoded");
        assertNothingLeaked(refused, PLAINTEXT, OWNER_EMAIL);
    }

    /** Not an edge case: a duplicate registration is a routine path, and the key is an address. */
    @ParameterizedTest
    @EnumSource(LogLevel.class)
    void aDuplicateAddressIsNotWrittenToTheLog(LogLevel level) {
        createFirstUser();
        captureLogs(level.level);

        Throwable refused =
                refusedFlush(em -> em.persist(UserAccount.member(OWNER_EMAIL, "Someone Else")));

        assertThat(RedactedThrowable.violatedConstraint(refused)).contains("uq_users_email");
        assertNothingLeaked(refused, OWNER_EMAIL);
    }

    private Throwable refusedFlush(Consumer<EntityManager> change) {
        Throwable refused =
                catchThrowable(
                        () ->
                                transaction.executeWithoutResult(
                                        status -> {
                                            change.accept(entityManager);
                                            entityManager.flush();
                                        }));
        assertThat(refused).as("the database refused the write").isNotNull();
        return refused;
    }

    private void assertNothingLeaked(Throwable refused, String... values) {
        for (String value : values) {
            assertThat(messagesIn(refused))
                    .as("the driver kept DETAIL out of the exception, so no logger can print it")
                    .noneMatch(message -> message.contains(value));
            assertThat(loggedLines())
                    .as("a value from the failing row reached the log")
                    .noneMatch(line -> line.contains(value));
        }
        assertThat(loggedLines())
                .as("Hibernate's SQL-error logger echoes the driver's text, so it is pinned silent")
                .noneMatch(line -> line.startsWith(HIBERNATE_SQL_ERROR_LOGGER));
    }

    private UUID ownerId() {
        return jdbc.queryForObject(
                "SELECT id FROM users WHERE email = CAST(? AS citext)", UUID.class, OWNER_EMAIL);
    }

    private void captureLogs(Level level) {
        captured.start();
        root.setLevel(level);
        root.addAppender(captured);
    }

    /** See {@code AccountDisclosureIT.loggedLines} — snapshotted, because other threads write. */
    private List<String> loggedLines() {
        List<ILoggingEvent> snapshot;
        synchronized (captured.list) {
            snapshot = new ArrayList<>(captured.list);
        }
        return snapshot.stream()
                .map(
                        event ->
                                event.getLoggerName()
                                        + " "
                                        + event.getFormattedMessage()
                                        + " "
                                        + throwableOf(event))
                .toList();
    }

    /** The whole chain, not only the top: Hibernate's DEBUG line attaches the SQLException. */
    private static String throwableOf(ILoggingEvent event) {
        StringBuilder text = new StringBuilder();
        for (var proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
            text.append(proxy.getClassName()).append(' ').append(proxy.getMessage()).append(' ');
        }
        return text.toString();
    }
}
