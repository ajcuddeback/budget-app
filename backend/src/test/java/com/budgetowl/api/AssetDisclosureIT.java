package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.config.MetalPriceProperties;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.persistence.MetalPriceReadingRepository;
import com.budgetowl.instance.persistence.MetalPriceRepository;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.instance.service.MetalPriceSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * <b>No asset name, note, amount or spot price ever reaches a log</b> (docs/features/assets.md,
 * threat model).
 *
 * <p>An asset's name says where a household lives and what it keeps at home; its value says what a
 * burglar would find. This captures the log at the level that ships and at {@code DEBUG} across
 * create, update, a new value, the reads, the refusals and a background price refresh against a
 * stub provider, and asserts none of those words or figures appears.
 */
class AssetDisclosureIT extends ApiTestBase {

    private static final String NAME = "Krugerrands under the floorboards";
    private static final String RENAMED = "Safe deposit box 114";
    private static final String NOTE = "behind the boiler at Elm Street";
    private static final String VALUE = "1234.56";
    private static final String NEW_VALUE = "2345.67";
    private static final String REJECTED = "98765.4321";
    private static final Pattern STANDALONE_REJECTED = Pattern.compile("(?<![0-9])98765(?![0-9])");
    private static final String QUANTITY = "7.654321";
    private static final String SPOT = "2468.1357";

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    @Autowired private MetalPriceRepository prices;
    @Autowired private MetalPriceReadingRepository readings;
    @Autowired private InstanceSettingsRepository settings;
    @Autowired private MembershipService memberships;
    @Autowired private MetalPriceProperties properties;
    @Autowired private PlatformTransactionManager transactionManager;

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void logsNoAssetNameNoteAmountOrPriceAtTheLevelThatShips() {
        captureLogs(Level.INFO);

        walkThrough();

        assertNothingSensitiveWasLogged();
    }

    @Test
    void logsNoAssetNameNoteAmountOrPriceAtDebugEither() {
        captureLogs(Level.DEBUG);

        walkThrough();

        assertNothingSensitiveWasLogged();
    }

    private void walkThrough() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        jdbc.update("UPDATE instance_settings SET metal_prices_enabled = true");

        // A background refresh, against a provider that answers one distinctive price.
        MetalPriceSource stub =
                new MetalPriceSource() {
                    @Override
                    public String host() {
                        return "prices.example";
                    }

                    @Override
                    public Quote fetch(Metal metal) {
                        return new Quote(metal, new BigDecimal(SPOT), Clock.systemUTC().instant());
                    }
                };
        new MetalPriceService(
                        prices,
                        settings,
                        memberships,
                        stub,
                        properties,
                        transactionManager,
                        Clock.systemUTC(),
                        readings,
                        new BackgroundJobs(Clock.systemUTC()))
                .refreshIfDue();

        ApiResponse created =
                owner.post(
                        "/api/assets",
                        """
                        {"name":"%s","kind":"PRECIOUS_METAL","valuation":"MANUAL","currency":"USD",
                         "value":"%s","valueAsOf":"%s","metal":"GOLD","quantity":"%s",
                         "unit":"GRAM","purity":"0.9167","note":"%s"}
                        """
                                .formatted(NAME, VALUE, today(), QUANTITY, NOTE));
        if (created.status() != 201) {
            throw new AssertionError("could not create an asset: " + created.body());
        }
        String path = "/api/assets/" + created.stringField("id");

        owner.get("/api/assets");
        owner.get(path);
        owner.patch(
                path,
                "{\"name\":\"%s\",\"note\":\"%s again\",\"version\":%d}"
                        .formatted(RENAMED, NOTE, owner.get(path).numberField("version")));
        owner.patch(
                path,
                "{\"value\":\"%s\",\"valueAsOf\":\"%s\",\"version\":%d}"
                        .formatted(NEW_VALUE, today(), owner.get(path).numberField("version")));
        owner.patch(
                path,
                "{\"valuation\":\"LIVE_PRICE\",\"version\":%d}"
                        .formatted(owner.get(path).numberField("version")));
        owner.get(path + "/values");
        owner.get("/api/net-worth");
        owner.get("/api/metal-prices");

        // The refusals.
        household
                .viewer()
                .post(
                        "/api/assets",
                        """
                        {"name":"%s","kind":"OTHER","valuation":"MANUAL","value":"%s",
                         "valueAsOf":"%s","note":"%s"}
                        """
                                .formatted(NAME, VALUE, today(), NOTE));
        owner.get("/api/assets/" + UUID.randomUUID());
        owner.patch(path, "{\"name\":\"%s\",\"version\":0}".formatted(NAME));
        owner.post("/api/assets", "{\"name\":\"" + NAME + "\",\"value\":");
        owner.post(
                "/api/assets",
                """
                {"name":"%s","kind":"OTHER","valuation":"MANUAL","value":"%s.123",
                 "valueAsOf":"%s"}
                """
                        .formatted(NAME, REJECTED, today()));
        owner.post(
                "/api/assets",
                """
                {"name":"%s","kind":"OTHER","valuation":"MANUAL","value":%s,"valueAsOf":"%s"}
                """
                        .formatted(NAME, REJECTED, today()));

        owner.delete(path);
    }

    private void assertNothingSensitiveWasLogged() {
        List<String> logged = loggedLines();

        assertThat(logged)
                .as("an asset's name, note and value say what a household keeps and where")
                .noneMatch(line -> line.contains(NAME))
                .noneMatch(line -> line.contains("Krugerrands"))
                .noneMatch(line -> line.contains(RENAMED))
                .noneMatch(line -> line.contains(NOTE))
                .noneMatch(line -> line.contains("Elm Street"))
                .noneMatch(line -> line.contains(VALUE))
                .noneMatch(line -> line.contains(NEW_VALUE))
                // Not inside a longer number: Hibernate's timing lines (e.g. "2298765 ns") are not
                // the rejected value.
                .noneMatch(line -> STANDALONE_REJECTED.matcher(line).find())
                .noneMatch(line -> line.contains(QUANTITY))
                .noneMatch(line -> line.contains("2468.13"));

        assertThat(logged)
                .as("the journey really did run, so the assertions above had something to find")
                .anyMatch(line -> line.contains("asset created"))
                .anyMatch(line -> line.contains("asset updated"))
                .anyMatch(line -> line.contains("metal price stored"));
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
