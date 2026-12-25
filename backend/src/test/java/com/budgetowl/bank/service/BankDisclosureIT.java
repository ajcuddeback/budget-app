package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.api.ApiResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

/** At root {@code DEBUG}, no token, URL, password or provider text anywhere (controls C10, C11). */
class BankDisclosureIT extends BankTestBase {

    private static final String BANK_SAYS = "SENTINELBANKMESSAGE";

    @Autowired private BankKeyRotation rotation;

    private final Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Level before;

    @BeforeEach
    void listen() {
        before = root.getLevel();
        root.setLevel(Level.DEBUG);
        appender.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void stopListening() {
        root.detachAppender(appender);
        root.setLevel(before);
    }

    @Test
    void keepsCredentialsAndBankTextOutOfLogsResponsesAndEvents() {
        Household home = seedHousehold();
        List<String> responses = new ArrayList<>();
        acknowledge(home.owner());
        claimStatus = 403;
        responses.add(
                home.owner()
                        .post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN + "\"}")
                        .body());
        // A validation failure and an unreadable body, each carrying the token.
        responses.add(
                home.owner()
                        .post(
                                "/api/bank-connections",
                                "{\"setupToken\":\"" + TOKEN.repeat(200) + "\"}")
                        .body());
        responses.add(
                home.owner().post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN).body());
        claimStatus = 200;
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-1234.57", PAYEE_SENTINEL);
        messages.add(BANK_SAYS);
        UUID connection = connectAndLink(home.owner(), "b1", account);
        accountsStatus = 402;
        forgetQuota();
        responses.add(
                home.owner()
                        .post(
                                "/api/bank-connections/"
                                        + connection
                                        + "/provider-accounts?refresh=true",
                                "{}")
                        .body());
        accountsStatus = 500;
        forgetQuota();
        ApiResponse failed = syncNow(home.owner(), connection);
        responses.add(failed.body());
        rotation.rotate();

        String logged = logged();
        assertThat(logged)
                .as("the capture is working")
                .contains("bank sync done")
                // One line per failed call: ids, fixed words and a status (rule 33a).
                .containsPattern(
                        "bank provider call failed provider=SIMPLEFIN call=CLAIM connectionId=new"
                                + " kind=SETUP_TOKEN_REJECTED failure=status status=403"
                                + " contentType=none bytes=[0-9]+ redirectHost=none"
                                + " outcome=SETUP_TOKEN_REJECTED")
                .containsPattern(
                        "bank provider call failed provider=SIMPLEFIN call=ACCOUNT_LIST"
                                + " connectionId="
                                + connection
                                + " kind=NEEDS_RECONNECT failure=status status=402"
                                + " contentType=none bytes=[0-9]+ redirectHost=none"
                                + " outcome=PAYMENT_REQUIRED")
                .containsPattern(
                        "bank provider call failed provider=SIMPLEFIN call=SYNC connectionId="
                                + connection
                                + " kind=PROVIDER_DOWN failure=status status=500"
                                + " contentType=none bytes=[0-9]+ redirectHost=none"
                                + " outcome=PROVIDER_ERROR")
                .doesNotContain("SENTINELUSER", "SENTINELPASS", "SENTINELTOKEN", TOKEN)
                .doesNotContain(BANK_SAYS, PAYEE_SENTINEL, "1234.57");
        assertThat(String.join("\n", responses)).doesNotContain("SENTINEL", TOKEN.substring(0, 24));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT coalesce(string_agg(e::text, ' '), '')"
                                        + " FROM bank_connection_events e",
                                String.class))
                .doesNotContain("SENTINEL", "1234.57");
        assertThat(jdbc.queryForObject("SELECT last_error FROM bank_connections", String.class))
                .isEqualTo("PROVIDER_DOWN (status 500)");
    }

    private String logged() {
        StringBuilder text = new StringBuilder();
        for (ILoggingEvent event : appender.list) {
            // The fake bridge runs in this JVM and logs the requests it receives.
            if (event.getLoggerName().contains("net.httpserver")) {
                continue;
            }
            text.append(event.getFormattedMessage()).append('\n');
            if (event.getThrowableProxy() != null) {
                text.append(ThrowableProxyUtil.asString(event.getThrowableProxy())).append('\n');
            }
        }
        return text.toString();
    }
}
