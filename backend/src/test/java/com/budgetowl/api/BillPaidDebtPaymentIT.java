package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Marking a debt's bill paid also records the payment on the debt, when the client says so, and
 * un-paying takes back exactly that payment (#127, ADR-0045).
 *
 * <p>Every case reads the account balance and the debt, not only the occurrence: the mark debits
 * the account once (it records the spending) and the debt payment moves only the debt (CLAUDE.md
 * rule 13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillPaidDebtPaymentIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    private static final LocalDate DUE = YearMonth.from(TODAY).atDay(15);

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    @Test
    void marking_paid_with_the_flag_records_one_debt_payment_and_debits_the_account_once() {
        Setup s = setup();
        BigDecimal accountBefore = accountBalance(s, s.checking);
        BigDecimal debtBefore = debtBalance(s);
        long transactionsBefore = count("transactions");

        ApiResponse marked = markPaid(s.household.owner(), s, true);

        assertThat(marked.status()).as(marked.body()).isEqualTo(200);
        assertThat(count("transactions")).isEqualTo(transactionsBefore + 1);
        assertThat(accountBalance(s, s.checking))
                .isEqualByComparingTo(accountBefore.subtract(new BigDecimal("118.00")));
        JsonNode payments = payments(s);
        assertThat(payments.get("content")).hasSize(1);
        // The debt payment is a record of the loan, not a second spend.
        assertThat(payments.at("/content/0/transactionId").isNull()).isTrue();
        assertThat(new BigDecimal(payments.at("/content/0/amount").asString())).isPositive();
        assertThat(debtBalance(s)).isLessThan(debtBefore);
        assertThat(paymentsNamingTheTransaction(s)).isEqualTo(1);
    }

    @Test
    void marking_paid_without_the_flag_is_what_it_always_was() {
        Setup s = setup();
        BigDecimal accountBefore = accountBalance(s, s.checking);
        BigDecimal debtBefore = debtBalance(s);

        ApiResponse marked = markPaid(s.household.owner(), s, false);
        ApiResponse absent =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                                "{\"status\":\"PAID\",\"actualAmount\":\"118.00\","
                                        + "\"paidFromAccountId\":\"%s\"}".formatted(s.checking));

        assertThat(marked.status()).as(marked.body()).isEqualTo(200);
        assertThat(absent.status()).as(absent.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
        assertThat(accountBalance(s, s.checking))
                .isEqualByComparingTo(accountBefore.subtract(new BigDecimal("118.00")));
    }

    @Test
    void marking_paid_twice_still_records_one_payment_and_one_debit() {
        Setup s = setup();
        BigDecimal accountBefore = accountBalance(s, s.checking);

        assertThat(markPaid(s.household.owner(), s, true).status()).isEqualTo(200);
        BigDecimal debtOnce = debtBalance(s);
        ApiResponse again = markPaid(s.household.owner(), s, true);

        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(payments(s).get("content")).hasSize(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtOnce);
        assertThat(accountBalance(s, s.checking))
                .isEqualByComparingTo(accountBefore.subtract(new BigDecimal("118.00")));
    }

    @Test
    void ticking_the_box_later_adds_the_payment_to_a_payment_already_marked() {
        Setup s = setup();
        assertThat(markPaid(s.household.owner(), s, false).status()).isEqualTo(200);
        assertThat(count("debt_payments")).isZero();
        BigDecimal accountAfterMark = accountBalance(s, s.checking);

        ApiResponse later =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                                "{\"status\":\"PAID\",\"recordDebtPayment\":true}");

        assertThat(later.status()).as(later.body()).isEqualTo(200);
        assertThat(payments(s).get("content")).hasSize(1);
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(accountAfterMark);
    }

    @Test
    void marking_it_due_again_takes_back_the_payment_and_the_transaction_it_recorded() {
        Setup s = setup();
        BigDecimal accountBefore = accountBalance(s, s.checking);
        BigDecimal debtBefore = debtBalance(s);
        long transactionsBefore = count("transactions");
        assertThat(markPaid(s.household.owner(), s, true).status()).isEqualTo(200);

        ApiResponse undone =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                                "{\"status\":\"DUE\"}");

        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isZero();
        assertThat(count("transactions")).isEqualTo(transactionsBefore);
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(accountBefore);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
    }

    @Test
    void forgetting_the_occurrence_takes_back_the_payment_too() {
        Setup s = setup();
        BigDecimal debtBefore = debtBalance(s);
        assertThat(markPaid(s.household.owner(), s, true).status()).isEqualTo(200);

        ApiResponse forgotten =
                s.household.owner().delete("/api/bills/" + s.bill + "/occurrences/" + DUE);

        assertThat(forgotten.status()).as(forgotten.body()).isEqualTo(204);
        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
    }

    @Test
    void marking_it_due_does_not_take_back_a_payment_an_attach_logged() {
        Setup s = setup();
        UUID spent = charge(s, "-118.00");
        ApiResponse attached =
                s.household
                        .owner()
                        .post(
                                "/api/transactions/" + spent + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(s.bill, DUE));
        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isEqualTo(1);
        BigDecimal debtWithPayment = debtBalance(s);

        ApiResponse undone =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                                "{\"status\":\"DUE\"}");

        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtWithPayment);
    }

    @Test
    void linking_a_transaction_with_the_flag_records_the_payment_and_moves_no_money() {
        Setup s = setup();
        UUID spent = charge(s, "-118.00");
        BigDecimal accountBefore = accountBalance(s, s.checking);
        BigDecimal debtBefore = debtBalance(s);
        long transactionsBefore = count("transactions");

        ApiResponse linked =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                                "{\"status\":\"PAID\",\"transactionId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(spent));

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(count("transactions")).isEqualTo(transactionsBefore);
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(accountBefore);
        assertThat(payments(s).get("content")).hasSize(1);
        assertThat(debtBalance(s)).isLessThan(debtBefore);
    }

    @Test
    void a_bill_that_pays_no_debt_refuses_the_flag_and_writes_nothing() {
        Setup s = setup();
        long transactionsBefore = count("transactions");

        ApiResponse refused =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.otherBill + "/occurrences/" + DUE,
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(s.checking));

        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(count("transactions")).isEqualTo(transactionsBefore);
        assertThat(count("debt_payments")).isZero();
        assertThat(count("bill_occurrences")).isZero();
    }

    @Test
    void the_flag_with_nothing_to_name_is_refused_and_writes_nothing() {
        Setup s = setup();

        ApiResponse bare =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                                "{\"status\":\"PAID\",\"recordDebtPayment\":true}");
        ApiResponse notPaid =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                                "{\"status\":\"SKIPPED\",\"recordDebtPayment\":true}");

        assertThat(bare.status()).as(bare.body()).isEqualTo(400);
        assertThat(notPaid.status()).as(notPaid.body()).isEqualTo(400);
        assertThat(count("debt_payments")).isZero();
        assertThat(count("bill_occurrences")).isZero();
    }

    @Test
    void another_households_bill_is_not_found_with_or_without_the_flag() {
        Setup s = setup();
        UUID theirs = theirBill();

        ApiResponse withFlag =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + theirs + "/occurrences/" + DUE,
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(s.checking));
        ApiResponse without =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + theirs + "/occurrences/" + DUE,
                                "{\"status\":\"PAID\"}");

        assertThat(withFlag.status()).as(withFlag.body()).isEqualTo(404);
        assertThat(without.status()).isEqualTo(404);
        assertThat(count("debt_payments")).isZero();
    }

    @Test
    void a_viewer_cannot_mark_paid_with_or_without_the_flag() {
        Setup s = setup();
        long transactionsBefore = count("transactions");

        ApiResponse refused = markPaid(s.household.viewer(), s, true);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(count("transactions")).isEqualTo(transactionsBefore);
        assertThat(count("debt_payments")).isZero();
    }

    @Test
    void the_bill_says_which_debt_it_pays_so_a_client_can_offer_the_box() {
        Setup s = setup();

        JsonNode bill =
                JSON.readTree(
                        s.household
                                .owner()
                                .get("/api/bills/" + s.bill + "?period=" + YearMonth.from(DUE))
                                .body());
        JsonNode plain =
                JSON.readTree(
                        s.household
                                .owner()
                                .get("/api/bills/" + s.otherBill + "?period=" + YearMonth.from(DUE))
                                .body());

        assertThat(bill.get("debtId").asString()).isEqualTo(s.debt.toString());
        assertThat(bill.get("debtName").asString()).isEqualTo("Visa");
        assertThat(plain.path("debtId").isMissingNode() || plain.path("debtId").isNull()).isTrue();
    }

    // ------------------------------------------------------------------------------ helpers

    private record Setup(
            Household household, UUID checking, UUID bill, UUID otherBill, UUID debt) {}

    private Setup setup() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID visaBill = bill(household.owner(), "Visa", "118.00");
        UUID gym = bill(household.owner(), "Gym", "10.00");
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", visaBill);
        return new Setup(household, checking, visaBill, gym, debt);
    }

    private ApiResponse markPaid(ApiClient client, Setup s, boolean recordDebtPayment) {
        return client.put(
                "/api/bills/" + s.bill + "/occurrences/" + DUE,
                "{\"status\":\"PAID\",\"actualAmount\":\"118.00\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":%s}"
                        .formatted(s.checking, recordDebtPayment));
    }

    private JsonNode payments(Setup s) {
        return JSON.readTree(s.household.owner().get("/api/debts/" + s.debt + "/payments").body());
    }

    private BigDecimal debtBalance(Setup s) {
        return new BigDecimal(
                s.household.owner().get("/api/debts/" + s.debt).stringField("balance"));
    }

    private BigDecimal accountBalance(Setup s, UUID account) {
        return new BigDecimal(
                s.household.owner().get("/api/accounts/" + account).stringField("balance"));
    }

    /** Payments that name the transaction the bill's mark recorded, as undo finds them. */
    private long paymentsNamingTheTransaction(Setup s) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments p JOIN bill_occurrences o"
                        + " ON o.id = p.bill_occurrence_id"
                        + " WHERE p.plan_link_transaction_id = o.transaction_id"
                        + " AND p.transaction_id IS NULL AND o.bill_id = ?",
                Long.class,
                s.bill);
    }

    private UUID charge(Setup s, String amount) {
        ApiResponse response =
                s.household
                        .owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\",\"payeeName\":\"Visa\"}"
                                        .formatted(s.checking, TODAY, amount));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """
                                .formatted(name, amount));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    /** A bill in a second household, which the first must never reach. */
    private UUID theirBill() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID bill = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Hopper', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO bills (id, household_id, name, expected_amount,"
                                            + " schedule, day_of_month)"
                                            + " VALUES (?, ?, 'Their rent', 777.00, 'MONTHLY', 15)",
                                    bill,
                                    household);
                        });
        return bill;
    }
}
