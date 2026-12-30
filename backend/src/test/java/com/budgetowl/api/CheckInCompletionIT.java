package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/**
 * Completion is everything or nothing, exactly once (docs/features/weekly-check-in.md, "Completing
 * a check-in"; threat model, attack 5).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"CheckInCompletion#complete", "CheckInService#complete"},
        writers = {
            com.budgetowl.checkin.service.CheckInCompletion.class,
            com.budgetowl.checkin.service.CheckInService.class
        })
class CheckInCompletionIT extends CheckInTestBase {

    @Test
    void a_refusal_in_the_last_write_rolls_back_the_first() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        answer(
                owner,
                "alloc",
                "{\"choice\":\"GOAL\",\"goalId\":\"%s\",\"amount\":\"63.00\"}"
                        .formatted(canvas.id("fund")));
        // The fund at its contribution cap, so the LAST write of the completion is refused after
        // the categories, the occurrences and the rules have all been written.
        jdbc.update(
                """
                INSERT INTO goal_contributions (id, household_id, goal_id, contributed_on, period,
                                                amount)
                SELECT gen_random_uuid(), g.household_id, g.id, DATE '2026-07-01', DATE '2026-07-01',
                       0.01
                  FROM goals g, generate_series(1, 1999)
                 WHERE g.id = ?
                """,
                canvas.id("fund"));

        ApiResponse refused = complete(owner);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("check-in-stale");
        assertThat(refused.body()).contains("\"itemKey\":\"alloc\"").contains("limit-reached");
        assertNothingWasWritten(canvas);
    }

    @Test
    void unlinking_a_charge_the_check_in_attached_with_a_debt_payment_takes_the_payment_back() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID visaCharge =
                spend(owner, canvas.id("northbank"), "2026-08-20", "-190.00", "VISA CO", null);
        jdbc.update(
                """
                INSERT INTO charge_rules (id, household_id, bill_id, payee_id, account_id)
                SELECT gen_random_uuid(), b.household_id, b.id, p.id, ?
                  FROM bills b, payees p
                 WHERE b.id = ? AND p.name = 'VISA CO' AND p.household_id = b.household_id
                """,
                canvas.id("northbank"),
                canvas.id("visa"));
        String original = owner.get("/api/debts/" + canvas.id("visaDebt")).stringField("balance");
        ok(owner.put(W34, null), 201);
        for (var canvasAnswer :
                CanvasWeek.answers(canvas.ids(), this::seededCategoryId).entrySet()) {
            answer(owner, canvasAnswer.getKey(), canvasAnswer.getValue());
        }
        answer(
                owner,
                "chg." + visaCharge,
                ("{\"billId\":\"%s\",\"choice\":\"ATTACH\",\"dueDate\":\"2026-08-28\","
                                + "\"recordDebtPayment\":true}")
                        .formatted(canvas.id("visa")));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        ok(complete(owner), 200);
        String paid = owner.get("/api/debts/" + canvas.id("visaDebt")).stringField("balance");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT plan_link_transaction_id FROM debt_payments"
                                        + " WHERE debt_id = ? AND plan_link_transaction_id IS NOT NULL",
                                UUID.class,
                                canvas.id("visaDebt")))
                .isEqualTo(visaCharge);
        long payments =
                jdbc.queryForObject(
                        "SELECT count(*) FROM debt_payments WHERE debt_id = ?",
                        Long.class,
                        canvas.id("visaDebt"));
        String path = "/api/transactions/" + visaCharge + "/plan-link";

        ApiResponse detached = owner.delete(path);

        assertThat(paid).isNotEqualTo(original);
        assertThat(detached.status()).isEqualTo(204);
        assertThat(owner.get("/api/debts/" + canvas.id("visaDebt")).stringField("balance"))
                .isEqualTo(original);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ?",
                                Long.class,
                                canvas.id("visaDebt")))
                .isEqualTo(payments - 1);
        ApiResponse again =
                owner.post(
                        path,
                        "{\"billId\":\"%s\",\"dueDate\":\"2026-08-28\",\"recordDebtPayment\":true}"
                                .formatted(canvas.id("visa")));
        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(owner.get("/api/debts/" + canvas.id("visaDebt")).stringField("balance"))
                .isEqualTo(paid);
    }

    @Test
    void an_attach_after_the_payment_was_typed_on_the_loan_pays_nothing_twice() {
        // Round 3 on 6645e877: the check-in's attach asks the one rule (ADR-0086, decision 10).
        // The car loan's $360 typed on 20 August claims the 24th, as the bank's row of the 20th
        // does, so attaching that row with the box ticked logs nothing more. A check-in offers
        // only the dates near the row (attachTargets), so the far date of the Transactions link is
        // not one it can send; before the rule it logged a second payment all the same.
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        String debtPath = "/api/debts/" + canvas.id("carDebt");
        // A little over the bill, so the rule asks rather than attaching it by itself.
        UUID row = spend(owner, canvas.id("northbank"), "2026-08-20", "-360.00", "CAR CO", null);
        jdbc.update(
                """
                INSERT INTO charge_rules (id, household_id, bill_id, payee_id, account_id)
                SELECT gen_random_uuid(), b.household_id, b.id, p.id, ?
                  FROM bills b, payees p
                 WHERE b.id = ? AND p.name = 'CAR CO' AND p.household_id = b.household_id
                """,
                canvas.id("northbank"),
                canvas.id("car"));
        ok(owner.put(W34, null), 201);
        for (var canvasAnswer :
                CanvasWeek.answers(canvas.ids(), this::seededCategoryId).entrySet()) {
            answer(owner, canvasAnswer.getKey(), canvasAnswer.getValue());
        }
        answer(
                owner,
                "chg." + row,
                ("{\"billId\":\"%s\",\"choice\":\"ATTACH\",\"dueDate\":\"2026-08-24\","
                                + "\"recordDebtPayment\":true}")
                        .formatted(canvas.id("car")));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        // Typed on the loan while the check-in is open, as the person paid it.
        ok(
                owner.post(
                        debtPath + "/payments",
                        "{\"paidDate\":\"2026-08-20\",\"amount\":\"360.00\"}"),
                201);
        BigDecimal owed = new BigDecimal(owner.get(debtPath).stringField("balance"));
        long before = paymentsOn(canvas.id("carDebt"));

        ok(complete(owner), 200);

        // Everything the rule read, said on a failure: once, in a full gate run, a second payment
        // appeared here that no run of this class alone has reproduced.
        String seen =
                jdbc.queryForList(
                                "SELECT paid_date, amount, bill_occurrence_id,"
                                        + " plan_link_transaction_id, claimed_due_date, extra_payment"
                                        + " FROM debt_payments WHERE debt_id = ? ORDER BY created_at",
                                canvas.id("carDebt"))
                        + " "
                        + jdbc.queryForList(
                                "SELECT due_date, status, transaction_id FROM bill_occurrences"
                                        + " WHERE bill_id = ? ORDER BY due_date",
                                canvas.id("car"))
                        + " start="
                        + jdbc.queryForObject(
                                "SELECT start_date FROM bills WHERE id = ?",
                                Object.class,
                                canvas.id("car"));
        assertThat(paymentsOn(canvas.id("carDebt")))
                .as("the typed one, and no other: %s", seen)
                .isEqualTo(before);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(owed);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transaction_id FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND due_date = DATE '2026-08-24'",
                                UUID.class,
                                canvas.id("car")))
                .as("the bill is linked all the same")
                .isEqualTo(row);
    }

    @Test
    void an_attach_a_typed_payment_may_be_holds_the_loan_and_needs_you_asks() {
        // Round 4 on ba28a2a2: the car loan's $360 typed on 17 August claims no date (none of the
        // bill's falls in its window) but may be the 24th's. The check-in's attach of the 20th's
        // charge with the box ticked holds the pay-down back, and Needs you names the payment.
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        String debtPath = "/api/debts/" + canvas.id("carDebt");
        UUID row = spend(owner, canvas.id("northbank"), "2026-08-20", "-360.00", "CAR CO", null);
        jdbc.update(
                """
                INSERT INTO charge_rules (id, household_id, bill_id, payee_id, account_id)
                SELECT gen_random_uuid(), b.household_id, b.id, p.id, ?
                  FROM bills b, payees p
                 WHERE b.id = ? AND p.name = 'CAR CO' AND p.household_id = b.household_id
                """,
                canvas.id("northbank"),
                canvas.id("car"));
        ok(owner.put(W34, null), 201);
        for (var canvasAnswer :
                CanvasWeek.answers(canvas.ids(), this::seededCategoryId).entrySet()) {
            answer(owner, canvasAnswer.getKey(), canvasAnswer.getValue());
        }
        answer(
                owner,
                "chg." + row,
                ("{\"billId\":\"%s\",\"choice\":\"ATTACH\",\"dueDate\":\"2026-08-24\","
                                + "\"recordDebtPayment\":true}")
                        .formatted(canvas.id("car")));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        ok(
                owner.post(
                        debtPath + "/payments",
                        "{\"paidDate\":\"2026-08-17\",\"amount\":\"360.00\"}"),
                201);
        BigDecimal owed = new BigDecimal(owner.get(debtPath).stringField("balance"));
        long before = paymentsOn(canvas.id("carDebt"));

        ok(complete(owner), 200);

        assertThat(paymentsOn(canvas.id("carDebt"))).as("asked, never logged").isEqualTo(before);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(owed);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT debt_payment_held FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND due_date = DATE '2026-08-24'",
                                Boolean.class,
                                canvas.id("car")))
                .isTrue();
        JsonNode asks = json(owner.get("/api/bill-matches")).get("claimAsks");
        assertThat(asks.toString()).contains("2026-08-24").contains("2026-08-17");
    }

    private long paymentsOn(UUID debt) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE debt_id = ?", Long.class, debt);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DUE", "SKIPPED", "DELETE"})
    void un_paying_takes_back_the_payment_an_attach_answer_logged(String how) {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        String debtPath = "/api/debts/" + canvas.id("visaDebt");
        UUID visaCharge =
                spend(owner, canvas.id("northbank"), "2026-08-20", "-190.00", "VISA CO", null);
        jdbc.update(
                """
                INSERT INTO charge_rules (id, household_id, bill_id, payee_id, account_id)
                SELECT gen_random_uuid(), b.household_id, b.id, p.id, ?
                  FROM bills b, payees p
                 WHERE b.id = ? AND p.name = 'VISA CO' AND p.household_id = b.household_id
                """,
                canvas.id("northbank"),
                canvas.id("visa"));
        BigDecimal original = new BigDecimal(owner.get(debtPath).stringField("balance"));
        ok(owner.put(W34, null), 201);
        for (var canvasAnswer :
                CanvasWeek.answers(canvas.ids(), this::seededCategoryId).entrySet()) {
            answer(owner, canvasAnswer.getKey(), canvasAnswer.getValue());
        }
        answer(
                owner,
                "chg." + visaCharge,
                ("{\"billId\":\"%s\",\"choice\":\"ATTACH\",\"dueDate\":\"2026-08-28\","
                                + "\"recordDebtPayment\":true}")
                        .formatted(canvas.id("visa")));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        ok(complete(owner), 200);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance"))).isLessThan(original);

        unpay(owner, canvas.id("visa"), "2026-08-28", how);

        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(original);
        assertThat(paymentsAnsweringABill(canvas.id("visaDebt"))).isZero();
    }

    @ParameterizedTest
    @CsvSource({"DUE,false", "SKIPPED,false", "DELETE,false", "DUE,true", "DELETE,true"})
    void un_paying_takes_back_the_payment_a_mark_paid_answer_logged(
            String how, boolean fromAccount) {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID northbank = canvas.id("northbank");
        UUID storeCard = bill(owner, "Store card", "25.00", 19, null);
        UUID storeDebt =
                debt(owner, "Store card", "CREDIT_CARD", "400.00", "9.90", "25.00", storeCard);
        String debtPath = "/api/debts/" + storeDebt;
        BigDecimal original = new BigDecimal(owner.get(debtPath).stringField("balance"));
        answerTheCanvas(canvas, owner);
        answer(
                owner,
                "bill." + storeCard + ".2026-08-19",
                "{\"choice\":\"MARK_PAID\",\"recordDebtPayment\":true"
                        + (fromAccount ? ",\"paidFromAccountId\":\"" + northbank + "\"" : "")
                        + "}");
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        BigDecimal accountBefore =
                new BigDecimal(owner.get("/api/accounts/" + northbank).stringField("balance"));
        ok(complete(owner), 200);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance"))).isLessThan(original);

        unpay(owner, storeCard, "2026-08-19", how);

        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(original);
        assertThat(paymentsAnsweringABill(storeDebt)).isZero();
        assertThat(new BigDecimal(owner.get("/api/accounts/" + northbank).stringField("balance")))
                .isEqualByComparingTo(accountBefore);
        // Paying it again records one payment, with no clash with the one taken back.
        if (!"DELETE".equals(how)) {
            unpay(owner, storeCard, "2026-08-19", "DUE");
        }
        ok(
                owner.put(
                        "/api/bills/" + storeCard + "/occurrences/2026-08-19",
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":true}"
                                .formatted(northbank)),
                200);
        assertThat(paymentsAnsweringABill(storeDebt)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deleting_the_transaction_a_mark_paid_answer_recorded_takes_the_debt_payment_with_it(
            boolean writtenBeforeItNamedTheCharge) {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID northbank = canvas.id("northbank");
        UUID storeCard = bill(owner, "Store card", "25.00", 19, null);
        UUID storeDebt =
                debt(owner, "Store card", "CREDIT_CARD", "400.00", "9.90", "25.00", storeCard);
        String debtPath = "/api/debts/" + storeDebt;
        String accountPath = "/api/accounts/" + northbank;
        BigDecimal original = new BigDecimal(owner.get(debtPath).stringField("balance"));
        answerTheCanvas(canvas, owner);
        answer(
                owner,
                "bill." + storeCard + ".2026-08-19",
                ("{\"choice\":\"MARK_PAID\",\"recordDebtPayment\":true,"
                                + "\"paidFromAccountId\":\"%s\"}")
                        .formatted(northbank));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        BigDecimal accountBefore = new BigDecimal(owner.get(accountPath).stringField("balance"));
        ok(complete(owner), 200);
        UUID recorded =
                jdbc.queryForObject(
                        "SELECT transaction_id FROM bill_occurrences WHERE bill_id = ?",
                        UUID.class,
                        storeCard);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT plan_link_transaction_id FROM debt_payments"
                                        + " WHERE debt_id = ?",
                                UUID.class,
                                storeDebt))
                .isEqualTo(recorded);
        assertThat(new BigDecimal(owner.get(accountPath).stringField("balance")))
                .isEqualByComparingTo(accountBefore.subtract(new BigDecimal("25.00")));
        BigDecimal paid = new BigDecimal(owner.get(debtPath).stringField("balance"));
        assertThat(paid).isLessThan(original);
        if (writtenBeforeItNamedTheCharge) {
            jdbc.update(
                    "UPDATE debt_payments SET plan_link_transaction_id = NULL WHERE debt_id = ?",
                    storeDebt);
        }
        ApiResponse refused = canvas.household().viewer().delete("/api/transactions/" + recorded);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(paid);

        ok(owner.delete("/api/transactions/" + recorded), 204);

        assertThat(new BigDecimal(owner.get(accountPath).stringField("balance")))
                .isEqualByComparingTo(accountBefore);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(original);
        assertThat(paymentsAnsweringABill(storeDebt)).isZero();
    }

    @Test
    void a_replacement_charge_for_a_deleted_bill_payment_credits_the_debt_again() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID northbank = canvas.id("northbank");
        UUID storeCard = bill(owner, "Store card", "25.00", 19, null);
        UUID storeDebt =
                debt(owner, "Store card", "CREDIT_CARD", "400.00", "9.90", "25.00", storeCard);
        String debtPath = "/api/debts/" + storeDebt;
        String accountPath = "/api/accounts/" + northbank;
        BigDecimal debtStart = new BigDecimal(owner.get(debtPath).stringField("balance"));
        answerTheCanvas(canvas, owner);
        answer(
                owner,
                "bill." + storeCard + ".2026-08-19",
                ("{\"choice\":\"MARK_PAID\",\"recordDebtPayment\":true,"
                                + "\"paidFromAccountId\":\"%s\"}")
                        .formatted(northbank));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        BigDecimal accountStart = new BigDecimal(owner.get(accountPath).stringField("balance"));

        ok(complete(owner), 200);

        BigDecimal accountPaid = accountStart.subtract(new BigDecimal("25.00"));
        BigDecimal debtPaid = new BigDecimal(owner.get(debtPath).stringField("balance"));
        assertThat(debtPaid).isLessThan(debtStart);
        assertThat(new BigDecimal(owner.get(accountPath).stringField("balance")))
                .isEqualByComparingTo(accountPaid);
        UUID recorded =
                jdbc.queryForObject(
                        "SELECT transaction_id FROM bill_occurrences WHERE bill_id = ?",
                        UUID.class,
                        storeCard);

        ok(owner.delete("/api/transactions/" + recorded), 204);

        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(debtStart);
        assertThat(new BigDecimal(owner.get(accountPath).stringField("balance")))
                .isEqualByComparingTo(accountStart);
        UUID replacement = spend(owner, northbank, "2026-08-19", "-25.00", "Store", null);
        BigDecimal accountReplaced = new BigDecimal(owner.get(accountPath).stringField("balance"));
        assertThat(accountReplaced).isEqualByComparingTo(accountPaid);
        String path = "/api/transactions/" + replacement + "/plan-link";
        JsonNode offered = json(owner.get("/api/transactions/" + replacement + "/plan-candidates"));
        assertThat(billCandidate(offered, storeCard).get("debtPrompt").asBoolean()).isTrue();
        String body =
                "{\"billId\":\"%s\",\"dueDate\":\"2026-08-19\",\"recordDebtPayment\":true}"
                        .formatted(storeCard);

        ApiResponse refused = canvas.household().viewer().post(path, body);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(debtStart);
        ApiResponse attached = owner.post(path, body);
        ok(attached, 200);

        assertThat(json(attached).get("debtPaymentRecorded").asBoolean()).isTrue();
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(debtPaid);
        assertThat(new BigDecimal(owner.get(accountPath).stringField("balance")))
                .isEqualByComparingTo(accountPaid);
        assertThat(paymentsAnsweringABill(storeDebt)).isEqualTo(1);

        // Unlinking takes exactly that payment back again.
        ok(owner.delete(path), 204);
        assertThat(new BigDecimal(owner.get(debtPath).stringField("balance")))
                .isEqualByComparingTo(debtStart);
        assertThat(new BigDecimal(owner.get(accountPath).stringField("balance")))
                .isEqualByComparingTo(accountPaid);
    }

    @Test
    void the_overdue_prompt_says_a_payment_is_already_logged_on_the_debt() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID storeCard = bill(owner, "Store card", "25.00", 19, null);
        UUID storeDebt =
                debt(owner, "Store card", "CREDIT_CARD", "400.00", "9.90", "25.00", storeCard);
        ok(
                owner.post(
                        "/api/debts/" + storeDebt + "/payments",
                        "{\"paidDate\":\"2026-08-03\",\"amount\":\"25.00\"}"),
                201);
        ok(owner.put(W34, null), 201);

        JsonNode prompt = item(json(owner.get(W34)), "bill." + storeCard + ".2026-08-19");

        assertThat(prompt.at("/debtPrompt/existingPayment/amount/amount").asString())
                .isEqualTo("25.0000");
        assertThat(prompt.at("/debtPrompt/existingPayment/date").asString())
                .isEqualTo("2026-08-03");
    }

    private static JsonNode billCandidate(JsonNode candidates, UUID bill) {
        for (JsonNode each : candidates.get("bills")) {
            if (bill.toString().equals(each.get("billId").asString())
                    && "2026-08-19".equals(each.get("dueDate").asString())) {
                return each;
            }
        }
        throw new AssertionError("not offered: " + candidates);
    }

    private void unpay(ApiClient client, UUID bill, String due, String how) {
        String path = "/api/bills/" + bill + "/occurrences/" + due;
        if ("DELETE".equals(how)) {
            ok(client.delete(path), 204);
        } else {
            ok(client.put(path, "{\"status\":\"%s\"}".formatted(how)), 200);
        }
    }

    private long paymentsAnsweringABill(UUID debt) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE debt_id = ?"
                        + " AND bill_occurrence_id IS NOT NULL",
                Long.class,
                debt);
    }

    @Test
    void two_concurrent_completions_write_once() throws Exception {
        Canvas canvas = canvasWeek();
        Household household = canvas.household();
        answerTheCanvas(canvas, household.owner());
        answer(
                household.owner(),
                "alloc",
                "{\"choice\":\"GOAL\",\"goalId\":\"%s\",\"amount\":\"63.00\"}"
                        .formatted(canvas.id("fund")));
        JsonNode week = json(household.owner().get(W34));
        String body =
                "{\"version\":%d,\"basis\":\"%s\"}"
                        .formatted(week.get("version").asLong(), week.get("basis").asString());

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (ApiClient client : List.of(household.owner(), household.member())) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return client.post(W34 + "/complete", body);
                            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<ApiResponse> result : results) {
            statuses.add(result.get(60, TimeUnit.SECONDS).status());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(count("SELECT count(*) FROM goal_contributions WHERE provenance = 'CHECK_IN'"))
                .isEqualTo(1L);
        assertThat(count("SELECT count(*) FROM payee_rules")).isEqualTo(1L);
        assertThat(
                        count(
                                "SELECT count(*) FROM bill_occurrences WHERE bill_id = '"
                                        + canvas.id("gym")
                                        + "'"))
                .isEqualTo(3L);
    }

    @Test
    void a_retry_after_completion_is_check_in_completed_and_writes_nothing() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        JsonNode week = json(owner.get(W34));
        String body =
                "{\"version\":%d,\"basis\":\"%s\"}"
                        .formatted(week.get("version").asLong(), week.get("basis").asString());
        ok(owner.post(W34 + "/complete", body), 200);
        long occurrences = count("SELECT count(*) FROM bill_occurrences");

        ApiResponse retry = owner.post(W34 + "/complete", body);

        assertThat(retry.status()).isEqualTo(409);
        assertThat(retry.stringField("code")).isEqualTo("check-in-completed");
        assertThat(count("SELECT count(*) FROM bill_occurrences")).isEqualTo(occurrences);
        assertThat(count("SELECT count(*) FROM payee_rules")).isEqualTo(1L);
    }

    @Test
    void unanswered_items_are_left_exactly_as_they_are() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        ok(owner.put(W34, null), 201);
        answer(owner, "odd." + canvas.id("gymCharge"), "{\"choice\":\"LEAVE\"}");

        JsonNode done = json(ok(complete(owner), 200));

        assertThat(done.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(categoryOf(canvas.id("ride"))).isNull();
        assertThat(categoryOf(canvas.id("blueBottle"))).isNull();
        // Only the canvas's own rent payment (paid from Northbank) is attached: nothing was
        // attached.
        assertThat(count("SELECT count(*) FROM bill_occurrences WHERE transaction_id IS NOT NULL"))
                .isEqualTo(1L);
        assertThat(count("SELECT count(*) FROM payee_rules")).isZero();
        assertThat(amount(done.get("snapshot").get("weekSpending")))
                .as("an unanswered outflow counts as spending, whatever its category")
                .isEqualTo("684.9900");
    }

    @Test
    void a_charge_rules_pre_answer_is_applied_at_completion_as_auto_matched() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        ok(complete(owner), 200);

        // Week 37: September's Comcast charge, which the rule week 34 remembered matches exactly.
        at(Instant.parse("2026-09-11T12:00:00Z"));
        UUID september =
                spend(
                        owner,
                        canvas.id("northbank"),
                        "2026-09-10",
                        "-71.99",
                        "COMCAST XFINITY",
                        "Phone and internet");
        // The charge arrived with a rule for it, so it was attached as it was written (#112).
        // Detach it, to leave the row for the check-in's own pre-answer (the path under test).
        assertThat(
                        count(
                                "SELECT count(*) FROM bill_occurrences WHERE transaction_id = '"
                                        + september
                                        + "' AND status_source = 'AUTO_MATCHED'"))
                .isEqualTo(1);
        assertThat(owner.delete("/api/transactions/" + september + "/plan-link").status())
                .isEqualTo(204);
        ok(owner.put("/api/check-ins/2026-W37", null), 201);
        JsonNode week = json(owner.get("/api/check-ins/2026-W37"));
        assertThat(step(week, "BILLS")).as("a rule match is not a question").isNull();
        assertThat(week.get("byRule").get("charges").asInt()).isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM bill_occurrences WHERE transaction_id = '"
                                        + september
                                        + "'"))
                .as("nothing is written before completion")
                .isZero();

        ok(
                owner.post(
                        "/api/check-ins/2026-W37/complete",
                        "{\"version\":%d,\"basis\":\"%s\"}"
                                .formatted(
                                        week.get("version").asLong(),
                                        week.get("basis").asString())),
                200);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT due_date || ' ' || status || ' ' || status_source FROM bill_occurrences"
                                        + " WHERE transaction_id = ?",
                                String.class,
                                september))
                .isEqualTo("2026-09-25 PAID AUTO_MATCHED");
    }

    @Test
    void an_import_into_the_window_leaves_the_row_uncategorised_and_unattached() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        ok(complete(owner), 200);

        // Rules act only through a completed check-in (ADR-0041): a new Blue Bottle row is not
        // filed by being recorded, whatever the rule says.
        at(Instant.parse("2026-08-28T12:00:00Z"));
        UUID coffee =
                spend(
                        owner,
                        canvas.id("northbank"),
                        "2026-08-26",
                        "-6.50",
                        "SQ *BLUE BOTTLE",
                        null);
        UUID comcast =
                spend(
                        owner,
                        canvas.id("northbank"),
                        "2026-08-26",
                        "-71.99",
                        "COMCAST XFINITY",
                        null);

        assertThat(categoryOf(coffee)).isNull();
        assertThat(
                        count(
                                "SELECT count(*) FROM bill_occurrences WHERE transaction_id = '"
                                        + comcast
                                        + "'"))
                .isZero();
    }

    // ---------------------------------------------------------------------------- helpers

    private void assertNothingWasWritten(Canvas canvas) {
        assertThat(categoryOf(canvas.id("blueBottle"))).isNull();
        assertThat(categoryOf(canvas.id("wholeFoods"))).isNull();
        assertThat(categoryOf(canvas.id("ride"))).isNull();
        assertThat(
                        count(
                                "SELECT count(*) FROM bill_occurrences WHERE bill_id = '"
                                        + canvas.id("gym")
                                        + "'"))
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM bill_occurrences WHERE bill_id = '"
                                        + canvas.id("internet")
                                        + "'"))
                .isZero();
        assertThat(count("SELECT count(*) FROM payee_rules")).isZero();
        assertThat(count("SELECT count(*) FROM charge_rules"))
                .as("only the seeded gym rule")
                .isEqualTo(1L);
        assertThat(count("SELECT count(*) FROM goal_contributions WHERE provenance = 'CHECK_IN'"))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM check_ins WHERE week_start = '2026-08-17'",
                                String.class))
                .isEqualTo("DRAFT");
    }

    private UUID categoryOf(UUID transaction) {
        return jdbc.queryForObject(
                "SELECT category_id FROM transactions WHERE id = ?", UUID.class, transaction);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }
}
