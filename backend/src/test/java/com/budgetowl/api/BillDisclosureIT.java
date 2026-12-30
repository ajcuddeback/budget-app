package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * <b>Where a bill is paid, what it is paid from, and the debt it pays off never reach a log.</b>
 *
 * <p>A pay address names a lender or a utility ({@code autofin.com} says there is a car loan), an
 * account name says where a household banks, and a debt created from a bill carries its name, its
 * balance and its rate (docs/features/bills-and-income.md, "Where to pay", "A bill says which
 * account it is paid from", "A bill can pay off a debt"). They are returned to the household that
 * owns them and to nobody else, and a log file is somebody else.
 *
 * <p>Modelled on {@code DebtDisclosureIT}: at {@code DEBUG}, which is what an operator turns on
 * when something is wrong, a bill is created and another PATCHed carrying all three, one PATCH is
 * refused on its address, and the period summary is read with its {@code breakdown}. Every value is
 * one no framework would print by chance.
 */
class BillDisclosureIT extends ApiTestBase {

    private static final String CREATED_URL = "https://pay.zylophant-motors.example/acct/88213";
    private static final String PATCHED_URL = "http://zylophant-nas.local/vanpay";
    private static final String REFUSED_URL = "http://zylophant-public.example/pay";
    private static final String FIRST_ACCOUNT = "Wrenbury Hollow Current";
    private static final String SECOND_ACCOUNT = "Pemberley Saffron Saver";
    private static final String FIRST_DEBT = "Thistlemoor Auto Credit";
    private static final String SECOND_DEBT = "Quennellby Van Finance";

    private static final List<Pattern> NEVER_LOGGED =
            List.of(
                    Pattern.compile("zylophant", Pattern.CASE_INSENSITIVE), // every address
                    Pattern.compile("Wrenbury", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Pemberley", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Thistlemoor", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("Quennellby", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("438\\.27"), // the first bill, and its debt's minimum
                    Pattern.compile("17394\\.62"), // the first debt's balance
                    Pattern.compile("6\\.875"), // its rate
                    Pattern.compile("291\\.53"), // the second bill
                    Pattern.compile("306\\.19"), // the second bill, as changed
                    Pattern.compile("9286\\.41"), // the second debt's balance
                    Pattern.compile("7\\.325")); // its rate

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    @Test
    void logs_no_pay_address_account_name_debt_name_or_amount_even_with_debug_logging_on() {
        captureLogs(Level.DEBUG);
        List<String> bodies = new ArrayList<>();
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        UUID first = createAccount(owner, FIRST_ACCOUNT, null);
        UUID second = createAccount(owner, SECOND_ACCOUNT, null);

        // Created carrying all three.
        ApiResponse car =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Car payment","expectedAmount":"438.27",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":1},
                         "payUrl":"%s","paidFromAccountId":"%s",
                         "paysOffDebt":{"create":{"name":"%s","type":"CAR_LOAN",
                          "balance":"17394.62","balanceDate":"%s","apr":"6.875"}}}
                        """
                                .formatted(CREATED_URL, first, FIRST_DEBT, today));
        assertThat(car.status()).as(car.body()).isEqualTo(201);
        bodies.add(car.body());

        // Created bare, then PATCHed carrying all three and a changed amount.
        ApiResponse van =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Van payment","expectedAmount":"291.53",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":2}}
                        """);
        assertThat(van.status()).as(van.body()).isEqualTo(201);
        ApiResponse patched =
                owner.patch(
                        "/api/bills/" + van.stringField("id"),
                        """
                        {"version":%d,"expectedAmount":"306.19",
                         "payUrl":"%s","paidFromAccountId":"%s",
                         "paysOffDebt":{"create":{"name":"%s","type":"CAR_LOAN",
                          "balance":"9286.41","balanceDate":"%s","apr":"7.325"}}}
                        """
                                .formatted(
                                        van.numberField("version"),
                                        PATCHED_URL,
                                        second,
                                        SECOND_DEBT,
                                        today));
        assertThat(patched.status()).as(patched.body()).isEqualTo(200);
        bodies.add(patched.body());

        // A refused address travels through the validation path, which can echo what it refused.
        ApiResponse refused =
                owner.patch(
                        "/api/bills/" + van.stringField("id"),
                        "{\"version\":%d,\"payUrl\":\"%s\"}"
                                .formatted(patched.numberField("version"), REFUSED_URL));
        assertThat(refused.status()).isEqualTo(400);

        ApiResponse bills = owner.get("/api/bills?period=" + YearMonth.now(ZoneOffset.UTC));
        assertThat(bills.status()).isEqualTo(200);
        bodies.add(bills.body());
        ApiResponse summary =
                owner.get("/api/periods/" + YearMonth.now(ZoneOffset.UTC) + "/summary");
        assertThat(summary.status()).isEqualTo(200);
        assertThat(summary.body()).contains("\"breakdown\":{");
        bodies.add(summary.body());

        assertThat(String.join("\n", bodies))
                .as("the household itself is still told all of it")
                .contains(CREATED_URL, PATCHED_URL, FIRST_ACCOUNT, SECOND_ACCOUNT)
                .contains(FIRST_DEBT, SECOND_DEBT, "438.27", "306.19");
        assertThat(lines()).as("the journey logged nothing, so this proves nothing").isNotEmpty();
        assertThat(
                        lines().stream()
                                .filter(
                                        line ->
                                                NEVER_LOGGED.stream()
                                                        .anyMatch(p -> p.matcher(line).find()))
                                .toList())
                .as("no log line may carry a pay address, an account or debt name, or an amount")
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
