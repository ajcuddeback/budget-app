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
}
