package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * <b>A debt's type and its servicer never reach a log.</b>
 *
 * <p>Both say something about a household that no amount does: <em>Medical</em> and a medical
 * financing company's name say something about somebody's health (docs/features/debt-plan.md,
 * Types). They are returned to the household that owns them and to nobody else, and a log file is
 * somebody else.
 *
 * <p>Modelled on {@code AccountDisclosureIT}: the assertions are made against the text of the
 * captured lines, at {@code INFO}, which ships, and at {@code DEBUG}, which is what an operator
 * turns on when something is wrong. The servicer is a name no framework would print by chance, and
 * the type is matched as its wire value, {@code MEDICAL}, in any case.
 */
class DebtDisclosureIT extends ApiTestBase {

    private static final String SERVICER = "Quillfeather Oncology Finance";
    private static final String OTHER_SERVICER = "Bramblewick Fertility Lending";

    private static final List<Pattern> NEVER_LOGGED =
            List.of(
                    Pattern.compile("MEDICAL", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Quillfeather", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Bramblewick", Pattern.CASE_INSENSITIVE));

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void logs_neither_the_type_nor_the_servicer_at_the_level_that_ships() {
        captureLogs(Level.INFO);
        List<String> bodies = walkThrough();

        assertThat(lines()).as("the journey logged nothing, so this proves nothing").isNotEmpty();
        assertNothingSensitiveIn(lines());
        assertThat(String.join("\n", bodies))
                .as("the household itself is still told both")
                .contains("\"type\":\"MEDICAL\"")
                .contains(SERVICER)
                .contains(OTHER_SERVICER);
    }

    @Test
    void logs_neither_the_type_nor_the_servicer_even_with_debug_logging_on() {
        captureLogs(Level.DEBUG);
        walkThrough();

        assertNothingSensitiveIn(lines());
    }

    /** Create a medical debt, read it, rename its servicer, re-type it, and be refused once. */
    private List<String> walkThrough() {
        List<String> bodies = new ArrayList<>();
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Treatment plan","kind":"INSTALLMENT","type":"MEDICAL",
                                 "servicer":"%s","balance":"4200.0000","balanceDate":"%s",
                                 "apr":"9.900","minimumPayment":"150.0000"}
                                """
                                        .formatted(SERVICER, LocalDate.now(ZoneOffset.UTC)));
        assertThat(created.status()).isEqualTo(201);
        bodies.add(created.body());
        UUID id = UUID.fromString(created.stringField("id"));

        bodies.add(household.owner().get("/api/debts").body());
        bodies.add(household.owner().get("/api/debts/" + id).body());
        long version = household.owner().get("/api/debts/" + id).numberField("version");
        ApiResponse patched =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + id,
                                """
                                {"servicer":"%s","type":"MEDICAL","version":%d}
                                """
                                        .formatted(OTHER_SERVICER, version));
        assertThat(patched.status()).isEqualTo(200);
        bodies.add(patched.body());
        // An error path logs through different code from a success.
        bodies.add(
                household
                        .owner()
                        .patch(
                                "/api/debts/" + id,
                                """
                                {"kind":"CREDIT_CARD","type":"MEDICAL","version":%d}
                                """
                                        .formatted(patched.numberField("version")))
                        .body());
        bodies.add(
                household
                        .viewer()
                        .patch(
                                "/api/debts/" + id,
                                """
                                {"servicer":"%s","version":0}
                                """
                                        .formatted(SERVICER))
                        .body());
        bodies.add(household.owner().get("/api/debt-plan").body());
        return bodies;
    }

    private void assertNothingSensitiveIn(List<String> lines) {
        assertThat(
                        lines.stream()
                                .filter(
                                        line ->
                                                NEVER_LOGGED.stream()
                                                        .anyMatch(p -> p.matcher(line).find()))
                                .toList())
                .as("no log line may carry a debt's type or its servicer")
                .isEmpty();
    }

    private void captureLogs(Level level) {
        captured.start();
        root.setLevel(level);
        root.addAppender(captured);
    }

    /** A snapshot of the appender's list, for the reason {@code AccountDisclosureIT} gives. */
    private List<String> lines() {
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
                                        + (event.getThrowableProxy() == null
                                                ? ""
                                                : " " + event.getThrowableProxy().getMessage()))
                .toList();
    }
}
