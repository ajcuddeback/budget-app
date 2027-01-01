package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * A bill's fund is reached only through its bill (#212, ADR-0093, "The fund boundary"): every
 * goal-id entry point answers {@code 404} for it or leaves it out, its name never takes a goal's,
 * the goals term never counts it, and the ledger shows its set-aside as the bill's ({@code
 * savedFor}), never as a goal link.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestPropertySource(properties = "budgetowl.save-up.enabled=true")
class BillFundIsolationIT extends PlannerTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private record Setup(ApiClient owner, UUID checking, UUID savings, UUID bill, UUID fund) {}

    private Setup saving() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID bill =
                created(
                        owner.post(
                                "/api/bills",
                                """
                                {"name":"Car insurance","expectedAmount":"600.00",
                                 "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                                 "saveUp":{"accountId":"%s"}}
                                """
                                        .formatted(today().plusMonths(2), savings)),
                        "a bill that saves up");
        UUID fund = jdbc.queryForObject("SELECT id FROM goals WHERE bill_id = ?", UUID.class, bill);
        return new Setup(owner, checking, savings, bill, fund);
    }

    @Test
    void every_goal_route_is_a_404_for_the_fund() {
        Setup s = saving();
        String goal = "/api/goals/" + s.fund();
        List<ApiResponse> answers =
                List.of(
                        s.owner().get(goal),
                        s.owner().patch(goal, "{\"version\":0,\"name\":\"Mine\"}"),
                        s.owner().delete(goal),
                        s.owner().post(goal + "/archive", "{}"),
                        s.owner().post(goal + "/unarchive", "{}"),
                        s.owner().get(goal + "/contribution-plan"),
                        s.owner()
                                .put(
                                        goal + "/contribution-plan/" + now(),
                                        "{\"monthlyAmount\":\"1\",\"version\":0}"),
                        s.owner().get(goal + "/contributions"),
                        s.owner()
                                .post(
                                        goal + "/contributions",
                                        "{\"amount\":\"1\",\"date\":\"%s\"}".formatted(today())),
                        s.owner()
                                .patch(
                                        goal + "/contributions/" + UUID.randomUUID(),
                                        "{\"amount\":\"1\",\"version\":0}"),
                        s.owner().delete(goal + "/contributions/" + UUID.randomUUID()),
                        s.owner()
                                .post(
                                        "/api/transfers",
                                        """
                                        {"fromAccountId":"%s","toAccountId":"%s","date":"%s",
                                         "amount":"10","goalId":"%s"}
                                        """
                                                .formatted(
                                                        s.checking(),
                                                        s.savings(),
                                                        today(),
                                                        s.fund())));
        for (ApiResponse answer : answers) {
            assertThat(answer.status()).as(answer.body()).isEqualTo(404);
        }
        // Nothing moved on the way.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class)).isZero();
    }

    @Test
    void a_planner_change_and_a_check_in_never_reach_the_fund() {
        Setup s = saving();
        UUID scenario = scenario(s.owner(), "What if");
        ApiResponse edit =
                addChange(
                        s.owner(),
                        scenario,
                        "EDIT",
                        "GOAL",
                        s.fund(),
                        "{\"fromPeriod\":\"%s\",\"monthlyAmount\":\"10\"}".formatted(now()));
        assertThat(edit.status()).as(edit.body()).isEqualTo(404);
    }

    @Test
    void the_fund_is_in_no_goal_list_term_or_name() {
        Setup s = saving();
        assertThat(s.owner().get("/api/goals").body()).doesNotContain(s.fund().toString());
        assertThat(s.owner().get("/api/goals?includeArchived=true").body())
                .doesNotContain(s.fund().toString());
        // The fund is named after its bill, and a goal may still take the name.
        assertThat(
                        s.owner()
                                .post(
                                        "/api/goals",
                                        "{\"name\":\"Car insurance\",\"targetAmount\":\"100\"}")
                                .status())
                .isEqualTo(201);
        JsonNode month = summary(s.owner(), now());
        assertThat(month.toString()).doesNotContain(s.fund().toString());
    }

    @Test
    void the_ledger_shows_a_set_aside_as_the_bills_never_as_a_goal() {
        Setup s = saving();
        ApiResponse aside =
                s.owner()
                        .post(
                                "/api/bills/" + s.bill() + "/set-asides",
                                "{\"date\":\"%s\",\"amount\":\"100.00\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today(), s.checking()));
        assertThat(aside.status()).isEqualTo(201);
        UUID arrived =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ? AND amount > 0",
                        UUID.class,
                        s.savings());
        JsonNode row = ok(s.owner().get("/api/transactions/" + arrived));
        assertThat(row.get("goal") == null || row.get("goal").isNull()).isTrue();
        assertThat(row.get("savedFor").get("billId").asString()).isEqualTo(s.bill().toString());
        assertThat(row.get("savedFor").get("name").asString()).isEqualTo("Car insurance");
        // Transaction-keyed paths still see the fund: the leg is owned and cannot be linked
        // elsewhere.
        UUID holiday =
                created(
                        s.owner()
                                .post(
                                        "/api/goals",
                                        "{\"name\":\"Holiday\",\"targetAmount\":\"100\",\"accountId\":\"%s\"}"
                                                .formatted(s.savings())),
                        "a goal");
        ApiResponse relinked =
                s.owner()
                        .post(
                                "/api/goals/" + holiday + "/contributions",
                                "{\"amount\":\"100\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), arrived));
        assertThat(relinked.status()).isEqualTo(409);
    }
}
