package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * With {@code budgetowl.save-up.enabled} off, as every instance runs until the feature ships
 * (#212): no bill can be switched on, the clients are told not to offer it, and every write that
 * would move money for one is refused, so nothing half-built is reachable.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SaveUpFlagOffIT extends PlannerTestBase {

    @Test
    void the_switch_and_every_save_up_write_are_refused_and_not_offered() {
        ApiClient owner = seedHousehold().owner();
        UUID savings = createAccount(owner, "Savings", null);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        ApiResponse on =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Car insurance","expectedAmount":"600.00",
                         "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                         "saveUp":{"accountId":"%s"}}
                        """
                                .formatted(today, savings));
        assertThat(on.status()).isEqualTo(400);
        assertThat(on.body()).contains("save-up-unavailable");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills", Long.class)).isZero();

        ApiResponse list = owner.get("/api/bills?period=" + now());
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body()).doesNotContain("saveUpOffered");

        UUID bill =
                bill(
                        owner,
                        "Water",
                        "120.00",
                        "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"%s\"}".formatted(today));
        ApiResponse aside =
                owner.post(
                        "/api/bills/" + bill + "/set-asides",
                        "{\"date\":\"%s\",\"amount\":\"10\",\"fromAccountId\":\"%s\"}"
                                .formatted(today, savings));
        assertThat(aside.status()).isEqualTo(400);
        assertThat(aside.body()).contains("save-up-unavailable");
        ApiResponse move =
                owner.post(
                        "/api/bills/" + bill + "/occurrences/" + today + "/move-from-savings",
                        "{}");
        assertThat(move.status()).isEqualTo(400);
        assertThat(move.body()).contains("save-up-unavailable");
    }

    @Test
    void a_fund_from_when_the_flag_was_on_is_never_offered_in_the_check_in() {
        // N4: with the flag off completion records nothing, so step 3 offers nothing either.
        ApiClient owner = seedHousehold().owner();
        UUID savings = createAccount(owner, "Savings", null);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        UUID bill =
                bill(
                        owner,
                        "Car insurance",
                        "600.00",
                        "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"%s\"}"
                                .formatted(today.plusMonths(2)));
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM bills WHERE id = ?", UUID.class, bill);
        UUID fund = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO goals (id, household_id, name, currency, target_amount,"
                        + " starting_amount, account_id, bill_id, saving_from) VALUES"
                        + " (?, ?, 'Car insurance', 'GBP', 600, 0, ?, ?, ?)",
                fund,
                household,
                savings,
                bill,
                today.withDayOfMonth(1));
        jdbc.update(
                "INSERT INTO goal_contribution_steps (id, household_id, goal_id, from_period,"
                        + " monthly_amount) VALUES (gen_random_uuid(), ?, ?, ?, 200)",
                household,
                fund,
                today.withDayOfMonth(1));
        String week = "/api/check-ins/" + com.budgetowl.checkin.domain.IsoWeek.containing(today);

        ApiResponse started = owner.put(week, null);
        assertThat(started.status()).as(started.body()).isIn(200, 201);
        ApiResponse read = owner.get(week);
        assertThat(read.status()).isEqualTo(200);
        assertThat(read.body()).doesNotContain("saveUps").doesNotContain("save." + bill);
        assertThat(
                        owner.put(
                                        week
                                                + "/answers/save."
                                                + bill
                                                + "."
                                                + today.toString().substring(0, 7),
                                        "{\"choice\":\"LEAVE\"}")
                                .status())
                .isEqualTo(404);
    }
}
