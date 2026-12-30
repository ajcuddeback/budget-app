package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every way money reaches a card settles it as <i>Pay a card</i> does (#176 phase 2): the card's
 * charges oldest first, the manually tracked debt held at the card, and the card's bill.
 *
 * <ul>
 *   <li>G2: <i>Move money</i> into the card.
 *   <li>G3: a payment on the manually tracked debt held at the card, taken out of an account (Log a
 *       payment, Pay extra), is a transfer into the card; a bill's <i>Paid from</i> and the debt
 *       box on a row from another account point to Pay a card.
 * </ul>
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"CardHeldDebtPayments#log"},
        writers = {com.budgetowl.card.service.CardHeldDebtPayments.class})
class CardPathsSettleIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static LocalDate due() {
        return today().getDayOfMonth() <= 28 ? today() : today().withDayOfMonth(28);
    }

    private record Citi(ApiClient owner, UUID checking, UUID card, UUID debt, UUID bill) {}

    /** Checking with 1000, an Citi with a 300 purchase, its debt kept by hand, and its bill. */
    private Citi citi() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING", "1000.00");
        UUID card = account(owner, "Citi", "CREDIT_CARD", "0.00");
        createTransaction(owner, card, due().minusDays(5).toString(), "-300.00", null);
        UUID bill =
                created(
                        owner.post(
                                "/api/bills",
                                """
                                {"name":"Citi","expectedAmount":"300.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                                """
                                        .formatted(due().getDayOfMonth())));
        UUID debt =
                created(
                        owner.post(
                                "/api/debts",
                                """
                                {"name":"Citi","kind":"CREDIT_CARD","balance":"300.00",
                                 "balanceDate":"%s","apr":"20","minimumPayment":"25.00",
                                 "accountId":"%s","billId":"%s"}
                                """
                                        .formatted(due().minusDays(20), card, bill)));
        return new Citi(owner, checking, card, debt, bill);
    }

    private UUID account(ApiClient owner, String name, String type, String opening) {
        return created(
                owner.post(
                        "/api/accounts",
                        "{\"name\":\"%s\",\"type\":\"%s\",\"currency\":\"GBP\",\"openingBalance\":\"%s\"}"
                                .formatted(name, type, opening)));
    }

    private static UUID created(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isIn(200, 201);
        return UUID.fromString(response.stringField("id"));
    }

    private static JsonNode card(Citi citi) {
        return JSON.readTree(citi.owner().get("/api/accounts/" + citi.card() + "/card").body());
    }

    private long debtPayments(Citi citi) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE debt_id = ?", Long.class, citi.debt());
    }

    private String billStatus(Citi citi) {
        return jdbc
                .queryForList(
                        "SELECT status FROM bill_occurrences WHERE bill_id = ?",
                        String.class,
                        citi.bill())
                .stream()
                .findFirst()
                .orElse("DUE");
    }

    private BigDecimal netWorth(Citi citi) {
        return new BigDecimal(citi.owner().get("/api/net-worth").stringField("netWorth"));
    }

    // ------------------------------------------------------------------------------- G2

    @Test
    void move_money_into_the_card_pays_its_charges_its_debt_and_its_bill_and_undo_takes_it_back() {
        Citi citi = citi();
        BigDecimal worth = netWorth(citi);

        ApiResponse moved =
                citi.owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"300.00\"}"
                                        .formatted(citi.checking(), citi.card(), due()));
        assertThat(moved.status()).as(moved.body()).isEqualTo(201);

        assertThat(new BigDecimal(card(citi).get("unpaidTotal").asString()))
                .as("the purchase is paid")
                .isEqualByComparingTo("0");
        assertThat(debtPayments(citi)).as("the debt kept by hand is paid down").isEqualTo(1);
        assertThat(billStatus(citi)).as("the card's bill is marked").isEqualTo("PAID");
        assertThat(netWorth(citi))
                .as("money moved between our own accounts")
                .isEqualByComparingTo(worth);

        ApiResponse undone = citi.owner().delete("/api/transfers/" + moved.stringField("id"));
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(new BigDecimal(card(citi).get("unpaidTotal").asString()))
                .isEqualByComparingTo("300");
        assertThat(debtPayments(citi)).isZero();
        assertThat(billStatus(citi)).isEqualTo("DUE");
    }

    // ------------------------------------------------------------------------------- G3

    @Test
    void log_a_payment_taken_out_of_checking_pays_the_card_it_is_held_at() {
        Citi citi = citi();
        BigDecimal worth = netWorth(citi);

        ApiResponse logged =
                citi.owner()
                        .post(
                                "/api/debts/" + citi.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true}"
                                        .formatted(due(), citi.checking()));

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(accountBalance(citi.owner(), citi.checking())).isEqualByComparingTo("700");
        assertThat(accountBalance(citi.owner(), citi.card()))
                .as("the card moved: the money went into it")
                .isEqualByComparingTo("0");
        assertThat(new BigDecimal(card(citi).get("unpaidTotal").asString()))
                .isEqualByComparingTo("0");
        assertThat(debtPayments(citi)).isEqualTo(1);
        assertThat(billStatus(citi)).isEqualTo("PAID");
        assertThat(netWorth(citi)).as("nothing left the household").isEqualByComparingTo(worth);
    }

    @Test
    void the_payment_alone_is_still_the_payment_alone() {
        Citi citi = citi();

        ApiResponse logged =
                citi.owner()
                        .post(
                                "/api/debts/" + citi.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"100.00\"}".formatted(due()));

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(accountBalance(citi.owner(), citi.card())).isEqualByComparingTo("-300");
        assertThat(debtPayments(citi)).isEqualTo(1);
    }

    @Test
    void a_bills_paid_from_and_the_debt_box_on_another_accounts_row_point_to_pay_a_card() {
        Citi citi = citi();

        ApiResponse paidFrom =
                citi.owner()
                        .put(
                                "/api/bills/" + citi.bill() + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"actualAmount\":\"300.00\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(citi.checking()));
        assertThat(paidFrom.status()).as(paidFrom.body()).isEqualTo(400);
        assertThat(paidFrom.body()).contains("\"reason\":\"pay-the-card\"");

        UUID row =
                createTransaction(citi.owner(), citi.checking(), due().toString(), "-300.00", null);
        ApiResponse boxed =
                citi.owner()
                        .post(
                                "/api/transactions/" + row + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(citi.bill(), due()));
        assertThat(boxed.status()).as(boxed.body()).isEqualTo(400);
        assertThat(boxed.body()).contains("\"reason\":\"pay-the-card\"");
        assertThat(debtPayments(citi)).isZero();
        assertThat(accountBalance(citi.owner(), citi.checking())).isEqualByComparingTo("700");
    }

    // ------------------------------------------------------------------------------- F3

    @Test
    void a_row_already_in_the_ledger_named_as_a_card_held_debts_payment_points_to_pay_a_card() {
        Citi citi = citi();
        UUID row =
                createTransaction(citi.owner(), citi.checking(), due().toString(), "-300.00", null);

        ApiResponse named =
                citi.owner()
                        .post(
                                "/api/debts/" + citi.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"transactionId\":\"%s\"}"
                                        .formatted(due(), row));

        assertThat(named.status()).as(named.body()).isEqualTo(400);
        assertThat(named.body()).contains("\"reason\":\"pay-the-card\"");
        assertThat(debtPayments(citi)).as("the debt is not paid down alone").isZero();
        assertThat(new BigDecimal(card(citi).get("unpaidTotal").asString()))
                .isEqualByComparingTo("300");
        assertThat(accountBalance(citi.owner(), citi.checking())).isEqualByComparingTo("700");
        assertThat(accountBalance(citi.owner(), citi.card())).isEqualByComparingTo("-300");
    }

    @Test
    void naming_a_row_on_a_card_held_debts_payment_by_correcting_it_points_to_pay_a_card() {
        Citi citi = citi();
        ApiResponse alone =
                citi.owner()
                        .post(
                                "/api/debts/" + citi.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\"}".formatted(due()));
        assertThat(alone.status()).as(alone.body()).isEqualTo(201);
        String payment = alone.stringField("id");
        long version = JSON.readTree(alone.body()).get("version").asLong();
        UUID row =
                createTransaction(citi.owner(), citi.checking(), due().toString(), "-300.00", null);

        ApiResponse named =
                citi.owner()
                        .patch(
                                "/api/debts/" + citi.debt() + "/payments/" + payment,
                                "{\"version\":%d,\"transactionId\":\"%s\"}"
                                        .formatted(version, row));

        assertThat(named.status()).as(named.body()).isEqualTo(400);
        assertThat(named.body()).contains("\"reason\":\"pay-the-card\"");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE transaction_id = ?",
                                Long.class,
                                row))
                .isZero();
        assertThat(new BigDecimal(card(citi).get("unpaidTotal").asString()))
                .isEqualByComparingTo("300");
        assertThat(accountBalance(citi.owner(), citi.checking())).isEqualByComparingTo("700");
        assertThat(accountBalance(citi.owner(), citi.card())).isEqualByComparingTo("-300");
    }

    // ------------------------------------------------------------------------------- L6

    @Test
    void
            the_server_says_the_debt_box_does_not_apply_to_a_card_held_debts_bill_and_does_to_a_loans() {
        Citi citi = citi();
        UUID loanBill =
                created(
                        citi.owner()
                                .post(
                                        "/api/bills",
                                        """
                                        {"name":"Car loan","expectedAmount":"250.00",
                                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                                        """
                                                .formatted(due().getDayOfMonth())));
        created(
                citi.owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Car loan","kind":"INSTALLMENT","balance":"5000.00",
                                 "balanceDate":"%s","apr":"6","minimumPayment":"250.00",
                                 "billId":"%s"}
                                """
                                        .formatted(due().minusDays(20), loanBill)));
        String period = due().toString().substring(0, 7);

        JsonNode citiBill =
                JSON.readTree(
                        citi.owner().get("/api/bills/" + citi.bill() + "?period=" + period).body());
        JsonNode loan =
                JSON.readTree(
                        citi.owner().get("/api/bills/" + loanBill + "?period=" + period).body());
        assertThat(citiBill.get("debtName").asString())
                .as("the bill still names its debt")
                .isEqualTo("Citi");
        assertThat(citiBill.get("debtPrompt").asBoolean())
                .as("Pay a card pays a debt held at a card: no box")
                .isFalse();
        assertThat(loan.get("debtPrompt").asBoolean()).isTrue();

        UUID row =
                createTransaction(citi.owner(), citi.checking(), due().toString(), "-300.00", null);
        JsonNode offered =
                JSON.readTree(
                        citi.owner().get("/api/transactions/" + row + "/plan-candidates").body());
        for (JsonNode each : offered.get("bills")) {
            boolean isAmex = citi.bill().toString().equals(each.get("billId").asString());
            assertThat(each.get("debtPrompt").asBoolean()).as(each.toString()).isEqualTo(!isAmex);
        }
        JsonNode picker =
                JSON.readTree(
                        citi.owner()
                                .get(
                                        "/api/bills/"
                                                + citi.bill()
                                                + "/occurrences/"
                                                + due()
                                                + "/transaction-candidates")
                                .body());
        assertThat(picker.get("debtPrompt").asBoolean()).isFalse();
    }
}
