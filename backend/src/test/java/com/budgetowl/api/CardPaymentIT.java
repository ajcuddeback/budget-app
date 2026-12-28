package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
 * Pay a card (docs/features/money-flow.md, "Pay a card"; ADR-0058): one to five cards at once, and
 * what a payment does besides moving money — a payment on the manually tracked debt linked to the
 * card, the bill that pays the debt marked paid — and what undo takes back.
 *
 * <p>The cases are the ones that would leave the transfer, the plan and the bill disagreeing: a
 * card half paid, a debt payment left behind by an undo, a hand-set status overwritten, an item
 * paid twice by two lump sums racing, a payment changed on the debt's side alone.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"DebtService#addCard"},
        writers = {com.budgetowl.debt.service.DebtService.class})
class CardPaymentIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ----------------------------------------------------------------------------- one card

    @Test
    void one_card_is_paid_oldest_items_first_with_no_group() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID older = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        UUID newer = createTransaction(household.owner(), card, "2026-08-03", "-30.00", null);

        ApiResponse paid = payCards(household.owner(), checking, today().toString(), card, "50.00");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode body = JSON.readTree(paid.body());
        assertThat(body.get("groupId").isNull()).isTrue();
        assertThat(body.get("total").asString()).isEqualTo("50.0000");
        assertThat(body.get("currency").asString()).isEqualTo("GBP");
        JsonNode one = body.get("payments").get(0);
        assertThat(one.get("accountId").asString()).isEqualTo(card.toString());
        assertThat(one.get("amount").asString()).isEqualTo("50.0000");
        assertThat(one.get("debtPaymentId").isNull()).isTrue();
        assertThat(one.get("debtNotUpdated").isNull()).isTrue();
        assertThat(one.get("billPaid").isNull()).isTrue();
        assertThat(paid.header("Location").orElse("")).contains("/api/transfers/");

        assertThat(transaction(household.owner(), older).get("cardItem").get("paid").asBoolean())
                .as("the oldest item is paid in full")
                .isTrue();
        assertThat(transaction(household.owner(), newer).get("cardItem").get("owed").asString())
                .as("what is left over pays part of the next")
                .isEqualTo("20.0000");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("450.0000");
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("-20.0000");
        assertThat(count("card_payment_groups")).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions"
                                        + " WHERE card_payment_group_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    // ---------------------------------------------------------------------------- lump sums

    @Test
    void a_lump_sum_of_two_cards_is_two_transfers_and_one_group() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "0.00");
        UUID visa = card(household.owner(), "Visa", "0.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID amexItem = createTransaction(household.owner(), amex, "2026-08-01", "-40.00", null);
        UUID visaItem = createTransaction(household.owner(), visa, "2026-08-02", "-25.00", null);

        ApiResponse paid =
                payCards(
                        household.owner(),
                        checking,
                        today().toString(),
                        amex,
                        "40.00",
                        visa,
                        "30.00");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode body = JSON.readTree(paid.body());
        String groupId = body.get("groupId").asString();
        assertThat(groupId).isNotBlank();
        assertThat(body.get("total").asString()).isEqualTo("70.0000");
        assertThat(body.get("payments")).hasSize(2);
        assertThat(body.get("payments").get(0).get("accountId").asString())
                .as("in the order asked")
                .isEqualTo(amex.toString());
        assertThat(body.get("payments").get(1).get("amount").asString()).isEqualTo("30.0000");

        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("430.0000");
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("0.0000");
        assertThat(accountBalance(household.owner(), visa))
                .as("30.00 paid on a 25.00 item: the rest is simply paid into the card")
                .isEqualByComparingTo("5.0000");
        assertThat(transaction(household.owner(), amexItem).get("cardItem").get("paid").asBoolean())
                .isTrue();
        assertThat(transaction(household.owner(), visaItem).get("cardItem").get("paid").asBoolean())
                .as("each card's amount pays its own items")
                .isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(DISTINCT transfer_group_id) FROM transactions"
                                        + " WHERE card_payment_group_id = ?::uuid",
                                Long.class,
                                groupId))
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions"
                                        + " WHERE card_payment_group_id = ?::uuid",
                                Long.class,
                                groupId))
                .as("both legs of both transfers")
                .isEqualTo(4L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT total FROM card_payment_groups WHERE id = ?::uuid",
                                BigDecimal.class,
                                groupId))
                .isEqualByComparingTo("70.00");
        assertThat(card(household.owner(), amex).get("payments").get(0).get("groupId").asString())
                .isEqualTo(groupId);
    }

    @Test
    void a_card_that_cannot_be_paid_leaves_every_card_unpaid() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID euros = account(household.owner(), "Euro card", "CREDIT_CARD", "EUR", "-50.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");

        ApiResponse refused =
                payCards(
                        household.owner(),
                        checking,
                        today().toString(),
                        amex,
                        "40.00",
                        euros,
                        "10.00");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("reason")).isEqualTo("currency-mismatch");
        assertNothingWritten(household, checking, amex);
    }

    @Test
    void an_archived_card_refuses_the_whole_payment() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID old = card(household.owner(), "Old card", "-10.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        assertThat(household.owner().post("/api/accounts/" + old + "/archive", null).status())
                .isEqualTo(200);

        ApiResponse refused =
                payCards(
                        household.owner(),
                        checking,
                        today().toString(),
                        amex,
                        "40.00",
                        old,
                        "10.00");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("account-archived");
        assertNothingWritten(household, checking, amex);
    }

    @Test
    void a_failure_after_writing_has_begun_rolls_every_card_back() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID visa = card(household.owner(), "Visa", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        // The second card's payment cannot be recorded: a trigger refuses its leg, after the
        // first card's transfer, the group and the allocation were written in the same transaction.
        jdbc.execute(
                """
                CREATE FUNCTION test_refuse_visa() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.account_id = '%s'::uuid AND NEW.amount > 0 THEN
                        RAISE EXCEPTION 'refused for the test';
                    END IF;
                    RETURN NEW;
                END;
                $$
                """
                        .formatted(visa));
        jdbc.execute(
                "CREATE TRIGGER trg_test_refuse_visa BEFORE INSERT ON transactions"
                        + " FOR EACH ROW EXECUTE FUNCTION test_refuse_visa()");
        try {
            ApiResponse failed =
                    payCards(
                            household.owner(),
                            checking,
                            today().toString(),
                            amex,
                            "40.00",
                            visa,
                            "10.00");

            assertThat(failed.status()).isGreaterThanOrEqualTo(400);
            assertNothingWritten(household, checking, amex);
        } finally {
            jdbc.execute("DROP TRIGGER trg_test_refuse_visa ON transactions");
            jdbc.execute("DROP FUNCTION test_refuse_visa()");
        }
    }

    @Test
    void more_than_five_cards_none_and_a_repeated_card_are_refused() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        List<UUID> six = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            six.add(card(household.owner(), "Card " + i, "-10.00"));
        }
        List<Object> asked = new ArrayList<>();
        for (UUID each : six) {
            asked.add(each);
            asked.add("1.00");
        }

        ApiResponse tooMany =
                payCards(household.owner(), checking, today().toString(), asked.toArray());
        ApiResponse none = payCards(household.owner(), checking, today().toString());
        ApiResponse repeated =
                payCards(
                        household.owner(),
                        checking,
                        today().toString(),
                        six.get(0),
                        "1.00",
                        six.get(0),
                        "2.00");
        List<Object> five = asked.subList(0, 10);
        ApiResponse five_ =
                payCards(household.owner(), checking, today().toString(), five.toArray());

        assertThat(tooMany.status()).as(tooMany.body()).isEqualTo(400);
        assertThat(tooMany.stringField("code")).isEqualTo("validation-failed");
        assertThat(none.status()).isEqualTo(400);
        assertThat(repeated.status()).isEqualTo(400);
        assertThat(repeated.stringField("reason")).isEqualTo("duplicate-card");
        assertThat(five_.status()).as("five is the most, and allowed").isEqualTo(201);
        assertThat(count("card_payment_groups")).isEqualTo(1L);
    }

    @Test
    void a_non_card_a_card_as_the_source_and_the_same_account_are_refused() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID visa = card(household.owner(), "Visa", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID savings = account(household.owner(), "Savings", "SAVINGS", "GBP", "500.00");

        ApiResponse notACard =
                payCards(household.owner(), checking, today().toString(), savings, "5.00");
        ApiResponse cardSource =
                payCards(household.owner(), visa, today().toString(), amex, "5.00");
        ApiResponse itself = payCards(household.owner(), amex, today().toString(), amex, "5.00");

        assertThat(notACard.status()).isEqualTo(400);
        assertThat(notACard.stringField("reason")).isEqualTo("not-a-card");
        assertThat(cardSource.status()).isEqualTo(400);
        assertThat(cardSource.stringField("reason")).isEqualTo("source-is-card");
        assertThat(itself.status()).isEqualTo(400);
        assertThat(itself.stringField("reason")).isEqualTo("same-account");
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isZero();
    }

    @Test
    void an_amount_that_is_not_a_positive_decimal_is_refused() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");

        assertThat(payCards(household.owner(), checking, today().toString(), amex, "-5").status())
                .isEqualTo(400);
        assertThat(payCards(household.owner(), checking, today().toString(), amex, "0").status())
                .isEqualTo(400);
        assertThat(payCards(household.owner(), checking, today().toString(), amex, "1e3").status())
                .isEqualTo(400);
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isZero();
    }

    // ------------------------------------------------------------------------- the debt

    @Test
    void a_manually_tracked_debt_linked_to_the_card_gets_the_payment_with_its_interest() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", null);

        ApiResponse paid =
                payCards(household.owner(), checking, today().toString(), amex, "200.00");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode one = JSON.readTree(paid.body()).get("payments").get(0);
        assertThat(one.get("debtNotUpdated").isNull()).isTrue();
        String debtPaymentId = one.get("debtPaymentId").asString();
        assertThat(debtPaymentId).isNotBlank();

        JsonNode payment = debtPayments(household.owner(), debt).get("content").get(0);
        assertThat(payment.get("id").asString()).isEqualTo(debtPaymentId);
        assertThat(payment.get("amount").asString()).isEqualTo("200.0000");
        assertThat(payment.get("paidDate").asString()).isEqualTo(today().toString());
        // 1000 x 20 / 1200 = 16.67 interest the month's first payment carries; the rest is
        // principal.
        assertThat(payment.get("interest").asString()).isEqualTo("16.6700");
        assertThat(payment.get("principal").asString()).isEqualTo("183.3300");
        assertThat(payment.get("provenance").asString()).isEqualTo("USER_LOGGED");
        assertThat(payment.get("paidFromAccountId").asString()).isEqualTo(checking.toString());
        assertThat(payment.get("fromCardPayment").get("transferGroupId").asString())
                .isEqualTo(one.get("transferGroupId").asString());
        assertThat(payment.get("fromCardPayment").get("fromAccountName").asString())
                .isEqualTo("Checking");
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("816.6700");
    }

    @Test
    void a_card_in_the_plan_counts_its_own_ledger_and_gets_no_debt_payment() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        String ledgerDebt =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + amex + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}")
                        .stringField("id");

        ApiResponse paid =
                payCards(household.owner(), checking, today().toString(), amex, "200.00");

        assertThat(paid.status()).isEqualTo(201);
        JsonNode one = JSON.readTree(paid.body()).get("payments").get(0);
        assertThat(one.get("debtPaymentId").isNull()).isTrue();
        assertThat(one.get("debtNotUpdated").isNull()).isTrue();
        assertThat(count("debt_payments")).isZero();
        assertThat(household.owner().get("/api/debts/" + ledgerDebt).stringField("balance"))
                .as("what the card owes now")
                .isEqualTo("800.0000");
    }

    @Test
    void a_debt_that_refuses_the_payment_leaves_the_card_payment_recorded_and_says_why() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", null);
        String future = today().plusDays(10).toString();

        ApiResponse paid = payCards(household.owner(), checking, future, amex, "200.00");

        assertThat(paid.status()).as("the card payment still records").isEqualTo(201);
        JsonNode one = JSON.readTree(paid.body()).get("payments").get(0);
        assertThat(one.get("debtPaymentId").isNull()).isTrue();
        assertThat(one.get("debtNotUpdated").asString()).isEqualTo("invalid-date");
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("-800.0000");
        assertThat(count("debt_payments")).isZero();
        assertThat(debtPayments(household.owner(), debt).get("content")).isEmpty();
    }

    @Test
    void a_paid_off_or_archived_debt_is_not_a_candidate_and_is_not_an_error() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "100.00", "25.00", null);
        assertThat(household.owner().post("/api/debts/" + debt + "/archive", null).status())
                .isEqualTo(200);

        ApiResponse paid = payCards(household.owner(), checking, today().toString(), amex, "50.00");

        JsonNode one = JSON.readTree(paid.body()).get("payments").get(0);
        assertThat(paid.status()).isEqualTo(201);
        assertThat(one.get("debtPaymentId").isNull()).isTrue();
        assertThat(one.get("debtNotUpdated").isNull()).isTrue();
        assertThat(count("debt_payments")).isZero();
    }

    @Test
    void pay_from_runs_the_same_effects_and_says_so_in_its_response() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);

        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + amex + "/card-payments",
                                """
                                {"fromAccountId":"%s","amount":"150.00","date":"%s","itemIds":[]}
                                """
                                        .formatted(checking, today()));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode body = JSON.readTree(paid.body());
        assertThat(body.get("debtPaymentId").asString()).isNotBlank();
        assertThat(body.get("debtNotUpdated").isNull()).isTrue();
        assertThat(body.get("billPaid").get("billId").asString()).isEqualTo(bill.toString());
        assertThat(body.get("billPaid").get("name").asString()).isEqualTo("Amex payment");
        assertThat(debtPayments(household.owner(), debt).get("content")).hasSize(1);
        assertThat(occurrence(household.owner(), bill).get("statusSource").asString())
                .isEqualTo("AUTO_MATCHED");
    }

    // ------------------------------------------------------------------------- the bill

    @Test
    void the_bill_that_pays_the_debt_is_marked_paid_as_an_auto_match() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);

        ApiResponse paid =
                payCards(household.owner(), checking, today().toString(), amex, "150.00");

        JsonNode one = JSON.readTree(paid.body()).get("payments").get(0);
        assertThat(one.get("billPaid").get("billId").asString()).isEqualTo(bill.toString());
        JsonNode occurrence = occurrence(household.owner(), bill);
        assertThat(occurrence.get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("AUTO_MATCHED");
        assertThat(occurrence.get("actualAmount").asString()).isEqualTo("150.0000");
        assertThat(occurrence.get("paidDate").asString()).isEqualTo(today().toString());
        assertThat(occurrence.get("paidByCardPayment").get("transferGroupId").asString())
                .isEqualTo(one.get("transferGroupId").asString());
        assertThat(occurrence.get("paidByCardPayment").get("date").asString())
                .isEqualTo(today().toString());
        assertThat(count("transactions WHERE amount < 0 AND transfer_group_id IS NULL"))
                .as("marking the bill wrote no spending")
                .isZero();
    }

    @Test
    void a_card_in_the_plan_may_link_a_bill_and_a_payment_into_it_marks_it_paid() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        String ledgerDebt =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + amex + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}")
                        .stringField("id");

        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Amex payment","expectedAmount":"100.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":15},
                                 "paysOffDebt":{"debtId":"%s"}}
                                """
                                        .formatted(ledgerDebt));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        UUID bill = UUID.fromString(linked.stringField("id"));
        ApiResponse paid =
                payCards(household.owner(), checking, today().toString(), amex, "100.00");

        assertThat(paid.status()).isEqualTo(201);
        assertThat(JSON.readTree(paid.body()).get("payments").get(0).get("billPaid").isNull())
                .isFalse();
        assertThat(occurrence(household.owner(), bill).get("status").asString()).isEqualTo("PAID");
        assertThat(count("debt_payments")).as("a ledger debt gets no payment row").isZero();
    }

    @Test
    void the_other_refusals_of_a_card_in_the_plan_stand() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID other = account(household.owner(), "Savings", "SAVINGS", "GBP", "0.00");
        String ledgerDebt =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + amex + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}")
                        .stringField("id");

        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + ledgerDebt + "/payments",
                                "{\"amount\":\"50.00\",\"paidDate\":\"" + today() + "\"}");
        ApiResponse moved =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + ledgerDebt,
                                "{\"accountId\":\"" + other + "\",\"version\":0}");

        assertThat(logged.status()).isEqualTo(409);
        assertThat(logged.stringField("code")).isEqualTo("debt-balance-from-account");
        assertThat(moved.status()).as(moved.body()).isEqualTo(409);
        assertThat(moved.stringField("code")).isEqualTo("debt-balance-from-account");
    }

    @Test
    void a_bill_marked_paid_by_hand_is_never_overwritten() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        String due = today().withDayOfMonth(15).toString();
        assertThat(
                        household
                                .owner()
                                .put(
                                        "/api/bills/" + bill + "/occurrences/" + due,
                                        "{\"status\":\"PAID\",\"actualAmount\":\"99.00\"}")
                                .status())
                .isEqualTo(200);

        ApiResponse paid =
                payCards(household.owner(), checking, today().toString(), amex, "150.00");

        assertThat(JSON.readTree(paid.body()).get("payments").get(0).get("billPaid").isNull())
                .isTrue();
        JsonNode occurrence = occurrence(household.owner(), bill);
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
        assertThat(occurrence.get("actualAmount").asString()).isEqualTo("99.0000");
        assertThat(occurrence.get("paidByCardPayment").isNull()).isTrue();
    }

    @Test
    void a_skipped_occurrence_is_left_skipped() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        household
                .owner()
                .put(
                        "/api/bills/" + bill + "/occurrences/" + today().withDayOfMonth(15),
                        "{\"status\":\"SKIPPED\"}");

        payCards(household.owner(), checking, today().toString(), amex, "150.00");

        assertThat(occurrence(household.owner(), bill).get("status").asString())
                .isEqualTo("SKIPPED");
    }

    // ------------------------------------------------------------------------------- undo

    @Test
    void undo_takes_back_the_debt_payment_and_the_bill_and_returns_the_items() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID item = createTransaction(household.owner(), amex, "2026-08-01", "-40.00", null);
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        ApiResponse paid =
                payCards(household.owner(), checking, today().toString(), amex, "150.00");
        String transfer =
                JSON.readTree(paid.body()).get("payments").get(0).get("transferGroupId").asString();
        assertThat(count("debt_payments")).isEqualTo(1L);

        ApiResponse undone = household.owner().delete("/api/transfers/" + transfer);

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(count("debt_payments")).isZero();
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo("1000.0000");
        JsonNode occurrence = occurrence(household.owner(), bill);
        assertThat(occurrence.get("status").asString()).isEqualTo("DUE");
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
        assertThat(occurrence.get("paidByCardPayment").isNull()).isTrue();
        assertThat(transaction(household.owner(), item).get("cardItem").get("paid").asBoolean())
                .isFalse();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("500.0000");
    }

    @Test
    void undo_reopens_a_debt_the_payment_had_paid_off() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "100.00", "25.00", null);
        JsonNode paid =
                JSON.readTree(
                        payCards(household.owner(), checking, today().toString(), amex, "120.00")
                                .body());
        assertThat(household.owner().get("/api/debts/" + debt).stringField("paidOffAt"))
                .as("paid off by the payment")
                .isNotNull();

        household
                .owner()
                .delete(
                        "/api/transfers/"
                                + paid.get("payments").get(0).get("transferGroupId").asString());

        assertThat(household.owner().get("/api/debts/" + debt).body())
                .contains("\"paidOffAt\":null");
    }

    @Test
    void undo_leaves_a_status_set_by_hand_after_the_auto_match_alone() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        String transfer =
                JSON.readTree(
                                payCards(
                                                household.owner(),
                                                checking,
                                                today().toString(),
                                                amex,
                                                "150.00")
                                        .body())
                        .get("payments")
                        .get(0)
                        .get("transferGroupId")
                        .asString();
        // Somebody corrects what was paid: it is theirs now.
        household
                .owner()
                .put(
                        "/api/bills/" + bill + "/occurrences/" + today().withDayOfMonth(15),
                        "{\"status\":\"PAID\",\"actualAmount\":\"148.00\"}");

        household.owner().delete("/api/transfers/" + transfer);

        JsonNode occurrence = occurrence(household.owner(), bill);
        assertThat(occurrence.get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence.get("actualAmount").asString()).isEqualTo("148.0000");
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
    }

    @Test
    void undoing_one_card_of_a_lump_sum_shrinks_the_group_and_the_last_removes_it() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID visa = card(household.owner(), "Visa", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        JsonNode paid =
                JSON.readTree(
                        payCards(
                                        household.owner(),
                                        checking,
                                        today().toString(),
                                        amex,
                                        "40.00",
                                        visa,
                                        "30.00")
                                .body());
        String group = paid.get("groupId").asString();
        String first = paid.get("payments").get(0).get("transferGroupId").asString();
        String second = paid.get("payments").get(1).get("transferGroupId").asString();

        assertThat(household.owner().delete("/api/transfers/" + first).status()).isEqualTo(204);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT total FROM card_payment_groups WHERE id = ?::uuid",
                                BigDecimal.class,
                                group))
                .isEqualByComparingTo("30.00");
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("-100.0000");
        assertThat(accountBalance(household.owner(), visa)).isEqualByComparingTo("-70.0000");

        assertThat(household.owner().delete("/api/transfers/" + second).status()).isEqualTo(204);
        assertThat(count("card_payment_groups")).isZero();
        assertThat(accountBalance(household.owner(), visa)).isEqualByComparingTo("-100.0000");
    }

    @Test
    void undoing_every_card_of_a_lump_sum_returns_the_source_account_to_its_balance() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID visa = card(household.owner(), "Visa", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        JsonNode paid =
                JSON.readTree(
                        payCards(
                                        household.owner(),
                                        checking,
                                        today().toString(),
                                        amex,
                                        "40.00",
                                        visa,
                                        "30.00")
                                .body());
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("430.00");

        for (JsonNode payment : paid.get("payments")) {
            household.owner().delete("/api/transfers/" + payment.get("transferGroupId").asString());
        }

        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("500.00");
    }

    @Test
    void splitting_a_card_payment_back_into_two_rows_takes_back_what_it_did() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        String transfer =
                JSON.readTree(
                                payCards(
                                                household.owner(),
                                                checking,
                                                today().toString(),
                                                amex,
                                                "150.00")
                                        .body())
                        .get("payments")
                        .get(0)
                        .get("transferGroupId")
                        .asString();
        long version = household.owner().get("/api/transfers/" + transfer).numberField("version");

        ApiResponse split =
                household
                        .owner()
                        .post(
                                "/api/transfers/" + transfer + "/split",
                                "{\"version\":" + version + "}");

        assertThat(split.status()).as(split.body()).isEqualTo(200);
        assertThat(count("debt_payments")).isZero();
        assertThat(occurrence(household.owner(), bill).get("status").asString()).isEqualTo("DUE");
    }

    // ------------------------------------------------------- a debt payment made by a card payment

    @Test
    void a_debt_payment_a_card_payment_logged_is_changed_only_by_undoing_the_card_payment() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", null);
        payCards(household.owner(), checking, today().toString(), amex, "200.00");
        JsonNode payment = debtPayments(household.owner(), debt).get("content").get(0);
        String id = payment.get("id").asString();
        long version = payment.get("version").asLong();

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt + "/payments/" + id,
                                "{\"amount\":\"150.00\",\"version\":" + version + "}");
        ApiResponse deleted = household.owner().delete("/api/debts/" + debt + "/payments/" + id);

        assertThat(edited.status()).isEqualTo(409);
        assertThat(edited.stringField("code")).isEqualTo("debt-payment-from-card");
        assertThat(deleted.status()).isEqualTo(409);
        assertThat(deleted.stringField("code")).isEqualTo("debt-payment-from-card");
        assertThat(count("debt_payments")).isEqualTo(1L);
    }

    @Test
    void a_payment_logged_by_hand_has_no_card_payment_on_it_and_stays_editable() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID debt = manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", null);
        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                "{\"amount\":\"50.00\",\"paidDate\":\"" + today() + "\"}");

        assertThat(logged.status()).isEqualTo(201);
        assertThat(JSON.readTree(logged.body()).get("fromCardPayment").isNull()).isTrue();
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/debts/"
                                                + debt
                                                + "/payments/"
                                                + logged.stringField("id"),
                                        "{\"amount\":\"60.00\",\"version\":%d}"
                                                .formatted(logged.numberField("version")))
                                .status())
                .isEqualTo(200);
    }

    // ------------------------------------------------------------------------- the card page

    @Test
    void the_card_page_gives_what_was_paid_this_and_last_month_the_minimum_and_the_next_due_date() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "900.00");
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/accounts/" + amex,
                                        "{\"dueDay\":%d,\"version\":%d}"
                                                .formatted(
                                                        today().getDayOfMonth(),
                                                        household
                                                                .owner()
                                                                .get("/api/accounts/" + amex)
                                                                .numberField("version")))
                                .status())
                .isEqualTo(200);
        household
                .owner()
                .post(
                        "/api/accounts/" + amex + "/debt",
                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");
        LocalDate lastMonth = today().minusMonths(1).withDayOfMonth(10);
        payCards(household.owner(), checking, lastMonth.toString(), amex, "100.00");
        payCards(household.owner(), checking, today().toString(), amex, "60.00");
        payCards(household.owner(), checking, today().toString(), amex, "15.50");

        JsonNode page = card(household.owner(), amex);

        assertThat(page.get("paidThisMonth").asString()).isEqualTo("75.5000");
        assertThat(page.get("paidLastMonth").asString()).isEqualTo("100.0000");
        assertThat(page.get("minimumPayment").asString()).isEqualTo("35.0000");
        assertThat(page.get("nextDueDate").asString()).isEqualTo(today().toString());
    }

    @Test
    void a_card_with_no_due_day_and_no_debt_has_no_next_due_date_and_no_minimum() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");

        JsonNode page = card(household.owner(), amex);

        assertThat(page.get("nextDueDate").isNull()).isTrue();
        assertThat(page.get("minimumPayment").isNull()).isTrue();
        assertThat(page.get("paidThisMonth").asString()).isEqualTo("0.0000");
        assertThat(page.get("paidLastMonth").asString()).isEqualTo("0.0000");
    }

    // --------------------------------------------------------------------------- isolation

    @Test
    void another_households_card_source_or_payment_is_not_found_and_nothing_is_written() {
        Household household = seedHousehold();
        UUID mine = card(household.owner(), "Amex", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID theirCard = seedASecondHousehold("CREDIT_CARD");
        UUID theirChecking = seedAnAccountInTheSecondHousehold("CHECKING");

        ApiResponse foreignCard =
                payCards(household.owner(), checking, today().toString(), theirCard, "5.00");
        ApiResponse foreignAmongMine =
                payCards(
                        household.owner(),
                        checking,
                        today().toString(),
                        mine,
                        "5.00",
                        theirCard,
                        "5.00");
        ApiResponse foreignSource =
                payCards(household.owner(), theirChecking, today().toString(), mine, "5.00");
        ApiResponse foreignOnPayFrom =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + theirCard + "/card-payments",
                                "{\"fromAccountId\":\"%s\",\"amount\":\"5.00\",\"date\":\"%s\"}"
                                        .formatted(checking, today()));
        ApiResponse foreignSourceOnPayFrom =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + mine + "/card-payments",
                                "{\"fromAccountId\":\"%s\",\"amount\":\"5.00\",\"date\":\"%s\"}"
                                        .formatted(theirChecking, today()));
        ApiResponse unknown =
                payCards(
                        household.owner(), checking, today().toString(), UUID.randomUUID(), "5.00");

        assertThat(foreignCard.status()).isEqualTo(404);
        assertThat(foreignAmongMine.status()).isEqualTo(404);
        assertThat(foreignSource.status()).isEqualTo(404);
        assertThat(foreignOnPayFrom.status()).isEqualTo(404);
        assertThat(foreignSourceOnPayFrom.status()).isEqualTo(404);
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(foreignCard.stringField("code"))
                .as("a foreign card is indistinguishable from one that never existed")
                .isEqualTo(unknown.stringField("code"));
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isZero();
        assertThat(count("card_payment_groups")).isZero();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("500.0000");
    }

    @Test
    void another_households_debt_payment_and_transfer_are_not_found() {
        Household household = seedHousehold();
        UUID mine = card(household.owner(), "Amex", "-100.00");
        UUID debt = manualDebt(household.owner(), "Amex debt", mine, "100.00", "25.00", null);
        UUID theirCard = seedASecondHousehold("CREDIT_CARD");
        UUID theirTransfer = UUID.randomUUID();

        assertThat(
                        household
                                .owner()
                                .delete("/api/debts/" + debt + "/payments/" + UUID.randomUUID())
                                .status())
                .isEqualTo(404);
        assertThat(household.owner().delete("/api/transfers/" + theirTransfer).status())
                .isEqualTo(404);
        assertThat(household.owner().get("/api/accounts/" + theirCard + "/card").status())
                .isEqualTo(404);
    }

    // --------------------------------------------------------------- roles, CSRF, transports

    @Test
    void a_viewer_is_refused_every_write_and_nothing_is_written() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        JsonNode paid =
                JSON.readTree(
                        payCards(household.owner(), checking, today().toString(), amex, "10.00")
                                .body());
        String transfer = paid.get("payments").get(0).get("transferGroupId").asString();

        ApiResponse lump = payCards(household.viewer(), checking, today().toString(), amex, "5.00");
        ApiResponse undo = household.viewer().delete("/api/transfers/" + transfer);

        assertThat(lump.status()).isEqualTo(403);
        assertThat(undo.status()).isEqualTo(403);
        assertThat(household.viewer().get("/api/accounts/" + amex + "/card").status())
                .isEqualTo(200);
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isEqualTo(2L);
    }

    @Test
    void the_phone_pays_cards_and_is_refused_as_a_viewer_exactly_as_the_web_is() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID visa = card(household.owner(), "Visa", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Phone");

        ApiResponse refused =
                payCards(viewerPhone, checking, today().toString(), amex, "5.00", visa, "5.00");
        ApiResponse paid =
                payCards(phone, checking, today().toString(), amex, "5.00", visa, "5.00");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        String first =
                JSON.readTree(paid.body()).get("payments").get(0).get("transferGroupId").asString();
        assertThat(viewerPhone.delete("/api/transfers/" + first).status()).isEqualTo(403);
        assertThat(phone.delete("/api/transfers/" + first).status()).isEqualTo(204);
        assertThat(count("card_payment_groups")).isEqualTo(1L);
    }

    @Test
    void paying_cards_needs_a_signed_in_caller_and_a_csrf_token_on_the_session() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        String body =
                """
                {"fromAccountId":"%s","date":"%s","cards":[{"accountId":"%s","amount":"1.00"}]}
                """
                        .formatted(checking, today(), amex);

        assertThat(browser().post("/api/card-payments", body).status()).isEqualTo(401);
        assertThat(
                        signIn(OWNER_EMAIL, OWNER_SECRET)
                                .withoutCsrfToken()
                                .post("/api/card-payments", body)
                                .status())
                .isEqualTo(403);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("500.0000");
    }

    // ------------------------------------------------------------------------- concurrency

    /**
     * Two lump sums over the same two cards, asked in opposite orders, at the same moment. The
     * cards are locked in id order whatever the order asked, so they queue rather than deadlock,
     * and the second finds the first's items already paid: nothing is paid twice.
     */
    @Test
    void two_lump_sums_sharing_cards_neither_deadlock_nor_pay_an_item_twice() throws Exception {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "0.00");
        UUID visa = card(household.owner(), "Visa", "0.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "1000.00");
        UUID amexItem = createTransaction(household.owner(), amex, "2026-08-01", "-40.00", null);
        UUID visaItem = createTransaction(household.owner(), visa, "2026-08-02", "-25.00", null);
        manualDebt(household.owner(), "Amex debt", amex, "500.00", "25.00", null);
        manualDebt(household.owner(), "Visa debt", visa, "500.00", "25.00", null);

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<ApiResponse> answers = new ArrayList<>();
        try {
            Future<ApiResponse> first =
                    pool.submit(
                            () -> {
                                go.await();
                                return payCards(
                                        household.owner(),
                                        checking,
                                        today().toString(),
                                        amex,
                                        "40.00",
                                        visa,
                                        "25.00");
                            });
            Future<ApiResponse> second =
                    pool.submit(
                            () -> {
                                go.await();
                                return payCards(
                                        household.member(),
                                        checking,
                                        today().toString(),
                                        visa,
                                        "25.00",
                                        amex,
                                        "40.00");
                            });
            go.countDown();
            answers.add(first.get(60, TimeUnit.SECONDS));
            answers.add(second.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertThat(answers).extracting(ApiResponse::status).containsExactly(201, 201);
        assertThat(stillOwed(amexItem))
                .as("never paid more than it was")
                .isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(stillOwed(visaItem)).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM card_item_payments", BigDecimal.class))
                .as("the items were paid once between the two")
                .isEqualByComparingTo("65.00");
        assertThat(count("card_payment_groups")).isEqualTo(2L);
        assertThat(count("debt_payments")).as("each card's debt, once per payment").isEqualTo(4L);
    }

    /**
     * An undo and a payment of the same card at once queue behind the card's lock, in the order
     * cards, debts, bills, and neither deadlocks with the other.
     */
    @Test
    void an_undo_and_a_payment_of_the_same_card_at_once_both_complete() throws Exception {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "1000.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        String transfer =
                JSON.readTree(
                                payCards(
                                                household.owner(),
                                                checking,
                                                today().toString(),
                                                amex,
                                                "100.00")
                                        .body())
                        .get("payments")
                        .get(0)
                        .get("transferGroupId")
                        .asString();

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        ApiResponse undone;
        ApiResponse paid;
        try {
            Future<ApiResponse> undoing =
                    pool.submit(
                            () -> {
                                go.await();
                                return household.owner().delete("/api/transfers/" + transfer);
                            });
            Future<ApiResponse> paying =
                    pool.submit(
                            () -> {
                                go.await();
                                return payCards(
                                        household.member(),
                                        checking,
                                        today().toString(),
                                        amex,
                                        "50.00");
                            });
            go.countDown();
            undone = undoing.get(60, TimeUnit.SECONDS);
            paid = paying.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(count("debt_payments")).as("only the second payment's").isEqualTo(1L);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("950.0000");
    }

    // ------------------------------------------------------------------------- the database

    @Test
    void the_database_takes_back_the_effects_when_a_transfer_goes_by_any_other_path() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID bill = bill(household.owner(), "Amex payment", "100.00", 15);
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", bill);
        String transfer =
                JSON.readTree(
                                payCards(
                                                household.owner(),
                                                checking,
                                                today().toString(),
                                                amex,
                                                "150.00")
                                        .body())
                        .get("payments")
                        .get(0)
                        .get("transferGroupId")
                        .asString();

        jdbc.update("DELETE FROM transactions WHERE transfer_group_id = ?::uuid", transfer);

        assertThat(count("debt_payments")).isZero();
        assertThat(occurrence(household.owner(), bill).get("status").asString()).isEqualTo("DUE");
    }

    @Test
    void the_database_refuses_a_group_on_a_row_that_is_not_a_transfer_leg() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-100.00");
        UUID spend = createTransaction(household.owner(), amex, "2026-08-01", "-5.00", null);
        UUID group = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO card_payment_groups (id, household_id, from_account_id, date, total,"
                        + " currency) SELECT ?, household_id, NULL, DATE '2026-08-01', 5, 'GBP'"
                        + " FROM transactions WHERE id = ?",
                group,
                spend);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE transactions SET card_payment_group_id = ?"
                                                + " WHERE id = ?",
                                        group,
                                        spend))
                .hasMessageContaining("ck_transactions_card_payment_group_is_transfer");
    }

    // ------------------------------------------------------------------ review fixes (#66)

    @Test
    void a_card_payment_that_logged_a_debt_payment_cannot_change_its_amount_or_date() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        manualDebt(household.owner(), "Amex debt", amex, "1000.00", "25.00", null);
        String transfer =
                JSON.readTree(
                                payCards(
                                                household.owner(),
                                                checking,
                                                today().toString(),
                                                amex,
                                                "150.00")
                                        .body())
                        .get("payments")
                        .get(0)
                        .get("transferGroupId")
                        .asString();
        long version = household.owner().get("/api/transfers/" + transfer).numberField("version");

        ApiResponse amount =
                household
                        .owner()
                        .patch(
                                "/api/transfers/" + transfer,
                                "{\"amount\":\"120.00\",\"version\":" + version + "}");
        ApiResponse date =
                household
                        .owner()
                        .patch(
                                "/api/transfers/" + transfer,
                                "{\"date\":\""
                                        + today().minusDays(1)
                                        + "\",\"version\":"
                                        + version
                                        + "}");
        ApiResponse note =
                household
                        .owner()
                        .patch(
                                "/api/transfers/" + transfer,
                                "{\"note\":\"statement\",\"version\":" + version + "}");

        assertThat(amount.status()).isEqualTo(409);
        assertThat(amount.stringField("code")).isEqualTo("card-payment-has-effects");
        assertThat(date.status()).isEqualTo(409);
        assertThat(date.stringField("code")).isEqualTo("card-payment-has-effects");
        assertThat(note.status()).as(note.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("-850.0000");
    }

    @Test
    void a_card_payment_that_did_nothing_else_can_still_be_edited() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        String transfer =
                JSON.readTree(
                                payCards(
                                                household.owner(),
                                                checking,
                                                today().toString(),
                                                amex,
                                                "150.00")
                                        .body())
                        .get("payments")
                        .get(0)
                        .get("transferGroupId")
                        .asString();
        long version = household.owner().get("/api/transfers/" + transfer).numberField("version");

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/transfers/" + transfer,
                                "{\"amount\":\"120.00\",\"version\":" + version + "}");

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), amex)).isEqualByComparingTo("-880.0000");
    }

    @Test
    void a_card_with_a_ledger_debt_and_a_manual_debt_logs_no_payment_on_the_manual_one() {
        Household household = seedHousehold();
        UUID amex = card(household.owner(), "Amex", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID first = manualDebt(household.owner(), "Debt A", amex, "1000.00", "25.00", null);
        UUID second = manualDebt(household.owner(), "Debt B", amex, "1000.00", "25.00", null);
        // Both exist from before the refusal: one of them is made the card's ledger directly.
        jdbc.update("UPDATE debts SET balance_from_account = true WHERE id = ?", second);

        ApiResponse paid =
                payCards(household.owner(), checking, today().toString(), amex, "100.00");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode one = JSON.readTree(paid.body()).get("payments").get(0);
        assertThat(one.get("debtPaymentId").isNull()).isTrue();
        assertThat(one.get("debtNotUpdated").isNull()).isTrue();
        assertThat(count("debt_payments"))
                .as("the ledger counts it; nothing is counted twice")
                .isZero();
        assertThat(debtPayments(household.owner(), first).get("content")).isEmpty();
    }

    @Test
    void a_manual_debt_and_the_cards_own_ledger_cannot_be_made_to_share_a_card() {
        Household household = seedHousehold();
        UUID inPlan = card(household.owner(), "In plan", "-500.00");
        UUID tracked = card(household.owner(), "Tracked", "-500.00");
        household
                .owner()
                .post(
                        "/api/accounts/" + inPlan + "/debt",
                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");
        manualDebt(household.owner(), "Tracked debt", tracked, "500.00", "25.00", null);

        ApiResponse manualOnPlanCard =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Second","kind":"CREDIT_CARD","balance":"100.00",
                                 "balanceDate":"%s","apr":"20.000","minimumPayment":"25.00",
                                 "accountId":"%s"}
                                """
                                        .formatted(today(), inPlan));
        ApiResponse planOnTrackedCard =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + tracked + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");

        assertThat(manualOnPlanCard.status()).isEqualTo(409);
        assertThat(manualOnPlanCard.stringField("code")).isEqualTo("card-has-debt");
        assertThat(planOnTrackedCard.status()).isEqualTo(409);
        assertThat(planOnTrackedCard.stringField("code")).isEqualTo("card-has-debt");
    }

    // ---------------------------------------------------------------------------- helpers

    private void assertNothingWritten(Household household, UUID checking, UUID card) {
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isZero();
        assertThat(count("card_payment_groups")).isZero();
        assertThat(count("card_item_payments")).isZero();
        assertThat(count("debt_payments")).isZero();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("500.0000");
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("-100.0000");
    }

    private long count(String tableAndFilter) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndFilter, Long.class);
    }

    private UUID card(ApiClient client, String name, String opening) {
        return account(client, name, "CREDIT_CARD", "GBP", opening);
    }

    private UUID account(
            ApiClient client, String name, String type, String currency, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"%s","openingBalance":"%s"}
                        """
                                .formatted(name, type, currency, opening));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /**
     * {@code POST /api/card-payments}.
     *
     * @param cardsAndAmounts alternating card ids and amount strings
     */
    private static ApiResponse payCards(
            ApiClient client, UUID from, String date, Object... cardsAndAmounts) {
        List<String> cards = new ArrayList<>();
        for (int i = 0; i < cardsAndAmounts.length; i += 2) {
            cards.add(
                    "{\"accountId\":\"%s\",\"amount\":\"%s\"}"
                            .formatted(cardsAndAmounts[i], cardsAndAmounts[i + 1]));
        }
        return client.post(
                "/api/card-payments",
                "{\"fromAccountId\":\"%s\",\"date\":\"%s\",\"cards\":[%s]}"
                        .formatted(from, date, String.join(",", cards)));
    }

    /** A manually tracked debt held at the card, optionally paid by a bill. */
    private UUID manualDebt(
            ApiClient client, String name, UUID card, String balance, String minimum, UUID billId) {
        ApiResponse response =
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"CREDIT_CARD","balance":"%s","balanceDate":"%s",
                         "apr":"20.000","minimumPayment":"%s","accountId":"%s","billId":%s}
                        """
                                .formatted(
                                        name,
                                        balance,
                                        today().minusDays(20),
                                        minimum,
                                        card,
                                        billId == null ? "null" : "\"" + billId + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a debt: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount, int dayOfMonth) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, dayOfMonth));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /** This month's occurrence of the bill, as the bills list shows it. */
    private JsonNode occurrence(ApiClient client, UUID bill) {
        ApiResponse response =
                client.get("/api/bills?period=" + today().toString().substring(0, 7));
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        for (JsonNode each : JSON.readTree(response.body()).get("content")) {
            if (each.get("id").asString().equals(bill.toString())) {
                return each.get("occurrences").get(0);
            }
        }
        throw new AssertionError("no such bill in the list");
    }

    private static JsonNode debtPayments(ApiClient client, UUID debt) {
        ApiResponse response = client.get("/api/debts/" + debt + "/payments");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode card(ApiClient client, UUID card) {
        ApiResponse response = client.get("/api/accounts/" + card + "/card");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode transaction(ApiClient client, UUID id) {
        return JSON.readTree(client.get("/api/transactions/" + id).body());
    }

    private BigDecimal stillOwed(UUID item) {
        return jdbc.queryForObject(
                """
                SELECT -t.amount - COALESCE(SUM(p.amount), 0)
                  FROM transactions t LEFT JOIN card_item_payments p ON p.item_id = t.id
                 WHERE t.id = ?
                 GROUP BY t.amount
                """,
                BigDecimal.class,
                item);
    }

    private UUID theirHousehold;

    /**
     * A second household with one account of the given type, seeded with plain SQL: the
     * repositories under test are not asked to build their own alibi. Same shape as {@code
     * MoneyCrossHouseholdIT}.
     */
    private UUID seedASecondHousehold(String type) {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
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
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Theirs', ?, 'GBP',"
                                            + " -50.0000)",
                                    account,
                                    household,
                                    type);
                        });
        this.theirHousehold = household;
        return account;
    }

    private UUID seedAnAccountInTheSecondHousehold(String type) {
        UUID account = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                        + " VALUES (?, ?, 'Their other', ?, 'GBP', 100.0000)",
                account,
                theirHousehold,
                type);
        return account;
    }
}
