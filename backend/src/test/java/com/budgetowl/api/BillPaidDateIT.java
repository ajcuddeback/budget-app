package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * The day a one-tap "I paid it" is recorded on (docs/features/bills-and-income.md, UI, Bills).
 *
 * <p>At 23:00 UTC on Aug 31 it is Aug 31 in UTC−12 and Sep 1 in UTC+14, and nowhere else: the
 * server's own date is Aug 31, and a household in Sydney is already on the 1st. The clock is the
 * report tests' {@code MovableClock}, so this shares their Spring context.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
class BillPaidDateIT extends ApiTestBase {

    private static final Instant LAST_HOUR_OF_AUGUST = Instant.parse("2026-08-31T23:00:00Z");

    private static final String OCCURRENCE = "/occurrences/2026-08-28";

    @Autowired private ReportTestBase.MovableClock clock;

    @BeforeEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    @Test
    void the_devices_date_is_the_day_a_one_tap_payment_is_recorded_on() {
        ApiClient owner = seedHousehold().owner();
        UUID rent = rent(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        ApiResponse paid =
                owner.put(
                        "/api/bills/" + rent + OCCURRENCE,
                        "{\"status\":\"PAID\",\"today\":\"2026-09-01\"}");

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(paid.stringField("paidDate")).isEqualTo("2026-09-01");
    }

    @Test
    void without_the_devices_date_the_servers_is_used() {
        ApiClient owner = seedHousehold().owner();
        UUID rent = rent(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        ApiResponse paid = owner.put("/api/bills/" + rent + OCCURRENCE, "{\"status\":\"PAID\"}");

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(paid.stringField("paidDate")).isEqualTo("2026-08-31");
    }

    @Test
    void a_date_nobody_on_earth_is_living_in_is_refused_and_records_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID rent = rent(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        for (String nowhere : List.of("2026-08-30", "2026-09-02", "1899-12-31")) {
            ApiResponse refused =
                    owner.put(
                            "/api/bills/" + rent + OCCURRENCE,
                            "{\"status\":\"PAID\",\"today\":\"" + nowhere + "\"}");
            assertThat(refused.status()).as(nowhere + ": " + refused.body()).isEqualTo(400);
            assertThat(refused.body()).contains("\"field\":\"today\"");
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE bill_id = ?",
                                Integer.class,
                                rent))
                .isZero();
    }

    @Test
    void a_date_the_household_chose_is_kept_whatever_today_is() {
        ApiClient owner = seedHousehold().owner();
        UUID rent = rent(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        ApiResponse paid =
                owner.put(
                        "/api/bills/" + rent + OCCURRENCE,
                        "{\"status\":\"PAID\",\"paidDate\":\"2026-08-29\",\"today\":\"2026-09-01\"}");

        assertThat(paid.stringField("paidDate")).isEqualTo("2026-08-29");
    }

    private static UUID rent(ApiClient owner) {
        ApiResponse created =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Rent","expectedAmount":"1200.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":28}}
                        """);
        if (created.status() != 201) {
            throw new AssertionError("could not create a bill: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }
}
