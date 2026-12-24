package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Completing the weekly check-in is retry-safe (ADR-0063, #55): its surplus is recorded once, even
 * when the phone sends {@code complete} again after a dropped connection.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IdempotencyCheckInIT extends CheckInTestBase {

    @Test
    void completing_the_check_in_twice_with_one_key_records_the_surplus_once() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        UUID chase = canvas.id("chase");
        BigDecimal before = balance(owner, chase);
        answer(
                owner,
                "alloc",
                "{\"choice\":\"DEBT\",\"debtId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                        .formatted(canvas.id("visaDebt"), chase));
        JsonNode week = json(owner.get(W34));
        String body =
                "{\"version\":%d,\"basis\":\"%s\"}"
                        .formatted(week.get("version").asLong(), week.get("basis").asString());

        ApiResponse first = Retry.twice(owner, "POST", W34 + "/complete", body);

        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(balance(owner, chase))
                .isEqualByComparingTo(before.subtract(new BigDecimal("63")));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE provenance = 'CHECK_IN'",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void completing_twice_with_one_key_sets_the_surplus_aside_for_a_goal_once() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        UUID chase = canvas.id("chase");
        UUID savings = createAccount(owner, "Savings", "9999");
        UUID holiday =
                UUID.fromString(
                        ok(
                                        owner.post(
                                                "/api/goals",
                                                "{\"name\":\"Holiday\",\"targetAmount\":\"6000.00\",\"accountId\":\"%s\"}"
                                                        .formatted(savings)),
                                        201)
                                .stringField("id"));
        BigDecimal before = balance(owner, chase);
        answer(
                owner,
                "alloc",
                "{\"choice\":\"GOAL\",\"goalId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                        .formatted(holiday, chase));
        JsonNode week = json(owner.get(W34));

        Retry.twice(
                owner,
                "POST",
                W34 + "/complete",
                "{\"version\":%d,\"basis\":\"%s\"}"
                        .formatted(week.get("version").asLong(), week.get("basis").asString()));

        assertThat(balance(owner, chase))
                .isEqualByComparingTo(before.subtract(new BigDecimal("63")));
        assertThat(balance(owner, savings)).isEqualByComparingTo("163.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM goal_contributions WHERE provenance = 'CHECK_IN'",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void completing_over_a_bearer_token_is_retry_safe_in_the_same_way() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        answerTheCanvas(canvas, owner);
        UUID chase = canvas.id("chase");
        BigDecimal before = balance(owner, chase);
        answer(
                owner,
                "alloc",
                "{\"choice\":\"DEBT\",\"debtId\":\"%s\",\"amount\":\"63.00\",\"accountId\":\"%s\"}"
                        .formatted(canvas.id("visaDebt"), chase));
        JsonNode week = json(owner.get(W34));
        // The suite's clock sits in 2026 for the canvas week, before the token table's own dates.
        at(Instant.now());
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        at(WEEK_34_FRIDAY);

        Retry.twice(
                phone,
                "POST",
                W34 + "/complete",
                "{\"version\":%d,\"basis\":\"%s\"}"
                        .formatted(week.get("version").asLong(), week.get("basis").asString()));

        assertThat(balance(owner, chase))
                .isEqualByComparingTo(before.subtract(new BigDecimal("63")));
    }

    private static BigDecimal balance(ApiClient client, UUID accountId) {
        return new BigDecimal(client.get("/api/accounts/" + accountId).stringField("balance"));
    }
}
