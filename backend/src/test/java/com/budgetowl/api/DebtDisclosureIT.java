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

    /**
     * The figures ADR-0047 and #50 added are amounts and a term somebody owes on, and they reach
     * the log through code the walk above never runs: a bill's split, the debt's own extra, its
     * original term, the answer to the split question, and the schedule. Each value is one no
     * framework would print by chance.
     */
    private static final List<Pattern> FIGURES_NEVER_LOGGED =
            List.of(
                    Pattern.compile("2961\\.47"), // the bill
                    Pattern.compile("487\\.31"), // escrow, as created
                    Pattern.compile("93\\.17"), // insurance, as created
                    Pattern.compile("41\\.59"), // fees, as created
                    Pattern.compile("77\\.43"), // its own extra, as created
                    Pattern.compile("\\b293\\b"), // the original term, as created
                    Pattern.compile("512\\.83"), // escrow, as answered
                    Pattern.compile("88\\.61"), // insurance, as answered
                    Pattern.compile("36\\.29"), // fees, as answered
                    Pattern.compile("64\\.97"), // its own extra, as changed
                    Pattern.compile("\\b317\\b"), // the original term, as changed
                    Pattern.compile("563\\.27"), // a rejected escrow
                    Pattern.compile("219734\\.56"), // the balance
                    Pattern.compile("251873\\.12")); // the original balance

    private static final String HIBERNATE_SESSION_METRICS = "org.hibernate.session.metrics ";

    @Test
    void logs_none_of_a_bills_split_its_own_extra_its_term_or_its_schedule_at_debug() {
        captureLogs(Level.DEBUG);
        Household household = seedHousehold();
        ApiResponse bill =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Home loan","expectedAmount":"2961.47",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                                """);
        assertThat(bill.status()).as(bill.body()).isEqualTo(201);
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Home","kind":"INSTALLMENT","type":"MORTGAGE",
                                 "balance":"219734.56","balanceDate":"%s","apr":"5.625",
                                 "minimumPayment":"1346.68","originalBalance":"251873.12",
                                 "billId":"%s","escrowPerPayment":"487.31",
                                 "insurancePerPayment":"93.17","feesPerPayment":"41.59",
                                 "extraPerMonth":"77.43","originalTermMonths":293}
                                """
                                        .formatted(
                                                LocalDate.now(ZoneOffset.UTC),
                                                bill.stringField("id")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        UUID id = UUID.fromString(created.stringField("id"));

        // The answer to the split question, and a changed extra and term.
        ApiResponse answered =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + id,
                                """
                                {"escrowPerPayment":"512.83","insurancePerPayment":"88.61",
                                 "feesPerPayment":"36.29","billSplitConfirmed":true,
                                 "extraPerMonth":"64.97","originalTermMonths":317,"version":%d}
                                """
                                        .formatted(created.numberField("version")));
        assertThat(answered.status()).as(answered.body()).isEqualTo(200);
        assertThat(answered.body()).contains("512.83", "64.97", "317");

        // A rejected value travels through the validation path, which can echo what it refused.
        ApiResponse rejected =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + id,
                                """
                                {"escrowPerPayment":"563.27891","version":%d}
                                """
                                        .formatted(answered.numberField("version")));
        assertThat(rejected.status()).isEqualTo(400);

        ApiResponse schedule = household.owner().get("/api/debts/" + id + "/schedule");
        assertThat(schedule.status()).isEqualTo(200);
        assertThat(schedule.body()).contains("\"years\":[{");
        assertThat(household.owner().get("/api/debts/" + id).status()).isEqualTo(200);
        assertThat(household.owner().get("/api/debt-plan").status()).isEqualTo(200);

        assertThat(lines()).as("the journey logged nothing, so this proves nothing").isNotEmpty();
        // Hibernate's session metrics are only timings and counts, and a timing such as "293 ns"
        // matches the term's sentinel by chance; nothing a household entered can reach them.
        assertThat(
                        lines().stream()
                                .filter(line -> !line.startsWith(HIBERNATE_SESSION_METRICS))
                                .filter(
                                        line ->
                                                FIGURES_NEVER_LOGGED.stream()
                                                        .anyMatch(p -> p.matcher(line).find()))
                                .toList())
                .as("no log line may carry a debt's split, its own extra, its term or its schedule")
                .isEmpty();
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
        captured.list = new java.util.concurrent.CopyOnWriteArrayList<>();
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
