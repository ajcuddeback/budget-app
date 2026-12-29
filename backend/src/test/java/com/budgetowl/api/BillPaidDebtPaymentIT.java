package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
@CoversMoneyWrites(
        value = {
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, boolean)",
            "PlanLinkService#forgetOccurrence",
            "PlanLinkService#markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID, boolean)",
            "PlanLinkService#recordOccurrence"
        },
        writers = {com.budgetowl.planlink.service.PlanLinkService.class})
class BillPaidDebtPaymentIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static LocalDate due() {
        return YearMonth.from(today()).atDay(15);
    }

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
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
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
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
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
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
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
                s.household.owner().delete("/api/bills/" + s.bill + "/occurrences/" + due());

        assertThat(forgotten.status()).as(forgotten.body()).isEqualTo(204);
        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DUE", "SKIPPED", "DELETE"})
    void un_paying_takes_back_the_payment_an_attach_logged_and_it_can_be_paid_again(String how) {
        Setup s = setup();
        UUID spent = charge(s, "-118.00");
        BigDecimal accountBefore = accountBalance(s, s.checking);
        BigDecimal debtBefore = debtBalance(s);
        assertThat(attach(s, spent).status()).isEqualTo(200);
        BigDecimal debtPaid = debtBalance(s);
        assertThat(debtPaid).isLessThan(debtBefore);

        ApiResponse undone = unpay(s.household.owner(), s, how);

        assertThat(undone.status()).as(undone.body()).isIn(200, 204);
        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
        // The attach only linked the charge: it stays, and so does the account's balance.
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(accountBefore);
        if ("SKIPPED".equals(how)) {
            assertThat(unpay(s.household.owner(), s, "DUE").status()).isEqualTo(200);
        }
        ApiResponse again = attach(s, spent);
        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtPaid);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DUE", "SKIPPED", "DELETE"})
    void un_paying_leaves_a_payment_added_on_the_debt_itself(String how) {
        Setup s = setup();
        ApiResponse byHand =
                s.household
                        .owner()
                        .post(
                                "/api/debts/" + s.debt + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"50.00\"}".formatted(today()));
        assertThat(byHand.status()).as(byHand.body()).isEqualTo(201);
        BigDecimal debtAfterHand = debtBalance(s);
        assertThat(attach(s, charge(s, "-118.00")).status()).isEqualTo(200);

        assertThat(unpay(s.household.owner(), s, how).status()).isIn(200, 204);

        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtAfterHand);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DUE", "SKIPPED", "DELETE"})
    void a_viewer_and_another_household_cannot_un_pay_an_attached_payment(String how) {
        Setup s = setup();
        assertThat(attach(s, charge(s, "-118.00")).status()).isEqualTo(200);
        BigDecimal debtPaid = debtBalance(s);
        Theirs theirs = theirs();

        ApiResponse viewer = unpay(s.household.viewer(), s, how);
        String path = "/api/bills/" + theirs.bill + "/occurrences/" + due();
        ApiResponse elsewhere =
                "DELETE".equals(how)
                        ? s.household.owner().delete(path)
                        : s.household.owner().put(path, "{\"status\":\"%s\"}".formatted(how));

        assertThat(viewer.status()).isEqualTo(403);
        assertThat(elsewhere.status()).isEqualTo(404);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtPaid);
    }

    @Test
    void a_payment_left_behind_by_an_older_un_pay_counts_once_when_paid_again() {
        Setup s = setup();
        UUID spent = charge(s, "-118.00");
        assertThat(attach(s, spent).status()).isEqualTo(200);
        BigDecimal debtPaid = debtBalance(s);
        // What an install from before #113 holds: the bill due again, the payment still there.
        jdbc.update(
                "UPDATE bill_occurrences SET status = 'DUE', actual_amount = NULL,"
                        + " paid_date = NULL, transaction_id = NULL");

        ApiResponse again = attach(s, spent);

        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtPaid);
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
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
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
                                "/api/bills/" + s.otherBill + "/occurrences/" + due(),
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
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"recordDebtPayment\":true}");
        ApiResponse notPaid =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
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
                                "/api/bills/" + theirs + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(s.checking));
        ApiResponse without =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + theirs + "/occurrences/" + due(),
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
                                .get("/api/bills/" + s.bill + "?period=" + YearMonth.from(due()))
                                .body());
        JsonNode plain =
                JSON.readTree(
                        s.household
                                .owner()
                                .get(
                                        "/api/bills/"
                                                + s.otherBill
                                                + "?period="
                                                + YearMonth.from(due()))
                                .body());

        assertThat(bill.get("debtId").asString()).isEqualTo(s.debt.toString());
        assertThat(bill.get("debtName").asString()).isEqualTo("Visa");
        assertThat(plain.path("debtId").isMissingNode() || plain.path("debtId").isNull()).isTrue();
    }

    @Test
    void another_households_account_is_not_found_and_nothing_is_written() {
        Setup s = setup();
        Theirs theirs = theirs();
        long transactionsBefore = count("transactions");

        ApiResponse refused =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"actualAmount\":\"118.00\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(theirs.account));

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertThat(count("transactions")).isEqualTo(transactionsBefore);
        assertThat(count("debt_payments")).isZero();
        assertThat(count("bill_occurrences")).isZero();
    }

    @Test
    void another_households_transaction_is_not_found_and_nothing_is_written() {
        Setup s = setup();
        Theirs theirs = theirs();

        ApiResponse refused =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"transactionId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(theirs.transaction));

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertThat(count("debt_payments")).isZero();
        assertThat(count("bill_occurrences")).isZero();
    }

    @Test
    void a_viewer_cannot_undo_or_forget_a_marked_payment() {
        Setup s = setup();
        assertThat(markPaid(s.household.owner(), s, true).status()).isEqualTo(200);
        BigDecimal debtWithPayment = debtBalance(s);

        ApiResponse due =
                s.household
                        .viewer()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                "{\"status\":\"DUE\"}");
        ApiResponse forgotten =
                s.household.viewer().delete("/api/bills/" + s.bill + "/occurrences/" + due());

        assertThat(due.status()).isEqualTo(403);
        assertThat(forgotten.status()).isEqualTo(403);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtWithPayment);
    }

    @Test
    void the_bearer_transport_marks_and_undoes_with_the_same_checks() {
        Setup s = setup();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        BigDecimal accountBefore = accountBalance(s, s.checking);

        ApiResponse marked = markPaid(phone, s, true);
        ApiResponse refused =
                viewersPhone.put(
                        "/api/bills/" + s.bill + "/occurrences/" + due(), "{\"status\":\"DUE\"}");

        assertThat(marked.status()).as(marked.body()).isEqualTo(200);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(accountBalance(s, s.checking))
                .isEqualByComparingTo(accountBefore.subtract(new BigDecimal("118.00")));
        ApiResponse undone =
                phone.put("/api/bills/" + s.bill + "/occurrences/" + due(), "{\"status\":\"DUE\"}");
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isZero();
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(accountBefore);
    }

    @Test
    void a_write_without_the_csrf_token_is_refused_and_writes_nothing() {
        Setup s = setup();
        ApiClient noToken = signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken();

        ApiResponse refused = markPaid(noToken, s, true);

        assertThat(refused.status()).as(refused.body()).isEqualTo(403);
        assertThat(count("debt_payments")).isZero();
        assertThat(count("bill_occurrences")).isZero();
    }

    @Test
    void restating_paid_from_another_account_moves_the_payment_and_the_debit() {
        Setup s = setup();
        UUID savings = createAccount(s.household.owner(), "Savings", "2222");
        BigDecimal checkingBefore = accountBalance(s, s.checking);
        BigDecimal savingsBefore = accountBalance(s, savings);
        BigDecimal debtBefore = debtBalance(s);
        assertThat(markPaid(s.household.owner(), s, true).status()).isEqualTo(200);

        ApiResponse restated =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"actualAmount\":\"118.00\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(savings));

        assertThat(restated.status()).as(restated.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(paymentsNamingTheTransaction(s)).isEqualTo(1);
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(checkingBefore);
        assertThat(accountBalance(s, savings))
                .isEqualByComparingTo(savingsBefore.subtract(new BigDecimal("118.00")));
        assertThat(debtBalance(s)).isLessThan(debtBefore);
    }

    @Test
    void deleting_the_transaction_a_mark_recorded_takes_the_debt_payment_with_it() {
        Setup s = setup();
        BigDecimal accountBefore = accountBalance(s, s.checking);
        BigDecimal debtBefore = debtBalance(s);
        ApiResponse marked = markPaid(s.household.owner(), s, true);
        assertThat(marked.status()).as(marked.body()).isEqualTo(200);
        UUID recorded = UUID.fromString(marked.stringField("transactionId"));

        ApiResponse deleted = s.household.owner().delete("/api/transactions/" + recorded);

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(204);
        assertThat(count("debt_payments")).isZero();
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(accountBefore);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
    }

    @Test
    void deleting_a_transaction_that_was_only_linked_leaves_the_attach_payment() {
        Setup s = setup();
        UUID spent = charge(s, "-118.00");
        ApiResponse attached =
                s.household
                        .owner()
                        .post(
                                "/api/transactions/" + spent + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(s.bill, due()));
        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        BigDecimal debtWithPayment = debtBalance(s);

        ApiResponse deleted = s.household.owner().delete("/api/transactions/" + spent);

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(204);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtWithPayment);
    }

    @Test
    void a_payment_already_logged_on_the_debt_is_offered_with_the_question_and_not_doubled() {
        Setup s = setup();
        // A bare tick cannot record the debt payment, so the person adds it on the debt's page.
        assertThat(
                        s.household
                                .owner()
                                .put(
                                        "/api/bills/" + s.bill + "/occurrences/" + due(),
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(200);
        LocalDate logged = due().isAfter(today()) ? today() : due();
        // The date already shows paid, so the form asks which bill date this is ("Which bill date
        // is this for?" near it, "Is this the {date} payment?" before it; ADR-0086 decision 14,
        // round 7) and sends the answer. Left unanswered, the payment would stay undecided and the
        // next date's Mark paid would ask too (BankRowPaysItsLoanIT, round 7).
        ApiResponse typed =
                s.household
                        .owner()
                        .post(
                                "/api/debts/" + s.debt + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"118.00\",\"billDueDate\":\"%s\"}"
                                        .formatted(logged, due()));
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        BigDecimal debtLogged = debtBalance(s);
        UUID spent = charge(s, "-118.00");

        JsonNode picker =
                JSON.readTree(
                        s.household
                                .owner()
                                .get(
                                        "/api/bills/"
                                                + s.bill
                                                + "/occurrences/"
                                                + due()
                                                + "/transaction-candidates")
                                .body());
        JsonNode offered =
                JSON.readTree(
                        s.household
                                .owner()
                                .get("/api/transactions/" + spent + "/plan-candidates")
                                .body());

        assertThat(picker.get("debtPrompt").asBoolean()).isTrue();
        assertThat(picker.at("/existingPayment/amount").asString()).isEqualTo("118.0000");
        assertThat(picker.at("/existingPayment/date").asString()).isEqualTo(logged.toString());
        boolean seen = false;
        for (JsonNode each : offered.get("bills")) {
            if (due().toString().equals(each.get("dueDate").asString())
                    && s.bill.toString().equals(each.get("billId").asString())) {
                seen = true;
                assertThat(each.get("debtPrompt").asBoolean()).isTrue();
                assertThat(each.at("/existingPayment/amount").asString()).isEqualTo("118.0000");
            }
        }
        assertThat(seen).isTrue();
        // The Mark paid sheets decide from the bill list, so it says so too.
        JsonNode bill =
                JSON.readTree(
                        s.household
                                .owner()
                                .get("/api/bills/" + s.bill + "?period=" + YearMonth.from(due()))
                                .body());
        JsonNode otherMonth =
                JSON.readTree(
                        s.household
                                .owner()
                                .get(
                                        "/api/bills/"
                                                + s.bill
                                                + "?period="
                                                + YearMonth.from(due()).plusMonths(1))
                                .body());
        assertThat(bill.at("/existingPayment/amount").asString()).isEqualTo("118.0000");
        assertThat(otherMonth.has("existingPayment")).isFalse();

        ApiResponse linked =
                s.household
                        .owner()
                        .post(
                                "/api/transactions/" + spent + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":false}"
                                        .formatted(s.bill, due()));

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(s)).isEqualByComparingTo(debtLogged);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DUE", "SKIPPED", "DELETE"})
    void a_payment_sent_with_the_bills_occurrence_id_is_the_occurrences_and_goes_on_un_pay(
            String how) {
        Setup s = setup();
        BigDecimal debtBefore = debtBalance(s);
        assertThat(markPaid(s.household.owner(), s, false).status()).isEqualTo(200);
        assertThat(logByHand(s, today(), "118.00", occurrenceId(s)).status()).isEqualTo(201);
        assertThat(debtBalance(s)).isLessThan(debtBefore);

        assertThat(unpay(s.household.owner(), s, how).status()).isIn(200, 204);

        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void a_payment_left_by_an_older_version_follows_the_transaction_the_next_mark_records(
            boolean alreadyRecorded) {
        Setup s = setup();
        BigDecimal debtBefore = debtBalance(s);
        BigDecimal accountBefore = accountBalance(s, s.checking);
        if (alreadyRecorded) {
            // An older check-in's "Mark paid from": recorded, and the payment names nothing.
            assertThat(markPaid(s.household.owner(), s, true).status()).isEqualTo(200);
            jdbc.update("UPDATE debt_payments SET plan_link_transaction_id = NULL");
        } else {
            // An older leftover: a payment answering a date that is not recorded as paid from.
            assertThat(markPaid(s.household.owner(), s, false).status()).isEqualTo(200);
            assertThat(unpay(s.household.owner(), s, "DUE").status()).isEqualTo(200);
            assertThat(logByHand(s, today(), "118.00", occurrenceId(s)).status()).isEqualTo(201);
            assertThat(markPaid(s.household.owner(), s, false).status()).isEqualTo(200);
            assertThat(paymentsNamingTheTransaction(s)).isEqualTo(1);
        }
        BigDecimal debtPaid = debtBalance(s);

        ApiResponse edited =
                s.household
                        .owner()
                        .put(
                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"actualAmount\":\"200.00\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(s.checking));

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(paymentsNamingTheTransaction(s)).isEqualTo(1);
        assertThat(debtBalance(s)).isLessThan(debtPaid);
        assertThat(accountBalance(s, s.checking))
                .isEqualByComparingTo(accountBefore.subtract(new BigDecimal("200.00")));

        ApiResponse deleted =
                s.household
                        .owner()
                        .delete("/api/transactions/" + edited.stringField("transactionId"));

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(204);
        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(s)).isEqualByComparingTo(debtBefore);
        assertThat(accountBalance(s, s.checking)).isEqualByComparingTo(accountBefore);
    }

    // ------------------------------------------------------------------ concurrent writers

    @Test
    void a_due_write_racing_the_first_paid_one_never_leaves_a_payment_without_its_money()
            throws Exception {
        Setup s = setup();
        BigDecimal accountBefore = accountBalance(s, s.checking);

        List<ApiResponse> answers =
                raceBehindTheBillLock(
                        s,
                        () -> markPaid(s.household.owner(), s, true),
                        () ->
                                s.household
                                        .owner()
                                        .put(
                                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                                "{\"status\":\"DUE\"}"));

        assertThat(answers.get(0).status()).as(answers.get(0).body()).isEqualTo(200);
        int second = answers.get(1).status();
        assertThat(second).as(answers.get(1).body()).isIn(200, 409);
        // Either the mark stands with its payment and its debit, or the second undid both.
        long payments = count("debt_payments");
        BigDecimal debit = accountBefore.subtract(accountBalance(s, s.checking));
        if (payments == 1) {
            assertThat(debit).isEqualByComparingTo("118.00");
            assertThat(paymentsNamingTheTransaction(s)).isEqualTo(1);
        } else {
            assertThat(payments).isZero();
            assertThat(debit).isEqualByComparingTo("0");
        }
    }

    @Test
    void a_paid_write_from_another_account_racing_the_first_one_stays_consistent()
            throws Exception {
        Setup s = setup();
        UUID savings = createAccount(s.household.owner(), "Savings", "2222");
        BigDecimal checkingBefore = accountBalance(s, s.checking);
        BigDecimal savingsBefore = accountBalance(s, savings);

        List<ApiResponse> answers =
                raceBehindTheBillLock(
                        s,
                        () -> markPaid(s.household.owner(), s, true),
                        () ->
                                s.household
                                        .owner()
                                        .put(
                                                "/api/bills/" + s.bill + "/occurrences/" + due(),
                                                "{\"status\":\"PAID\",\"actualAmount\":\"118.00\",\"paidFromAccountId\":\"%s\"}"
                                                        .formatted(savings)));

        assertThat(answers.get(0).status()).as(answers.get(0).body()).isIn(200, 409);
        assertThat(answers.get(1).status()).as(answers.get(1).body()).isIn(200, 409);
        assertThat(answers.stream().filter(a -> a.status() == 200)).isNotEmpty();
        BigDecimal checkingDebit = checkingBefore.subtract(accountBalance(s, s.checking));
        BigDecimal savingsDebit = savingsBefore.subtract(accountBalance(s, savings));
        // Exactly one account is debited, and the payment exists exactly when it was checking.
        assertThat(checkingDebit.add(savingsDebit)).isEqualByComparingTo("118.00");
        assertThat(count("debt_payments")).isEqualTo(checkingDebit.signum() > 0 ? 1 : 0);
        assertThat(count("transactions")).as("one ledger row for the one payment").isEqualTo(1);
    }

    /**
     * Runs {@code first} and then {@code second} so that both are waiting on the bill's row lock
     * (held here), in that order, and releases it: PostgreSQL grants a row lock to its waiters in
     * the order they queued, so the order is the one the test asks for rather than a lucky one.
     */
    private List<ApiResponse> raceBehindTheBillLock(
            Setup s, Callable<ApiResponse> first, Callable<ApiResponse> second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement lock =
                    holder.prepareStatement("SELECT id FROM bills WHERE id = ? FOR UPDATE")) {
                lock.setObject(1, s.bill);
                lock.executeQuery().close();
            }
            Future<ApiResponse> a = pool.submit(first);
            awaitWaiters(1);
            Future<ApiResponse> b = pool.submit(second);
            awaitWaiters(2);
            holder.commit();
            return List.of(a.get(60, TimeUnit.SECONDS), b.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private void awaitWaiters(int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            Long waiting =
                    jdbc.queryForObject(
                            "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                                    + " AND query ILIKE '%from bills%'",
                            Long.class);
            if (waiting != null && waiting >= expected) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("writers never queued on the bill lock");
    }

    // ------------------------------------------------------------------------------ helpers

    private ApiResponse logByHand(Setup s, LocalDate on, String amount, UUID occurrence) {
        String link = occurrence == null ? "" : ",\"billOccurrenceId\":\"" + occurrence + "\"";
        return s.household
                .owner()
                .post(
                        "/api/debts/" + s.debt + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"%s\"%s}".formatted(on, amount, link));
    }

    private UUID occurrenceId(Setup s) {
        return jdbc.queryForObject(
                "SELECT id FROM bill_occurrences WHERE bill_id = ?", UUID.class, s.bill);
    }

    private ApiResponse attach(Setup s, UUID spent) {
        return s.household
                .owner()
                .post(
                        "/api/transactions/" + spent + "/plan-link",
                        "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                .formatted(s.bill, due()));
    }

    /** {@code DUE} or {@code SKIPPED} by the occurrence PUT, or {@code DELETE} of it. */
    private ApiResponse unpay(ApiClient client, Setup s, String how) {
        String path = "/api/bills/" + s.bill + "/occurrences/" + due();
        return "DELETE".equals(how)
                ? client.delete(path)
                : client.put(path, "{\"status\":\"%s\"}".formatted(how));
    }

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
                "/api/bills/" + s.bill + "/occurrences/" + due(),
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
                                        .formatted(s.checking, today(), amount));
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

    private record Theirs(UUID bill, UUID account, UUID transaction) {}

    private UUID theirBill() {
        return theirs().bill;
    }

    /**
     * A bill, an account and a transaction in a second household, which the first must never reach.
     */
    private Theirs theirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID bill = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID transaction = UUID.randomUUID();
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
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Theirs',"
                                            + " 'CHECKING', 'GBP', 500.00)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount) VALUES (?, ?, ?, ?, -118.00)",
                                    transaction,
                                    household,
                                    account,
                                    today());
                        });
        return new Theirs(bill, account, transaction);
    }
}
