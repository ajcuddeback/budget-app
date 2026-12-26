package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * A balance and a note are somebody's own: neither reaches a log, at the level that ships or at
 * DEBUG, on the success path or any refusal. The audit line carries ids only (#133).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BalanceCorrectionDisclosureIT extends ApiTestBase {

    private static final String STATED = "7654321.1234";
    private static final String NOTE = "pencilled-in-by-the-kitchen-table";

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void neither_the_figure_nor_the_note_reaches_a_log_and_the_audit_line_names_ids() {
        String logged = journey(Level.INFO);

        assertThat(logged)
                .contains("balance correction recorded")
                .doesNotContain(STATED)
                .doesNotContain("7654321")
                .doesNotContain(NOTE);
    }

    @Test
    void nothing_sensitive_reaches_a_log_at_debug_either() {
        String logged = journey(Level.DEBUG);

        assertThat(logged).doesNotContain(STATED).doesNotContain("7654321").doesNotContain(NOTE);
    }

    private String journey(Level level) {
        captured.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        captured.start();
        root.setLevel(level);
        root.addAppender(captured);
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        String path = "/api/accounts/" + account + "/balance-corrections";
        String body = "{\"statedBalance\":\"" + STATED + "\",\"note\":\"" + NOTE + "\"}";

        ApiResponse preview = household.owner().post(path + "/preview", body);
        ApiResponse recorded = household.owner().post(path, body);
        ApiResponse matches = household.owner().post(path, body);
        ApiResponse viewer = household.viewer().post(path, body);
        ApiResponse bad =
                household
                        .owner()
                        .post(
                                path,
                                "{\"statedBalance\":\""
                                        + STATED
                                        + "x\",\"note\":\""
                                        + NOTE
                                        + "\"}");

        assertThat(
                        List.of(
                                preview.status(),
                                recorded.status(),
                                matches.status(),
                                viewer.status(),
                                bad.status()))
                .containsExactly(200, 201, 422, 403, 400);
        // The refusals name no figure and no note.
        assertThat(matches.body()).doesNotContain(STATED).doesNotContain(NOTE);
        assertThat(bad.body()).doesNotContain(STATED).doesNotContain(NOTE);
        String logged = String.join("\n", lines());
        assertThat(logged).contains("accountId=" + account);
        return logged;
    }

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
                                        + " "
                                        + String.valueOf(event.getThrowableProxy()))
                .toList();
    }
}
