package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The shared link rule from 0.12.0 (ADR-0093, D9, N3), for every goal: <b>a link is never a
 * non-transfer outflow</b>. Money set aside links money in to the account the goal is kept in (any
 * money-in row in its currency for a goal kept in none) and takes the row's amount; a withdrawal
 * links a transfer leg leaving that account, or, for a goal kept in no account, its deposit (#89),
 * and is exactly its row's amount (the security review of 93a31058, M1). Links made before are left
 * as they are. The refusal is {@code 400 validation-failed} with {@code params.reason}, which the
 * clients word as {@code error.validation-failed.<reason>}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GoalLinkRuleIT extends PlannerTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static UUID goal(ApiClient owner, String name, UUID keptIn) {
        return created(
                owner.post(
                        "/api/goals",
                        keptIn == null
                                ? "{\"name\":\"%s\",\"targetAmount\":\"1000\"}".formatted(name)
                                : "{\"name\":\"%s\",\"targetAmount\":\"1000\",\"accountId\":\"%s\"}"
                                        .formatted(name, keptIn)),
                "a goal");
    }

    private static ApiResponse link(ApiClient owner, UUID goal, String amount, UUID row) {
        return owner.post(
                "/api/goals/" + goal + "/contributions",
                "{\"amount\":\"%s\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                        .formatted(amount, today(), row));
    }

    private static void refusedAs(ApiResponse response, String reason) {
        assertThat(response.status()).as(response.body()).isEqualTo(400);
        JsonNode body = json(response);
        assertThat(body.get("code").asString()).isEqualTo("validation-failed");
        assertThat(body.get("params").get("reason").asString()).isEqualTo(reason);
    }

    private UUID transfer(ApiClient owner, UUID from, UUID to, String amount) {
        ApiResponse moved =
                owner.post(
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\"}"
                                .formatted(from, to, today(), amount));
        assertThat(moved.status()).as(moved.body()).isEqualTo(201);
        return UUID.fromString(moved.stringField("id"));
    }

    private UUID leg(UUID group, UUID account) {
        return jdbc.queryForObject(
                "SELECT id FROM transactions WHERE transfer_group_id = ? AND account_id = ?",
                UUID.class,
                group,
                account);
    }

    @Test
    void money_set_aside_never_links_a_purchase_or_another_accounts_money() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID holiday = goal(owner, "Holiday", savings);
        UUID purchase = createTransaction(owner, savings, today().toString(), "-40.00", null);
        UUID elsewhere = createTransaction(owner, checking, today().toString(), "40.00", null);

        refusedAs(link(owner, holiday, "40", purchase), "link-is-spending");
        refusedAs(link(owner, holiday, "40", elsewhere), "link-is-spending");
        assertThat(json(owner.get("/api/goals/" + holiday)).get("saved").asString())
                .isEqualTo("0.0000");
    }

    @Test
    void money_set_aside_takes_the_rows_amount() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID holiday = goal(owner, "Holiday", savings);
        UUID group = transfer(owner, checking, savings, "500.00");

        ApiResponse linked = link(owner, holiday, "200", leg(group, savings));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(json(owner.get("/api/goals/" + holiday)).get("saved").asString())
                .isEqualTo("500.0000");
    }

    @Test
    void a_withdrawal_is_its_rows_amount_and_never_more() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID holiday = goal(owner, "Holiday", savings);
        UUID group = transfer(owner, savings, checking, "500.00");
        UUID out = leg(group, savings);
        java.math.BigDecimal leftBefore =
                new java.math.BigDecimal(summary(owner, now()).get("left").asString());

        // M1: a -200 withdrawal linked to a $500 transfer out was stored as -500, offsetting $300
        // more of notInPlan than was taken out.
        refusedAs(link(owner, holiday, "-200", out), "link-amount");
        assertThat(new java.math.BigDecimal(summary(owner, now()).get("left").asString()))
                .isEqualByComparingTo(leftBefore);

        ApiResponse exact = link(owner, holiday, "-500", out);
        assertThat(exact.status()).as(exact.body()).isEqualTo(201);
        assertThat(new java.math.BigDecimal(exact.stringField("amount")))
                .isEqualByComparingTo("-500");
    }

    @Test
    void an_edit_cannot_turn_a_linked_set_aside_into_a_withdrawal() {
        // N1: the direction rule runs again whenever a linked contribution's amount or sign moves.
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID holiday = goal(owner, "Holiday", savings);
        UUID group = transfer(owner, checking, savings, "500.00");
        ApiResponse linked = link(owner, holiday, "500", leg(group, savings));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        String id = linked.stringField("id");

        ApiResponse flipped =
                owner.patch(
                        "/api/goals/" + holiday + "/contributions/" + id,
                        "{\"amount\":\"-500\",\"version\":0}");
        refusedAs(flipped, "link-is-spending");
        assertThat(json(owner.get("/api/goals/" + holiday)).get("saved").asString())
                .isEqualTo("500.0000");
    }

    @Test
    void resending_the_linked_id_does_not_skip_the_rule_on_a_sign_change() {
        // L1 (the review of 843b446d): the same transactionId in the PATCH skipped the N1 re-check,
        // so a +500 set-aside linked to money in became a -500 withdrawal offsetting notInPlan.
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID holiday = goal(owner, "Holiday", savings);
        UUID arrived = leg(transfer(owner, checking, savings, "500.00"), savings);
        ApiResponse linked = link(owner, holiday, "500", arrived);
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        String id = linked.stringField("id");
        java.math.BigDecimal leftBefore =
                new java.math.BigDecimal(summary(owner, now()).get("left").asString());

        ApiResponse flipped =
                owner.patch(
                        "/api/goals/" + holiday + "/contributions/" + id,
                        "{\"amount\":\"-500\",\"transactionId\":\"%s\",\"version\":0}"
                                .formatted(arrived));

        refusedAs(flipped, "link-is-spending");
        assertThat(json(owner.get("/api/goals/" + holiday)).get("saved").asString())
                .isEqualTo("500.0000");
        assertThat(new java.math.BigDecimal(summary(owner, now()).get("left").asString()))
                .isEqualByComparingTo(leftBefore);
    }

    @Test
    void a_withdrawal_never_links_a_purchase_from_the_goals_account() {
        ApiClient owner = seedHousehold().owner();
        UUID savings = createAccount(owner, "Savings", null);
        UUID holiday = goal(owner, "Holiday", savings);
        UUID purchase = createTransaction(owner, savings, today().toString(), "-75.00", null);

        refusedAs(link(owner, holiday, "-75", purchase), "link-is-spending");
    }

    @Test
    void a_goal_kept_in_no_account_still_links_its_withdrawal_to_the_deposit() {
        // #89: the money taken out arrived in the Into account as a deposit the bank brought.
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID holiday = goal(owner, "Holiday", null);
        UUID deposit = createTransaction(owner, checking, today().toString(), "75.00", null);

        ApiResponse linked = link(owner, holiday, "-75", deposit);
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(linked.stringField("transactionId")).isEqualTo(deposit.toString());
    }

    @Test
    void a_link_made_before_the_rule_survives_an_edit() {
        ApiClient owner = seedHousehold().owner();
        UUID savings = createAccount(owner, "Savings", null);
        UUID holiday = goal(owner, "Holiday", savings);
        UUID purchase = createTransaction(owner, savings, today().toString(), "-40.00", null);
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM goals WHERE id = ?", UUID.class, holiday);
        UUID contribution = UUID.randomUUID();
        // As 0.11.0 could write it: a set-aside linked to a purchase.
        jdbc.update(
                "INSERT INTO goal_contributions (id, household_id, goal_id, contributed_on, period,"
                        + " amount, transaction_id, recorded_transaction, provenance) VALUES"
                        + " (?, ?, ?, ?, ?, 40, ?, false, 'USER_LOGGED')",
                contribution,
                household,
                holiday,
                today(),
                today().withDayOfMonth(1),
                purchase);

        ApiResponse edited =
                owner.patch(
                        "/api/goals/" + holiday + "/contributions/" + contribution,
                        "{\"note\":\"Flights\",\"version\":0}");
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(edited.stringField("transactionId")).isEqualTo(purchase.toString());
    }
}
