package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * <b>No envelope name or amount reaches a log</b> across a repeat's life (ADR-0051): made, copied
 * into later months by a read, changed for this month and later, set to repeat, and stopped.
 * Captured at the level that ships and at {@code DEBUG}, as {@code GoalDisclosureIT} is.
 */
class EnvelopeDisclosureIT extends ApiTestBase {

    private static final String NAME = "Fertility clinic";
    private static final String SINGLE = "Divorce lawyer";
    private static final String AMOUNT = "1837.46";
    private static final String CHANGED = "2291.73";
    private static final String SINGLE_AMOUNT = "613.58";

    private static YearMonth now() {
        return YearMonth.now(ZoneOffset.UTC);
    }

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void logsNoEnvelopeNameOrAmountAtTheLevelThatShips() {
        captureLogs(Level.INFO);

        walkThrough();

        assertNothingSensitiveWasLogged();
    }

    @Test
    void logsNoEnvelopeNameOrAmountAtDebugEither() {
        captureLogs(Level.DEBUG);

        walkThrough();

        assertNothingSensitiveWasLogged();
    }

    private void walkThrough() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID repeating = created(owner, NAME, AMOUNT, true);
        UUID single = created(owner, SINGLE, SINGLE_AMOUNT, false);

        // The fill, on a viewer's read and on the summary.
        household.viewer().get("/api/envelopes?period=" + now().plusMonths(3));
        owner.get("/api/periods/" + now().plusMonths(4) + "/summary");

        ApiResponse next = owner.get("/api/envelopes?period=" + now().plusMonths(1));
        String copy =
                JsonMapper.builder()
                        .build()
                        .readTree(next.body())
                        .get("content")
                        .get(0)
                        .get("id")
                        .asString();
        long version = owner.get("/api/envelopes/" + copy).numberField("version");
        owner.patch(
                "/api/envelopes/" + copy,
                "{\"amount\":\"%s\",\"applyTo\":\"THIS_AND_LATER\",\"version\":%d}"
                        .formatted(CHANGED, version));
        owner.post("/api/envelopes/" + single + "/repeat", null);
        owner.post(
                "/api/envelopes/" + repeating + "/stop-repeating",
                "{\"from\":\"%s\"}".formatted(now().plusMonths(2)));

        // The refusals: a viewer, a stale version, a month already lived through.
        household
                .viewer()
                .post(
                        "/api/envelopes/" + single + "/stop-repeating",
                        "{\"from\":\"" + now() + "\"}");
        owner.patch(
                "/api/envelopes/" + copy,
                "{\"amount\":\"%s\",\"applyTo\":\"THIS_AND_LATER\",\"version\":0}"
                        .formatted(CHANGED));
        owner.post(
                "/api/envelopes/" + single + "/stop-repeating",
                "{\"from\":\"%s\"}".formatted(now().minusMonths(1)));
    }

    private static UUID created(ApiClient client, String name, String amount, boolean repeats) {
        ApiResponse response =
                client.post(
                        "/api/envelopes",
                        """
                        {"name":"%s","period":"%s","amount":"%s","repeats":%s}
                        """
                                .formatted(name, now(), amount, repeats));
        if (response.status() != 201) {
            throw new AssertionError("could not create an envelope: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private void assertNothingSensitiveWasLogged() {
        List<String> logged = loggedLines();

        assertThat(logged)
                .as("what a household plans to spend, and on what, is financial data")
                .noneMatch(line -> line.contains(NAME))
                .noneMatch(line -> line.contains("Fertility"))
                .noneMatch(line -> line.contains(SINGLE))
                .noneMatch(line -> line.contains("Divorce"))
                .noneMatch(line -> line.contains(AMOUNT))
                .noneMatch(line -> line.contains(CHANGED))
                .noneMatch(line -> line.contains(SINGLE_AMOUNT));

        assertThat(logged)
                .as("the journey really did run, so the assertions above had something to find")
                .anyMatch(line -> line.contains("envelope repeats filled"))
                .anyMatch(
                        line -> line.contains("envelope updated") && line.contains("laterCopies="))
                .anyMatch(line -> line.contains("envelope set to repeat"))
                .anyMatch(line -> line.contains("envelope repeat stopped"));
    }

    private void captureLogs(Level level) {
        captured.list = new java.util.concurrent.CopyOnWriteArrayList<>();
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

    private static String throwableOf(ILoggingEvent event) {
        return event.getThrowableProxy() == null
                ? ""
                : event.getThrowableProxy().getClassName()
                        + " "
                        + event.getThrowableProxy().getMessage();
    }
}
