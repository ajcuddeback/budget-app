package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * The weekly check-in's saving-up item (#212, D14, save-up-bills.md, "The check-in surplus"): step
 * 3 offers only the share still to set aside this month, at exactly that remainder, unticked and
 * with no amount in the answer; completion recomputes it under the bill's and the fund's locks and
 * records it only if still above zero; an unanswered item, or an older client's completion, records
 * nothing; a foreign bill is a {@code 404}; and money set aside never raises the surplus.
 *
 * <p>The canvas week is 2026-W34, read on Friday 21 August. The bill is $600 due 15 December,
 * switched on in August with nothing saved: $120 a month.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestPropertySource(properties = "budgetowl.save-up.enabled=true")
class CheckInSaveUpIT extends CheckInTestBase {

    private record Saving(UUID bill, UUID checking, UUID savings) {}

    private Saving saving(ApiClient owner) {
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID bill =
                UUID.fromString(
                        ok(
                                        owner.post(
                                                "/api/bills",
                                                """
                                                {"name":"Car insurance","expectedAmount":"600.00",
                                                 "schedule":{"kind":"EVERY_N_MONTHS","everyMonths":6,
                                                             "anchorDate":"2026-12-15"},
                                                 "saveUp":{"accountId":"%s"}}
                                                """
                                                        .formatted(savings)),
                                        201)
                                .stringField("id"));
        return new Saving(bill, checking, savings);
    }

    private static String key(UUID bill) {
        return "save." + bill + ".2026-08";
    }

    private static JsonNode saveUpLine(JsonNode week, UUID bill) {
        JsonNode bills = step(week, "BILLS");
        if (bills == null || bills.get("saveUps") == null) {
            return null;
        }
        for (JsonNode line : bills.get("saveUps")) {
            if (line.get("itemKey").asString().equals(key(bill))) {
                return line;
            }
        }
        return null;
    }

    /** Rolls the week's surplus over, at what it reads now, so the week can complete. */
    private void answerTheSurplus(ApiClient owner) {
        JsonNode surplus = figures(json(owner.get(W34))).get("surplus");
        if (surplus == null || surplus.isNull()) {
            return;
        }
        BigDecimal amount = new BigDecimal(amount(surplus));
        if (amount.signum() > 0) {
            answer(
                    owner,
                    "alloc",
                    "{\"choice\":\"ROLL_OVER\",\"amount\":\"%s\"}"
                            .formatted(amount.stripTrailingZeros().toPlainString()));
        }
    }

    private long setAsides(UUID bill) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM goal_contributions c JOIN goals g ON g.id = c.goal_id"
                        + " WHERE g.bill_id = ?",
                Long.class,
                bill);
    }

    @Test
    void step_three_offers_the_remainder_unticked_and_never_as_a_question() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        Saving saving = saving(owner);

        ok(owner.put(W34, null), 201);
        JsonNode week = json(owner.get(W34));
        JsonNode line = saveUpLine(week, saving.bill());
        assertThat(line).as(week.toString()).isNotNull();
        assertThat(new BigDecimal(amount(line.get("amount")))).isEqualByComparingTo("120");
        assertThat(line.get("savingsAccountId").asString()).isEqualTo(saving.savings().toString());
        assertThat(line.get("answer").isNull()).isTrue();
        // Not in `items`, so a phone a release behind never sees it.
        assertThat(item(week, key(saving.bill()))).isNull();
    }

    @Test
    void set_aside_records_only_what_is_left_when_the_week_completes() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        Saving saving = saving(owner);
        answerTheCanvas(canvas, owner);
        answer(
                owner,
                key(saving.bill()),
                "{\"choice\":\"SET_ASIDE\",\"fromAccountId\":\"%s\"}".formatted(saving.checking()));
        // $50 of the share set aside from Budget meanwhile: the check-in sets aside only $70.
        ok(
                owner.post(
                        "/api/bills/" + saving.bill() + "/set-asides",
                        "{\"date\":\"2026-08-21\",\"amount\":\"50.00\",\"fromAccountId\":\"%s\"}"
                                .formatted(saving.checking())),
                201);
        BigDecimal checking = accountBalance(owner, saving.checking());
        BigDecimal savings = accountBalance(owner, saving.savings());

        answerTheSurplus(owner);
        ApiResponse done = complete(owner);
        assertThat(done.status()).as(done.body()).isEqualTo(200);

        assertThat(accountBalance(owner, saving.checking()))
                .isEqualByComparingTo(checking.subtract(new BigDecimal("70")));
        assertThat(accountBalance(owner, saving.savings()))
                .isEqualByComparingTo(savings.add(new BigDecimal("70")));
        JsonNode completed = json(owner.get(W34));
        JsonNode outcome = completed.get("savedUp").get(0);
        assertThat(new BigDecimal(amount(outcome.get("recorded")))).isEqualByComparingTo("70");
        // Not in `outcome`, where an older phone reads every kind it knows.
        for (JsonNode each : completed.get("outcome")) {
            assertThat(each.get("kind").asString()).isNotEqualTo("SAVE_UP");
        }
    }

    @Test
    void a_share_already_set_aside_is_not_offered_and_a_set_aside_answer_records_nothing() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        Saving saving = saving(owner);
        answerTheCanvas(canvas, owner);
        answer(
                owner,
                key(saving.bill()),
                "{\"choice\":\"SET_ASIDE\",\"fromAccountId\":\"%s\"}".formatted(saving.checking()));
        ok(
                owner.post(
                        "/api/bills/" + saving.bill() + "/set-asides",
                        "{\"date\":\"2026-08-21\",\"amount\":\"120.00\",\"fromAccountId\":\"%s\"}"
                                .formatted(saving.checking())),
                201);
        assertThat(saveUpLine(json(owner.get(W34)), saving.bill())).isNull();
        long before = setAsides(saving.bill());

        answerTheSurplus(owner);
        assertThat(complete(owner).status()).isEqualTo(200);
        assertThat(setAsides(saving.bill())).isEqualTo(before);
    }

    @Test
    void an_unanswered_item_and_an_older_clients_completion_record_nothing() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        Saving saving = saving(owner);
        answerTheCanvas(canvas, owner);
        BigDecimal checking = accountBalance(owner, saving.checking());

        answerTheSurplus(owner);
        assertThat(complete(owner).status()).isEqualTo(200);
        assertThat(setAsides(saving.bill())).isZero();
        assertThat(accountBalance(owner, saving.checking())).isEqualByComparingTo(checking);
    }

    @Test
    void the_answer_takes_no_amount_and_a_foreign_bill_is_not_found() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        Saving saving = saving(owner);
        ok(owner.put(W34, null), 201);

        ApiResponse withAmount =
                owner.put(
                        W34 + "/answers/" + key(saving.bill()),
                        "{\"choice\":\"SET_ASIDE\",\"fromAccountId\":\"%s\",\"amount\":\"500\"}"
                                .formatted(saving.checking()));
        assertThat(withAmount.status()).isEqualTo(400);
        ApiResponse foreign =
                owner.put(
                        W34 + "/answers/save." + UUID.randomUUID() + ".2026-08",
                        "{\"choice\":\"SET_ASIDE\",\"fromAccountId\":\"%s\"}"
                                .formatted(saving.checking()));
        assertThat(foreign.status()).isEqualTo(404);
        ApiResponse anotherMonth =
                owner.put(
                        W34 + "/answers/save." + saving.bill() + ".2026-09",
                        "{\"choice\":\"SET_ASIDE\",\"fromAccountId\":\"%s\"}"
                                .formatted(saving.checking()));
        assertThat(anotherMonth.status()).isEqualTo(404);
        ApiResponse viewer =
                canvas.household()
                        .viewer()
                        .put(W34 + "/answers/" + key(saving.bill()), "{\"choice\":\"LEAVE\"}");
        assertThat(viewer.status()).isEqualTo(403);
    }

    @Test
    void money_set_aside_beyond_the_share_never_raises_the_surplus() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        Saving saving = saving(owner);
        ok(owner.put(W34, null), 201);
        BigDecimal free = new BigDecimal(amount(figures(json(owner.get(W34))).get("free")));

        // $300 set aside, $180 past the month's share: What's left falls by the excess, so the
        // week's free money can only fall with it.
        ok(
                owner.post(
                        "/api/bills/" + saving.bill() + "/set-asides",
                        "{\"date\":\"2026-08-21\",\"amount\":\"300.00\",\"fromAccountId\":\"%s\"}"
                                .formatted(saving.checking())),
                201);
        JsonNode after = figures(json(owner.get(W34)));
        assertThat(new BigDecimal(amount(after.get("free")))).isLessThanOrEqualTo(free);
    }

    @Test
    void the_save_up_month_read_apart_adds_no_attach_choice() {
        // N6: a draft of week 34, all of it in August, read on 4 September. The saving-up item is
        // September's, so September's bills are read apart, and none of them may become an item or
        // a charge's choice the week's steps would not have offered on 21 August. (Answering is
        // refused out of the week's range, so this reads the draft; the refusal of a choice outside
        // the charge's month is CheckInIT's.)
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        Saving saving = saving(owner);
        ok(owner.put(W34, null), 201);
        List<JsonNode> onTheFriday = charges(json(owner.get(W34)));

        at(Instant.parse("2026-09-04T12:00:00Z"));
        JsonNode read = json(owner.get(W34));

        boolean septembersLine = false;
        for (JsonNode line : step(read, "BILLS").get("saveUps")) {
            septembersLine |=
                    line.get("itemKey").asString().equals("save." + saving.bill() + ".2026-09");
        }
        assertThat(septembersLine).as(read.toString()).isTrue();
        assertThat(charges(read)).isEqualTo(onTheFriday);
        for (JsonNode step : read.get("steps")) {
            for (JsonNode item : step.get("items")) {
                for (String field : List.of("dueDate", "suggestedDueDate")) {
                    JsonNode due = item.get(field);
                    assertThat(due == null || due.isNull() ? "" : due.asString())
                            .as(item.toString())
                            .doesNotStartWith("2026-09");
                }
            }
        }
    }

    /** The week's charges, the items whose attach choices the save-up month must not widen. */
    private static List<JsonNode> charges(JsonNode week) {
        List<JsonNode> found = new ArrayList<>();
        for (JsonNode step : week.get("steps")) {
            for (JsonNode item : step.get("items")) {
                if (item.get("itemKey").asString().startsWith("chg.")) {
                    found.add(item);
                }
            }
        }
        return found;
    }
}
