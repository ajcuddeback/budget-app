package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * <b>A scenario's name, the names and amounts in its changes, and what a payload says never reach a
 * log.</b>
 *
 * <p>A scenario is a household's hypothesis about its own future: "Zylophant Sabbatical" with a
 * wage that stops says more than the plan does. At {@code DEBUG}, which is what an operator turns
 * on when something is wrong, a scenario is made, renamed, changed, refused, compared, duplicated
 * and applied. Every value is one no framework would print by chance. Modelled on {@code
 * BillDisclosureIT}.
 */
class PlannerDisclosureIT extends PlannerTestBase {

    private static final List<Pattern> NEVER_LOGGED =
            List.of(
                    Pattern.compile("Zylophant", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Quennellby", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Thistlemoor", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Wrenbury", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("7391\\.62"),
                    Pattern.compile("5517\\.38"),
                    Pattern.compile("8123\\.45"),
                    Pattern.compile("6644\\.19"));

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void logs_no_scenario_name_item_name_amount_or_payload_even_with_debug_logging_on() {
        captured.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        captured.start();
        root.setLevel(Level.DEBUG);
        root.addAppender(captured);
        List<String> bodies = new ArrayList<>();
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);

        UUID scenario = scenario(owner, "Zylophant Sabbatical");
        bodies.add(
                addChange(
                                owner,
                                scenario,
                                "ADD",
                                "BILL",
                                null,
                                "{\"name\":\"Quennellby Rent\",\"expectedAmount\":\"7391.62\",\"schedule\":"
                                        + MONTHLY_15
                                        + "}")
                        .body());
        bodies.add(
                addChange(
                                owner,
                                scenario,
                                "ADD",
                                "INCOME",
                                null,
                                "{\"name\":\"Thistlemoor Wage\",\"amount\":\"5517.38\",\"schedule\":"
                                        + MONTHLY_1
                                        + "}")
                        .body());
        bodies.add(
                addChange(
                                owner,
                                scenario,
                                "EDIT",
                                "BILL",
                                plan.rent(),
                                "{\"expectedAmount\":\"8123.45\"}")
                        .body());
        // Refused on its payload, which can quote what it refused: a number where an amount is, an
        // unknown field carrying a secret.
        assertThat(
                        addChange(
                                        owner,
                                        scenario,
                                        "EDIT",
                                        "BILL",
                                        plan.phone(),
                                        "{\"expectedAmount\":6644.19}")
                                .status())
                .isEqualTo(400);
        assertThat(
                        addChange(
                                        owner,
                                        scenario,
                                        "EDIT",
                                        "BILL",
                                        plan.phone(),
                                        "{\"expectedAmount\":\"1.00\",\"Wrenbury\":\"6644.19\"}")
                                .status())
                .isEqualTo(400);
        bodies.add(comparison(owner, scenario, now().plusMonths(1)).toString());
        bodies.add(owner.get("/api/scenarios/" + scenario).body());
        assertThat(owner.post("/api/scenarios", "{\"name\":\"Zylophant Sabbatical\"}").status())
                .isEqualTo(409);
        UUID copy =
                created(
                        owner.post(
                                "/api/scenarios",
                                "{\"name\":\"Quennellby Copy\",\"copyOf\":\"" + scenario + "\"}"),
                        "a copy");
        UUID applied = firstChange(owner, copy);
        assertThat(
                        owner.post(
                                        "/api/scenarios/" + copy + "/changes/" + applied + "/apply",
                                        "{}")
                                .status())
                .isEqualTo(200);

        assertThat(String.join("\n", bodies))
                .as("the household itself is still told all of it")
                .contains("Quennellby Rent", "Thistlemoor Wage", "7391.62");
        assertThat(lines()).as("the journey logged nothing, so this proves nothing").isNotEmpty();
        assertThat(
                        lines().stream()
                                .filter(
                                        line ->
                                                NEVER_LOGGED.stream()
                                                        .anyMatch(p -> p.matcher(line).find()))
                                .toList())
                .as("no log line may carry a name, an amount or a payload")
                .isEmpty();
    }

    private static UUID firstChange(ApiClient owner, UUID scenario) {
        return UUID.fromString(
                ok(owner.get("/api/scenarios/" + scenario))
                        .get("changes")
                        .get(0)
                        .get("id")
                        .asString());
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
                                        + (event.getThrowableProxy() == null
                                                ? ""
                                                : " " + event.getThrowableProxy().getMessage()))
                .toList();
    }
}
