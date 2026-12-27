package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * A debt kept by hand assumes its minimum in every month since the anchor that has no logged
 * payment, before the last payment as well as after it (#176, G9): one extra payment logged months
 * later no longer makes the balance jump up.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
class DebtEstimateGapIT extends ApiTestBase {

    @Autowired private ReportTestBase.MovableClock clock;

    @BeforeEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    /** Members are invited at the real time, then the household's day is the end of April. */
    private ApiClient householdAtTheEndOfApril() {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-04-30T12:00:00Z"));
        return owner;
    }

    @Test
    void paying_aprils_minimum_after_two_missed_months_does_not_make_the_balance_jump_up() {
        ApiClient owner = householdAtTheEndOfApril();
        UUID mortgage = mortgageAnchoredOn(owner, "2026-01-03");
        BigDecimal before = balance(owner, mortgage);
        ApiResponse estimated = owner.get("/api/debts/" + mortgage);
        assertThat(estimated.numberField("estimatedMonths")).as("Feb, Mar, Apr").isEqualTo(3L);

        ApiResponse logged =
                owner.post(
                        "/api/debts/" + mortgage + "/payments",
                        "{\"paidDate\":\"2026-04-20\",\"amount\":\"1800.00\"}");
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);

        ApiResponse after = owner.get("/api/debts/" + mortgage);
        assertThat(after.numberField("estimatedMonths"))
                .as("Feb and Mar have no payment; April has one")
                .isEqualTo(2L);
        // Before #176 only April counted: 200,000 less April's principal, about 199,200.
        assertThat(new BigDecimal(after.stringField("balance")))
                .as("April's payment stands in for April's assumed minimum, and no more")
                .isCloseTo(before, org.assertj.core.data.Offset.offset(new BigDecimal("50")));
    }

    @Test
    void a_household_that_logs_every_month_assumes_nothing() {
        ApiClient owner = householdAtTheEndOfApril();
        UUID mortgage = mortgageAnchoredOn(owner, "2026-01-03");
        for (String day : new String[] {"2026-02-03", "2026-03-03", "2026-04-03"}) {
            ApiResponse logged =
                    owner.post(
                            "/api/debts/" + mortgage + "/payments",
                            "{\"paidDate\":\"%s\",\"amount\":\"1800.00\"}".formatted(day));
            assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        }

        ApiResponse read = owner.get("/api/debts/" + mortgage);

        assertThat(read.numberField("estimatedMonths")).isZero();
        assertThat(read.stringField("balanceSource")).isNotEqualTo("ESTIMATED");
    }

    private static UUID mortgageAnchoredOn(ApiClient owner, String day) {
        ApiResponse made =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Mortgage","kind":"INSTALLMENT","type":"MORTGAGE",
                         "balance":"200000.00","balanceDate":"%s","apr":"6",
                         "minimumPayment":"1800.00"}
                        """
                                .formatted(day));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private static BigDecimal balance(ApiClient owner, UUID debt) {
        return new BigDecimal(owner.get("/api/debts/" + debt).stringField("balance"));
    }
}
