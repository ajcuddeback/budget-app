package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The weekly check-in's surplus answer can name the account the money comes out of (#88 for a debt,
 * #89 for a goal), and completing the check-in records it in the same database transaction as the
 * payment.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CheckInSurplusRecordedIT extends CheckInTestBase {

    @Test
    void a_surplus_to_a_debt_from_an_account_records_the_spending_when_the_check_in_completes() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        UUID chase = canvas.id("chase");
        BigDecimal before = balance(owner, chase);
        JsonNode answered =
                answer(
                        owner,
                        "alloc",
                        "{\"choice\":\"DEBT\",\"debtId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                                .formatted(canvas.id("visaDebt"), chase));
        assertThat(item(answered, "alloc").get("answer").get("accountId").asString())
                .isEqualTo(chase.toString());

        ok(complete(owner), 200);

        assertThat(balance(owner, chase))
                .isEqualByComparingTo(before.subtract(new BigDecimal("63")));
        var row =
                jdbc.queryForMap(
                        """
                        SELECT d.recorded_transaction, d.paid_from_account_id, t.amount,
                               t.account_id, d.provenance
                          FROM debt_payments d JOIN transactions t ON t.id = d.transaction_id
                         WHERE d.provenance = 'CHECK_IN'
                        """);
        assertThat(row.get("recorded_transaction")).isEqualTo(true);
        assertThat(row.get("account_id")).isEqualTo(chase);
        assertThat(row.get("paid_from_account_id")).isEqualTo(chase);
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("-63.00");
    }

    @Test
    void a_surplus_to_a_debt_with_no_account_is_exactly_what_it_was() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        BigDecimal before = balance(owner, canvas.id("chase"));
        answer(
                owner,
                "alloc",
                "{\"choice\":\"DEBT\",\"debtId\":\"%s\",\"amount\":\"63.00\"}"
                        .formatted(canvas.id("visaDebt")));

        ok(complete(owner), 200);

        assertThat(balance(owner, canvas.id("chase"))).isEqualByComparingTo(before);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT recorded_transaction || ' ' || coalesce(transaction_id::text,"
                                        + " 'none') FROM debt_payments WHERE provenance = 'CHECK_IN'",
                                String.class))
                .isEqualTo("false none");
    }

    @Test
    void the_account_is_checked_when_it_is_named_and_again_when_the_check_in_completes() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        String body =
                "{\"choice\":\"DEBT\",\"debtId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}";

        ApiResponse unknown =
                owner.put(
                        W34 + "/answers/alloc",
                        body.formatted(canvas.id("visaDebt"), UUID.randomUUID()));
        assertThat(unknown.status()).isEqualTo(404);

        UUID spare = createAccount(owner, "Spare", null);
        answer(owner, "alloc", body.formatted(canvas.id("visaDebt"), spare));
        assertThat(owner.post("/api/accounts/" + spare + "/archive", null).status()).isEqualTo(200);

        ApiResponse refused = complete(owner);

        assertThat(refused.status()).as(refused.body()).isIn(404, 409);
        assertThat(count("debt_payments WHERE provenance = 'CHECK_IN'")).isZero();
    }

    @Test
    void a_roll_over_takes_no_account_and_a_viewer_cannot_answer() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        String rollOver =
                "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                        .formatted(canvas.id("chase"));

        assertThat(owner.put(W34 + "/answers/alloc", rollOver).status()).isEqualTo(400);
        assertThat(canvas.household().viewer().put(W34 + "/answers/alloc", rollOver).status())
                .isEqualTo(403);
    }

    @Test
    void a_surplus_to_a_goal_from_an_account_records_the_transfer_when_the_check_in_completes() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        UUID chase = canvas.id("chase");
        UUID savings = createAccount(owner, "Savings", "9999");
        UUID kept = keptGoal(owner, savings);
        BigDecimal before = balance(owner, chase);
        answer(
                owner,
                "alloc",
                "{\"choice\":\"GOAL\",\"goalId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                        .formatted(kept, chase));

        ok(complete(owner), 200);

        assertThat(balance(owner, chase))
                .isEqualByComparingTo(before.subtract(new BigDecimal("63")));
        assertThat(balance(owner, savings)).isEqualByComparingTo("163.00");
        var row =
                jdbc.queryForMap(
                        """
                        SELECT c.recorded_transaction, c.provenance, t.amount, t.account_id
                          FROM goal_contributions c JOIN transactions t ON t.id = c.transaction_id
                         WHERE c.provenance = 'CHECK_IN'
                        """);
        assertThat(row.get("recorded_transaction")).isEqualTo(true);
        assertThat(row.get("account_id")).isEqualTo(savings);
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("63.00");
    }

    @Test
    void a_surplus_to_a_goal_from_the_goals_own_account_is_an_earmark_and_records_nothing() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        UUID savings = createAccount(owner, "Savings", "9999");
        UUID kept = keptGoal(owner, savings);
        answer(
                owner,
                "alloc",
                "{\"choice\":\"GOAL\",\"goalId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                        .formatted(kept, savings));
        long before = count("transactions");

        ok(complete(owner), 200);

        assertThat(count("transactions")).isEqualTo(before);
        assertThat(count("goal_contributions WHERE provenance = 'CHECK_IN'")).isEqualTo(1);
    }

    @Test
    void a_goal_kept_in_no_account_takes_no_account_and_a_goal_with_none_is_as_before() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);

        ApiResponse refused =
                owner.put(
                        W34 + "/answers/alloc",
                        "{\"choice\":\"GOAL\",\"goalId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                                .formatted(canvas.id("fund"), canvas.id("chase")));
        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("goal-not-kept-in-an-account");

        long before = count("transactions");
        answer(
                owner,
                "alloc",
                "{\"choice\":\"GOAL\",\"goalId\":\"%s\",\"amount\":\"63.00\"}"
                        .formatted(canvas.id("fund")));
        ok(complete(owner), 200);
        assertThat(count("transactions")).isEqualTo(before);
    }

    private UUID keptGoal(ApiClient owner, UUID account) {
        return UUID.fromString(
                ok(
                                owner.post(
                                        "/api/goals",
                                        "{\"name\":\"Holiday\",\"targetAmount\":\"6000.00\",\"accountId\":\"%s\"}"
                                                .formatted(account)),
                                201)
                        .stringField("id"));
    }

    private long count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndWhere, Long.class);
    }

    private static BigDecimal balance(ApiClient client, UUID accountId) {
        return new BigDecimal(client.get("/api/accounts/" + accountId).stringField("balance"));
    }
}
