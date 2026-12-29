package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.checkin.persistence.CheckInLedgerRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Splitting one transaction across categories (#96, docs/features/transactions.md rules 12–19),
 * over real HTTP against real PostgreSQL.
 *
 * <p>Every case that says money did not move asserts the account's balance, not only the row
 * (CLAUDE.md #13): a split labels money and never moves it.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TransactionSplitIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static String date() {
        return today().toString();
    }

    private static String month() {
        return YearMonth.from(today()).toString();
    }

    @Autowired private CheckInLedgerRepository checkInLedger;
    @Autowired private TransactionTemplate transaction;

    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);

    @AfterEach
    void stopCapturing() {
        root.detachAppender(captured);
        root.setLevel(Level.INFO);
    }

    // ------------------------------------------------------------------------ the split itself

    @Test
    void splitting_files_each_line_under_its_category_and_moves_no_money() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", groceries());
        String balanceBefore = balanceOf(household.owner(), account);

        ApiResponse split =
                split(household.owner(), row, 0, lines("-60.00", groceries(), "-40.00", home()));

        assertThat(split.status()).as(split.body()).isEqualTo(200);
        JsonNode body = read(split);
        assertThat(body.get("amount").asString()).isEqualTo("-100.0000");
        assertThat(body.get("categoryId").isNull())
                .as("a split row has no category of its own (rule 13)")
                .isTrue();
        assertThat(lineAmounts(body)).containsExactly("-60.0000", "-40.0000");
        assertThat(body.get("splits").get(0).get("categoryName").asString()).isEqualTo("Groceries");
        assertThat(body.get("splits").get(1).get("categoryName").asString()).isEqualTo("Home");
        assertThat(balanceOf(household.owner(), account))
                .as("the account moves once, by the total, whatever the lines say")
                .isEqualTo(balanceBefore)
                .isEqualTo("0.0000");
    }

    @Test
    void lines_that_do_not_add_up_are_refused_with_the_remainder_and_nothing_changes() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", groceries());

        ApiResponse refused =
                split(household.owner(), row, 0, lines("-60.00", groceries(), "-30.00", home()));

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("split-sum-mismatch");
        assertThat(refused.stringField("remainder")).isEqualTo("-10.0000");
        JsonNode after = read(household.owner().get("/api/transactions/" + row));
        assertThat(after.get("splits")).isEmpty();
        assertThat(after.get("categoryId").asString()).isEqualTo(groceries().toString());
        assertThat(balanceOf(household.owner(), account)).isEqualTo("0.0000");
    }

    @Test
    void a_third_each_adds_up_only_when_the_rounding_is_said_out_loud() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", null);

        ApiResponse even =
                split(
                        household.owner(),
                        row,
                        0,
                        lines("-33.3333", groceries(), "-33.3333", home(), "-33.3333", null));
        ApiResponse said =
                split(
                        household.owner(),
                        row,
                        0,
                        lines("-33.3333", groceries(), "-33.3333", home(), "-33.3334", null));

        assertThat(even.status()).isEqualTo(422);
        assertThat(even.stringField("remainder")).isEqualTo("-0.0001");
        assertThat(said.status()).as(said.body()).isEqualTo(200);
        assertThat(lineAmounts(read(said))).containsExactly("-33.3333", "-33.3333", "-33.3334");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {
                "[{\"amount\":\"-100.00\"}]",
                "[{\"amount\":\"-100.00\"},{\"amount\":\"0\"}]",
                "[{\"amount\":\"-110.00\"},{\"amount\":\"10.00\"}]",
                "[{\"amount\":\"-50.00001\"},{\"amount\":\"-49.99999\"}]",
                "[{\"amount\":-50},{\"amount\":\"-50\"}]"
            })
    void a_malformed_split_is_refused(String body) {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", null);

        ApiResponse refused = split(household.owner(), row, 0, body);

        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(read(household.owner().get("/api/transactions/" + row)).get("splits")).isEmpty();
    }

    @Test
    void more_than_twenty_lines_is_refused() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-21.00", null);
        String body =
                java.util.stream.IntStream.range(0, 21)
                        .mapToObj(i -> "{\"amount\":\"-1.00\"}")
                        .collect(Collectors.joining(",", "[", "]"));

        assertThat(split(household.owner(), row, 0, body).status()).isEqualTo(400);
    }

    @Test
    void money_in_splits_with_positive_lines() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "80.00", null);

        ApiResponse split =
                split(household.owner(), row, 0, lines("50.00", groceries(), "30.00", home()));

        assertThat(split.status()).as(split.body()).isEqualTo(200);
        assertThat(balanceOf(household.owner(), account)).isEqualTo("180.0000");
    }

    @Test
    void a_new_transaction_can_be_recorded_split_but_never_with_a_category_too() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        String lines = lines("-7.50", groceries(), "-2.50", home());

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-10.00\",\"splits\":%s}"
                                        .formatted(account, date(), lines));
        ApiResponse both =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                ("{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-10.00\","
                                                + "\"categoryId\":\"%s\",\"splits\":%s}")
                                        .formatted(account, date(), groceries(), lines));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(lineAmounts(read201(created))).containsExactly("-7.5000", "-2.5000");
        assertThat(both.status()).isEqualTo(400);
        assertThat(balanceOf(household.owner(), account)).isEqualTo("90.0000");
    }

    @Test
    void a_split_create_that_does_not_add_up_leaves_no_transaction_behind() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-10.00\",\"splits\":%s}"
                                        .formatted(
                                                account,
                                                date(),
                                                lines("-7.50", null, "-2.00", null)));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(balanceOf(household.owner(), account)).isEqualTo("100.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class)).isZero();
    }

    // --------------------------------------------------------------- editing a split row

    @Test
    void an_older_client_edit_without_the_new_fields_keeps_the_lines() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = splitRow(household.owner(), account);

        // What a phone a release behind sends: every field it knows, categoryId null as it read it.
        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"date\":\"%s\",\"amount\":\"-100.00\",\"payeeName\":\"Market\",\"categoryId\":null,\"note\":\"weekly shop\"}"
                                        .formatted(versionOf(household.owner(), row), date()));

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(lineAmounts(read(edited))).containsExactly("-60.0000", "-40.0000");
        assertThat(read(edited).get("note").asString()).isEqualTo("weekly shop");
    }

    @Test
    void an_older_client_filing_a_split_row_under_one_category_is_refused_with_a_clear_code() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = splitRow(household.owner(), account);

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"categoryId\":\"%s\"}"
                                        .formatted(versionOf(household.owner(), row), groceries()));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("transaction-split");
        assertThat(lineAmounts(read(household.owner().get("/api/transactions/" + row))))
                .containsExactly("-60.0000", "-40.0000");
    }

    @Test
    void a_new_amount_needs_new_lines() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = splitRow(household.owner(), account);

        ApiResponse alone =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"amount\":\"-90.00\"}"
                                        .formatted(versionOf(household.owner(), row)));
        ApiResponse withLines =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"amount\":\"-90.00\",\"splits\":%s}"
                                        .formatted(
                                                versionOf(household.owner(), row),
                                                lines("-50.00", groceries(), "-40.00", home())));

        assertThat(alone.status()).isEqualTo(409);
        assertThat(alone.stringField("code")).isEqualTo("transaction-split");
        assertThat(withLines.status()).as(withLines.body()).isEqualTo(200);
        assertThat(lineAmounts(read(withLines))).containsExactly("-50.0000", "-40.0000");
        assertThat(balanceOf(household.owner(), account)).isEqualTo("10.0000");
    }

    @Test
    void unsplitting_returns_to_one_category() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = splitRow(household.owner(), account);

        ApiResponse unsplit =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"splits\":null,\"categoryId\":\"%s\"}"
                                        .formatted(versionOf(household.owner(), row), home()));

        assertThat(unsplit.status()).as(unsplit.body()).isEqualTo(200);
        assertThat(read(unsplit).get("splits")).isEmpty();
        assertThat(read(unsplit).get("categoryId").asString()).isEqualTo(home().toString());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transaction_splits", Long.class))
                .isZero();
        assertThat(balanceOf(household.owner(), account)).isEqualTo("0.0000");
    }

    @Test
    void a_stale_version_cannot_overwrite_the_lines() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", null);
        long read = versionOf(household.owner(), row);

        ApiResponse first =
                split(household.owner(), row, read, lines("-60.00", groceries(), "-40.00", home()));
        ApiResponse second =
                split(
                        household.member(),
                        row,
                        read,
                        lines("-50.00", groceries(), "-50.00", home()));

        assertThat(first.status()).isEqualTo(200);
        assertThat(second.status()).isEqualTo(409);
        assertThat(second.stringField("code")).isEqualTo("stale-version");
        assertThat(lineAmounts(read(household.owner().get("/api/transactions/" + row))))
                .containsExactly("-60.0000", "-40.0000");
    }

    @Test
    void deleting_a_split_row_takes_its_lines_and_gives_the_money_back() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = splitRow(household.owner(), account);

        assertThat(household.owner().delete("/api/transactions/" + row).status()).isEqualTo(204);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM transaction_splits", Long.class))
                .isZero();
        assertThat(balanceOf(household.owner(), account)).isEqualTo("100.0000");
    }

    // ----------------------------------------------------------------------- who may split

    @Test
    void a_viewer_cannot_split() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", null);

        ApiResponse refused =
                split(
                        household.viewer(),
                        row,
                        versionOf(household.owner(), row),
                        lines("-60.00", null, "-40.00", null));

        assertThat(refused.status()).isEqualTo(403);
        assertThat(read(household.owner().get("/api/transactions/" + row)).get("splits")).isEmpty();
    }

    @Test
    void a_line_under_a_category_that_is_not_the_households_is_not_found() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", null);

        ApiResponse refused =
                split(
                        household.owner(),
                        row,
                        versionOf(household.owner(), row),
                        lines("-60.00", UUID.randomUUID(), "-40.00", null));

        assertThat(refused.status()).isEqualTo(404);
    }

    @Test
    void a_transfer_leg_and_a_balance_correction_cannot_be_split() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        ApiResponse transfer =
                household
                        .owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"10.00\"}"
                                        .formatted(current, savings, date()));
        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ?", UUID.class, current);
        ApiResponse corrected =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + savings + "/balance-corrections",
                                "{\"statedBalance\":\"50\"}");
        UUID correction =
                UUID.fromString(read201(corrected).get("transaction").get("id").asString());

        assertThat(transfer.status()).as(transfer.body()).isEqualTo(201);
        assertThat(
                        split(
                                        household.owner(),
                                        leg,
                                        versionOf(household.owner(), leg),
                                        lines("-5.00", null, "-5.00", null))
                                .stringField("code"))
                .isEqualTo("transfer-leg-not-separate");
        assertThat(
                        split(
                                        household.owner(),
                                        correction,
                                        versionOf(household.owner(), correction),
                                        lines("-30.00", null, "-30.00", null))
                                .stringField("code"))
                .isEqualTo("balance-correction-fixed");
    }

    @Test
    void a_row_in_an_envelope_cannot_be_split_and_a_split_row_cannot_go_in_one() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID envelope = envelope(household.owner());
        UUID filed = createTransaction(household.owner(), account, date(), "-20.00", null);
        assertThat(attach(household.owner(), envelope, filed).status()).isEqualTo(201);
        UUID split = splitRow(household.owner(), account);

        ApiResponse splitFiled =
                split(
                        household.owner(),
                        filed,
                        versionOf(household.owner(), filed),
                        lines("-10.00", null, "-10.00", null));
        ApiResponse fileSplit = attach(household.owner(), envelope, split);

        assertThat(splitFiled.status()).isEqualTo(409);
        assertThat(splitFiled.stringField("code")).isEqualTo("transaction-split");
        assertThat(splitFiled.stringField("reason")).isEqualTo("envelope");
        assertThat(fileSplit.status()).isEqualTo(409);
        assertThat(fileSplit.stringField("code")).isEqualTo("transaction-split");
        assertThat(balanceOf(household.owner(), account)).isEqualTo("-20.0000");
    }

    @Test
    void a_split_row_cannot_be_filed_to_an_investment_and_a_filed_row_cannot_be_split() {
        // #96 with #161: a split row is several categories' spending, and money moved to an
        // investment is neither spending nor income. Neither can become the other.
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        String currency = household.owner().get("/api/accounts/" + account).stringField("currency");
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                "{\"name\":\"Robo\",\"kind\":\"INVESTMENT\",\"valuation\":\"MANUAL\",\"currency\":\"%s\",\"value\":\"1000.00\",\"valueAsOf\":\"%s\"}"
                                        .formatted(currency, today().minusDays(30)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        UUID robo = UUID.fromString(created.stringField("id"));
        UUID split = splitRow(household.owner(), account);
        UUID filed = createTransaction(household.owner(), account, date(), "-20.00", null);
        ApiResponse fileFirst =
                household
                        .owner()
                        .put(
                                "/api/transactions/" + filed + "/investment-move",
                                "{\"assetId\":\"%s\"}".formatted(robo));
        assertThat(fileFirst.status()).as(fileFirst.body()).isEqualTo(200);

        ApiResponse fileSplit =
                household
                        .owner()
                        .put(
                                "/api/transactions/" + split + "/investment-move",
                                "{\"assetId\":\"%s\"}".formatted(robo));
        ApiResponse splitFiled =
                split(
                        household.owner(),
                        filed,
                        versionOf(household.owner(), filed),
                        lines("-10.00", groceries(), "-10.00", home()));

        assertThat(fileSplit.status()).as(fileSplit.body()).isEqualTo(409);
        assertThat(fileSplit.stringField("code")).isEqualTo("transaction-split");
        assertThat(splitFiled.status()).as(splitFiled.body()).isEqualTo(409);
        assertThat(splitFiled.stringField("code")).isEqualTo("transaction-split");
        assertThat(splitFiled.stringField("reason")).isEqualTo("investment");
        // Nothing moved: the split row keeps its lines and isn't money moved; the filed row is
        // still one move, unsplit; the account holds both rows exactly as recorded (100.00 to
        // start, less 100.00 and 20.00).
        JsonNode splitRow = read(household.owner().get("/api/transactions/" + split));
        assertThat(lineAmounts(splitRow)).hasSize(2);
        assertThat(
                        splitRow.path("investment").isMissingNode()
                                || splitRow.path("investment").isNull())
                .isTrue();
        JsonNode filedRow = read(household.owner().get("/api/transactions/" + filed));
        assertThat(lineAmounts(filedRow)).isEmpty();
        assertThat(filedRow.path("investment").path("assetId").asString())
                .isEqualTo(robo.toString());
        assertThat(balanceOf(household.owner(), account)).isEqualTo("-20.0000");
    }

    @Test
    void a_split_row_cannot_be_paired_into_a_transfer() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID split = splitRow(household.owner(), current);
        UUID arriving = createTransaction(household.owner(), savings, date(), "100.00", null);

        ApiResponse paired =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + split + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(
                                                arriving,
                                                versionOf(household.owner(), split),
                                                versionOf(household.owner(), arriving)));

        assertThat(paired.status()).as(paired.body()).isEqualTo(409);
        assertThat(paired.stringField("code")).isEqualTo("transaction-split");
    }

    @Test
    void cash_back_cannot_be_split_and_a_split_bank_row_cannot_become_cash_back() {
        Household household = seedHousehold();
        UUID card = card(household.owner());
        ApiResponse recorded =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/cash-back",
                                "{\"amount\":\"25.00\",\"date\":\"%s\"}".formatted(date()));
        UUID cashBack = UUID.fromString(read201(recorded).get("transactionId").asString());
        UUID bankRow = createTransaction(household.owner(), card, date(), "15.00", null);
        jdbc.update(
                "UPDATE transactions SET external_id = ? WHERE id = ?",
                "sfin1:" + bankRow,
                bankRow);
        assertThat(
                        split(
                                        household.owner(),
                                        bankRow,
                                        versionOf(household.owner(), bankRow),
                                        lines("10.00", null, "5.00", null))
                                .status())
                .isEqualTo(200);
        String balanceBefore = balanceOf(household.owner(), card);

        ApiResponse splitCashBack =
                split(
                        household.owner(),
                        cashBack,
                        versionOf(household.owner(), cashBack),
                        lines("20.00", null, "5.00", null));
        ApiResponse claimed =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/cash-back",
                                "{\"amount\":\"15.00\",\"date\":\"%s\",\"bankMatchToken\":\"%s\"}"
                                        .formatted(
                                                date(),
                                                bankMatchToken(household.owner(), card, "15.00")));

        assertThat(splitCashBack.status()).isEqualTo(409);
        assertThat(splitCashBack.stringField("code")).isEqualTo("transaction-split");
        assertThat(splitCashBack.stringField("reason")).isEqualTo("cash-back");
        assertThat(claimed.status()).as(claimed.body()).isEqualTo(409);
        assertThat(claimed.stringField("code")).isEqualTo("transaction-split");
        assertThat(balanceOf(household.owner(), card)).isEqualTo(balanceBefore);
    }

    @Test
    void a_bill_payment_on_a_split_row_cannot_change_its_amount_without_new_lines() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        ApiResponse bill =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                "{\"name\":\"Rent\",\"expectedAmount\":\"80.00\",\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":15}}");
        String occurrence =
                "/api/bills/" + read201(bill).get("id").asString() + "/occurrences/2099-03-15";
        ApiResponse paid =
                household
                        .owner()
                        .put(
                                occurrence,
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(account));
        UUID row = UUID.fromString(read(paid).get("transactionId").asString());
        assertThat(
                        split(
                                        household.owner(),
                                        row,
                                        versionOf(household.owner(), row),
                                        lines("-50.00", groceries(), "-30.00", home()))
                                .status())
                .isEqualTo(200);

        ApiResponse restated =
                household
                        .owner()
                        .put(occurrence, "{\"status\":\"PAID\",\"actualAmount\":\"85.00\"}");

        assertThat(restated.status()).as(restated.body()).isEqualTo(409);
        assertThat(restated.stringField("code")).isEqualTo("transaction-split");
        assertThat(balanceOf(household.owner(), account)).isEqualTo("20.0000");
        assertThat(lineAmounts(read(household.owner().get("/api/transactions/" + row))))
                .containsExactly("-50.0000", "-30.0000");
    }

    @Test
    void a_debt_payment_on_a_split_row_cannot_change_its_amount_without_new_lines() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + visa + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"80.00\",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true}"
                                        .formatted(date(), account));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        UUID row = UUID.fromString(logged.stringField("transactionId"));
        assertThat(
                        split(
                                        household.owner(),
                                        row,
                                        versionOf(household.owner(), row),
                                        lines("-50.00", groceries(), "-30.00", home()))
                                .status())
                .isEqualTo(200);

        ApiResponse restated =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + visa + "/payments/" + logged.stringField("id"),
                                "{\"amount\":\"85.00\",\"version\":%d}"
                                        .formatted(logged.numberField("version")));

        assertThat(restated.status()).as(restated.body()).isEqualTo(409);
        assertThat(restated.stringField("code")).isEqualTo("transaction-split");
        assertThat(balanceOf(household.owner(), account)).isEqualTo("20.0000");
        assertThat(lineAmounts(read(household.owner().get("/api/transactions/" + row))))
                .containsExactly("-50.0000", "-30.0000");
    }

    @Test
    void a_paycheck_deposit_on_a_split_row_cannot_change_its_amount_without_new_lines() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        ApiResponse source =
                household
                        .owner()
                        .post(
                                "/api/income",
                                "{\"name\":\"Northwind\",\"amount\":\"2620.00\",\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":28},\"accountId\":\"%s\"}"
                                        .formatted(account));
        String paycheck =
                "/api/income/" + read201(source).get("id").asString() + "/paychecks/2099-03-28";
        ApiResponse received = household.owner().put(paycheck, "{\"recordDeposit\":true}");
        UUID row = UUID.fromString(read(received).get("transactionId").asString());
        assertThat(
                        split(
                                        household.owner(),
                                        row,
                                        versionOf(household.owner(), row),
                                        lines("2000.00", null, "620.00", null))
                                .status())
                .isEqualTo(200);

        ApiResponse restated = household.owner().put(paycheck, "{\"receivedAmount\":\"2500.00\"}");

        assertThat(restated.status()).as(restated.body()).isEqualTo(409);
        assertThat(restated.stringField("code")).isEqualTo("transaction-split");
        assertThat(balanceOf(household.owner(), account)).isEqualTo("2720.0000");
        assertThat(lineAmounts(read(household.owner().get("/api/transactions/" + row))))
                .containsExactly("2000.0000", "620.0000");
    }

    @Test
    void the_database_refuses_an_amount_the_lines_no_longer_add_up_to() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = splitRow(household.owner(), account);

        assertThatThrownBy(
                        () ->
                                transaction.executeWithoutResult(
                                        status ->
                                                jdbc.update(
                                                        "UPDATE transactions SET amount = -90 WHERE id = ?",
                                                        row)))
                .hasMessageContaining("is not a valid split");
        assertThat(balanceOf(household.owner(), account)).isEqualTo("0.0000");
    }

    // ----------------------------------------------------- what reads categories reads the lines

    @Test
    void reports_count_each_line_under_its_own_category() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        String incomeBefore = monthSpending(household.owner());
        splitRow(household.owner(), account);

        JsonNode report =
                read(
                        household
                                .owner()
                                .get(
                                        "/api/reports/spending-by-category?from=%s&to=%s"
                                                .formatted(month(), month())));
        JsonNode categories = report.get("currencies").get(0).get("categories");

        assertThat(spendingOf(categories, "Groceries")).isEqualTo("60.0000");
        assertThat(spendingOf(categories, "Home")).isEqualTo("40.0000");
        assertThat(report.get("currencies").get(0).get("uncategorised").get("count").asLong())
                .isZero();
        assertThat(monthSpending(household.owner()))
                .as("the month's spending is the row's total, counted once")
                .isNotEqualTo(incomeBefore)
                .isEqualTo("100.0000");
    }

    @Test
    void the_ledger_finds_a_split_row_by_any_of_its_categories() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = splitRow(household.owner(), account);

        assertThat(ledgerIds(household.owner(), "categoryId=" + home())).containsExactly(row);
        assertThat(ledgerIds(household.owner(), "categoryId=" + groceries())).containsExactly(row);
        assertThat(ledgerIds(household.owner(), "categoryId=" + seededCategoryId("Transport")))
                .isEmpty();
        assertThat(ledgerIds(household.owner(), "uncategorised=true")).isEmpty();
    }

    @Test
    void deleting_a_lines_category_puts_the_row_in_needs_a_category_and_keeps_the_money() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID gifts = createCategory(household.owner(), "Gifts", "EXPENSE", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", null);
        assertThat(
                        split(
                                        household.owner(),
                                        row,
                                        versionOf(household.owner(), row),
                                        lines("-70.00", groceries(), "-30.00", gifts))
                                .status())
                .isEqualTo(200);

        assertThat(household.owner().delete("/api/categories/" + gifts).status()).isEqualTo(204);

        JsonNode after = read(household.owner().get("/api/transactions/" + row));
        assertThat(lineAmounts(after)).containsExactly("-70.0000", "-30.0000");
        assertThat(after.get("splits").get(1).get("categoryId").isNull()).isTrue();
        assertThat(ledgerIds(household.owner(), "uncategorised=true")).containsExactly(row);
        assertThat(balanceOf(household.owner(), account)).isEqualTo("0.0000");
    }

    @Test
    void the_check_in_never_asks_one_category_for_a_split_row() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", null);
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        LocalDate from = today().minusDays(7);
        assertThat(checkInLedger.countUncategorised(householdId, "GBP", from, today())).isOne();

        split(
                household.owner(),
                row,
                versionOf(household.owner(), row),
                lines("-60.00", null, "-40.00", groceries()));

        assertThat(checkInLedger.countUncategorised(householdId, "GBP", from, today())).isZero();
        assertThat(
                        checkInLedger.uncategorised(
                                householdId, "GBP", from, today(), PageRequest.of(0, 50)))
                .isEmpty();
    }

    @Test
    void whats_left_does_not_move_when_a_row_is_split() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-100.00", groceries());
        String path = "/api/periods/" + month() + "/summary";
        JsonNode before = read(household.owner().get(path));

        split(
                household.owner(),
                row,
                versionOf(household.owner(), row),
                lines("-60.00", groceries(), "-40.00", home()));

        assertThat(read(household.owner().get(path))).isEqualTo(before);
    }

    // ------------------------------------------------------------------------- disclosure

    @Test
    void no_line_amount_or_tag_name_reaches_a_log_even_at_debug() {
        captured.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        captured.start();
        root.setLevel(Level.DEBUG);
        root.addAppender(captured);
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID row = createTransaction(household.owner(), account, date(), "-8765.43", null);

        split(
                household.owner(),
                row,
                versionOf(household.owner(), row),
                lines("-8000.01", groceries(), "-765.42", home()));
        split(
                household.owner(),
                row,
                versionOf(household.owner(), row),
                lines("-8000.01", groceries(), "-700.00", home()));
        household
                .owner()
                .patch(
                        "/api/transactions/" + row,
                        "{\"version\":%d,\"tags\":[\"Surgery for Rex\"]}"
                                .formatted(versionOf(household.owner(), row)));
        UUID tag =
                UUID.fromString(
                        read(household.owner().get("/api/tags"))
                                .get("content")
                                .get(0)
                                .get("id")
                                .asString());
        household.owner().patch("/api/tags/" + tag, "{\"name\":\"Vet bills\"}");

        String logged =
                new ArrayList<>(captured.list)
                        .stream()
                                .map(ILoggingEvent::getFormattedMessage)
                                .collect(Collectors.joining("\n"));
        assertThat(logged)
                .doesNotContain("8000.01")
                .doesNotContain("765.42")
                .doesNotContain("8765.43")
                .as("nor the remainder a refused split reported")
                .doesNotContain("65.42")
                .as("nor a tag's name")
                .doesNotContain("Surgery for Rex")
                .doesNotContain("Vet bills");
    }

    // --------------------------------------------------------------------------- helpers

    private UUID card(ApiClient client) {
        ApiResponse created =
                client.post(
                        "/api/accounts",
                        "{\"name\":\"Card\",\"type\":\"CREDIT_CARD\",\"currency\":\"GBP\",\"openingBalance\":\"0.00\"}");
        return UUID.fromString(read201(created).get("id").asString());
    }

    private static String bankMatchToken(ApiClient client, UUID account, String amount) {
        ApiResponse found =
                client.post(
                        "/api/bank-candidates",
                        "{\"legs\":[{\"accountId\":\"%s\",\"amount\":\"%s\",\"date\":\"%s\"}]}"
                                .formatted(account, amount, date()));
        return read(found).get("legs").get(0).get("candidates").get(0).get("token").asString();
    }

    private UUID groceries() {
        return seededCategoryId("Groceries");
    }

    private UUID home() {
        return seededCategoryId("Home");
    }

    /** A -100 row split 60 Groceries / 40 Home. */
    private UUID splitRow(ApiClient client, UUID account) {
        UUID row = createTransaction(client, account, date(), "-100.00", null);
        ApiResponse split =
                split(
                        client,
                        row,
                        versionOf(client, row),
                        lines("-60.00", groceries(), "-40.00", home()));
        assertThat(split.status()).as(split.body()).isEqualTo(200);
        return row;
    }

    private ApiResponse split(ApiClient client, UUID row, long version, String lines) {
        return client.patch(
                "/api/transactions/" + row,
                "{\"version\":%d,\"splits\":%s}".formatted(version, lines));
    }

    /** Pairs of amount and category (or null), as a JSON array of lines. */
    private static String lines(Object... amountsAndCategories) {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < amountsAndCategories.length; i += 2) {
            Object category = amountsAndCategories[i + 1];
            lines.add(
                    "{\"amount\":\"%s\",\"categoryId\":%s}"
                            .formatted(
                                    amountsAndCategories[i],
                                    category == null ? "null" : "\"" + category + "\""));
        }
        return lines.stream().collect(Collectors.joining(",", "[", "]"));
    }

    private static long versionOf(ApiClient client, UUID row) {
        return client.get("/api/transactions/" + row).numberField("version");
    }

    private static String balanceOf(ApiClient client, UUID account) {
        return client.get("/api/accounts/" + account).stringField("balance");
    }

    private static List<String> lineAmounts(JsonNode row) {
        List<String> amounts = new ArrayList<>();
        row.get("splits").forEach(line -> amounts.add(line.get("amount").asString()));
        return amounts;
    }

    private static List<UUID> ledgerIds(ApiClient client, String query) {
        List<UUID> ids = new ArrayList<>();
        read(client.get("/api/transactions?" + query))
                .get("content")
                .forEach(row -> ids.add(UUID.fromString(row.get("id").asString())));
        return ids;
    }

    private static String spendingOf(JsonNode categories, String name) {
        return findSpending(categories, name)
                .orElseThrow(() -> new AssertionError("no " + name + " in " + categories));
    }

    private static Optional<String> findSpending(JsonNode categories, String name) {
        for (JsonNode category : categories) {
            if (category.get("name").asString().equals(name)) {
                return Optional.of(category.get("spending").asString());
            }
            Optional<String> child = findSpending(category.get("children"), name);
            if (child.isPresent()) {
                return child;
            }
        }
        return Optional.empty();
    }

    private static String monthSpending(ApiClient client) {
        JsonNode currencies =
                read(client.get(
                                "/api/reports/income-and-spending?from=%s&to=%s"
                                        .formatted(month(), month())))
                        .get("currencies");
        return currencies.isEmpty()
                ? "none"
                : currencies.get(0).get("months").get(0).get("spending").asString();
    }

    private UUID envelope(ApiClient client) {
        ApiResponse created =
                client.post(
                        "/api/envelopes",
                        "{\"name\":\"Groceries\",\"period\":\"%s\",\"amount\":\"400.00\"}"
                                .formatted(month()));
        return UUID.fromString(read201(created).get("id").asString());
    }

    private static ApiResponse attach(ApiClient client, UUID envelope, UUID row) {
        return client.post(
                "/api/envelopes/" + envelope + "/entries",
                "{\"transactionId\":\"%s\"}".formatted(row));
    }

    private static JsonNode read(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode read201(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return JSON.readTree(response.body());
    }
}
