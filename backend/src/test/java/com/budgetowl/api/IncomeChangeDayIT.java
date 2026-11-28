package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * The day an undated pay change or retirement takes effect on (docs/features/bills-and-income.md).
 *
 * <p>At 23:00 UTC on Aug 31 the server's date is Aug 31 and a household in Sydney is on Sep 1, as
 * in {@code BillPaidDateIT}, whose clock and Spring context this shares. The salary is paid on the
 * 31st, so the two readings of "today" disagree about the August paycheck.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
class IncomeChangeDayIT extends ApiTestBase {

    private static final Instant LAST_HOUR_OF_AUGUST = Instant.parse("2026-08-31T23:00:00Z");

    @Autowired private ReportTestBase.MovableClock clock;

    @BeforeEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    @Test
    void a_raise_sent_with_the_devices_date_leaves_the_servers_today_alone() {
        ApiClient owner = seedHousehold().owner();
        UUID salary = salary(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        ApiResponse raised =
                patch(owner, salary, "\"amount\":\"1200.00\",\"today\":\"2026-09-01\"");

        assertThat(raised.status()).as(raised.body()).isEqualTo(200);
        assertThat(expected(owner, salary, "2026-08")).isEqualTo("1000.0000");
        assertThat(expected(owner, salary, "2026-09")).isEqualTo("1200.0000");
    }

    @Test
    void without_the_devices_date_the_servers_is_used() {
        ApiClient owner = seedHousehold().owner();
        UUID salary = salary(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        assertThat(patch(owner, salary, "\"amount\":\"1200.00\"").status()).isEqualTo(200);
        assertThat(expected(owner, salary, "2026-08")).isEqualTo("1200.0000");

        ApiResponse retired = patch(owner, salary, "\"active\":false");
        assertThat(retired.stringField("endDate")).isEqualTo("2026-08-31");
    }

    @Test
    void retiring_with_the_devices_date_ends_on_it() {
        ApiClient owner = seedHousehold().owner();
        UUID salary = salary(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        ApiResponse retired = patch(owner, salary, "\"active\":false,\"today\":\"2026-09-01\"");

        assertThat(retired.status()).as(retired.body()).isEqualTo(200);
        assertThat(retired.stringField("endDate")).isEqualTo("2026-09-01");
    }

    @Test
    void a_date_nobody_on_earth_is_living_in_is_refused() {
        ApiClient owner = seedHousehold().owner();
        UUID salary = salary(owner);
        clock.moveTo(LAST_HOUR_OF_AUGUST);

        ApiResponse refused =
                patch(owner, salary, "\"amount\":\"1200.00\",\"today\":\"2026-09-02\"");

        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"today\"");
        assertThat(expected(owner, salary, "2026-08")).isEqualTo("1000.0000");
    }

    private static UUID salary(ApiClient owner) {
        ApiResponse created =
                owner.post(
                        "/api/income",
                        "{\"name\":\"Salary\",\"amount\":\"1000.00\","
                                + "\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":31}}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static ApiResponse patch(ApiClient owner, UUID id, String fields) {
        long version = owner.get("/api/income/" + id + "?period=2026-08").numberField("version");
        return owner.patch("/api/income/" + id, "{" + fields + ",\"version\":" + version + "}");
    }

    private static String expected(ApiClient owner, UUID id, String period) {
        return owner.get("/api/income/" + id + "?period=" + period)
                .stringField("expectedForPeriod");
    }
}
