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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * <b>Nothing the metal entries and the value history handle reaches a log</b> (#80,
 * docs/features/assets.md): not a quantity, not a value, not the body that carried them, at the
 * level that ships and at {@code DEBUG}, where Spring logs request bodies and bindings.
 *
 * <p>The journey is a valid {@code POST}, a malformed quantity, a refusal for going below zero, a
 * {@code DELETE} and a history {@code GET}. Every quantity is a distinctive string, and every value
 * the history returned is read back from the response and searched for too.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalEntryDisclosureIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static final String OPENING = "1234.5";
    private static final String BOUGHT = "4321.987654";
    private static final String MALFORMED = "13579.24680x";
    private static final String SPOT = "2468.13";
    private static final String TOO_MANY = "99999.999999";

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void logs_no_quantity_or_value_at_info() {
        captureLogs(Level.INFO);

        journey();
    }

    @Test
    void logs_no_quantity_or_value_at_debug() {
        captureLogs(Level.DEBUG);

        journey();
    }

    private void journey() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        ApiResponse created =
                owner.post(
                        "/api/assets",
                        """
                        {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
                         "quantity":"%s","unit":"TROY_OUNCE","purity":"0.9999","value":"1",
                         "valueAsOf":"%s","currency":"USD"}
                        """
                                .formatted(OPENING, today()));
        UUID gold = UUID.fromString(created.stringField("id"));
        String entries = "/api/assets/" + gold + "/metal-entries";
        jdbc.update(
                "INSERT INTO metal_prices (metal, price_day, price, currency, taken_at, fetched_at)"
                        + " VALUES ('GOLD', ?, ?::numeric, 'USD', now(), now())",
                today(),
                SPOT);

        ApiResponse added = owner.post(entries, body("BOUGHT", BOUGHT));
        assertThat(added.status()).isEqualTo(201);
        assertThat(owner.post(entries, body("BOUGHT", MALFORMED)).status()).isEqualTo(400);
        ApiResponse refused = owner.post(entries, body("SOLD", TOO_MANY));
        assertThat(refused.stringField("code")).isEqualTo("metal-quantity-negative");
        assertThat(owner.delete(entries + "/" + added.stringField("id")).status()).isEqualTo(204);
        ApiResponse history = owner.get("/api/assets/metals/history?range=1w");
        assertThat(history.status()).isEqualTo(200);

        List<String> values = new ArrayList<>();
        Matcher found = Pattern.compile("\"value\"\\s*:\\s*\"([^\"]+)\"").matcher(history.body());
        while (found.find()) {
            values.add(found.group(1));
        }
        assertThat(values).as("the history had a point to leak").isNotEmpty();

        List<String> logged = loggedLines();
        for (String leak :
                List.of(OPENING, BOUGHT, "4321.98", MALFORMED, "13579", TOO_MANY, "99999", SPOT)) {
            assertThat(logged)
                    .as("a quantity says how much metal is in the house: %s", leak)
                    .noneMatch(line -> mentions(line, leak));
        }
        for (String value : values) {
            assertThat(logged).as("a history value").noneMatch(line -> mentions(line, value));
        }
        assertThat(logged)
                .as("the journey really did run, so the assertions above had something to find")
                .anyMatch(line -> line.contains("metal entry added"))
                .anyMatch(line -> line.contains("metal entry deleted"));
    }

    /**
     * Whether {@code number} appears in {@code line} as the start of a number of its own, not
     * inside a longer run of digits or letters such as an object's identity hash ({@code
     * HikariProxyConnection@1950135791} contains {@code 13579}) or a hex id, and not the first
     * digits of a longer number ({@code SessionImpl(135793382<open>)} starts with {@code 13579}). A
     * leaked quantity follows a quote, a space, an {@code =} or a {@code :} and ends at a quote, a
     * space or its decimal point, so it still matches.
     */
    private static boolean mentions(String line, String number) {
        return Pattern.compile("(?<![0-9A-Za-z])" + Pattern.quote(number) + "(?![0-9])")
                .matcher(line)
                .find();
    }

    private static String body(String kind, String quantity) {
        return "{\"kind\":\"%s\",\"date\":\"%s\",\"quantity\":\"%s\"}"
                .formatted(kind, today(), quantity);
    }

    private void captureLogs(Level level) {
        captured.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        captured.start();
        root.setLevel(level);
        root.addAppender(captured);
    }

    /** Snapshotted, because other threads write to the appender. */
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
                                        + (event.getThrowableProxy() == null
                                                ? ""
                                                : event.getThrowableProxy().getMessage()))
                .toList();
    }
}
