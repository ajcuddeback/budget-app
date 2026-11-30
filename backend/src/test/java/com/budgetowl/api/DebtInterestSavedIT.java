package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Interest saved where the baseline could mislead (docs/features/debt-plan.md, Interest saved, and
 * the two baselines): a debt with no rate, and a debt whose next payment is next month.
 *
 * <p>The clock is the report tests' {@code MovableClock}, fixed mid-month, so a bill on the 1st is
 * already behind it and the debt's next payment month is next month whatever day this runs.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
class DebtInterestSavedIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant MID_NOVEMBER = Instant.parse("2026-11-20T12:00:00Z");
    private static final String TODAY = "2026-11-20";

    @Autowired private ReportTestBase.MovableClock clock;

    // The clock is shared with every class that imports ReportClock, so a class that ran before
    // this
    // one may have left it on a past day. Seeding a household there writes invitations that expire
    // before the database's own now(), which the expiry CHECK refuses. Start each test at real
    // time.
    @BeforeEach
    @AfterEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    @Test
    void a_debt_with_no_extra_has_its_baseline_in_its_gone_by_month_and_saves_nothing()
            throws Exception {
        Household household = seedHousehold();
        clock.moveTo(MID_NOVEMBER);
        // Paid through a bill on the 1st: on the 20th its next payment is December 1, which is
        // where its own projection, Gone by, starts. The baseline used to start this month.
        UUID bill = bill(household, "Car payment", "200.00");
        UUID car = debt(household, "Car", "PERSONAL_LOAN", "5000.00", "6.000", "200.00", bill);

        JsonNode detail = JSON.readTree(household.owner().get("/api/debts/" + car).body());
        JsonNode saved = detail.get("interestSaved");

        assertThat(saved.get("reason").isNull()).as(saved.toString()).isTrue();
        assertThat(saved.get("baselinePayoffMonth").asString())
                .as("each debt at its own minimum clears when Gone by says")
                .isEqualTo(detail.get("debt").get("payoffMonth").asString());
        assertThat(new BigDecimal(saved.get("baselineInterest").asString()))
                .isEqualByComparingTo(detail.get("debt").get("totalInterestLeft").asString());
        assertThat(new BigDecimal(saved.get("saved").asString()))
                .as("nothing extra, nothing saved")
                .isEqualByComparingTo(BigDecimal.ZERO);
        // The plan's side is the plan's own date for it, "in your plan" on the same page. The
        // plan's month 1 is this month, and still plans November's payment, which the debt's own
        // projection puts behind it (Known gaps), so that date can be a month before Gone by.
        assertThat(saved.get("planPayoffMonth").asString())
                .isEqualTo(detail.get("debt").get("planPayoffMonth").asString());
        // The baseline's own lines start at its first payment month too.
        assertThat(detail.get("beforeAfter").get("baselineBalance").get(0).get("month").asString())
                .isEqualTo("2026-12");

        // The plan says the same of the same debt.
        JsonNode rung =
                JSON.readTree(household.owner().get("/api/debt-plan").body())
                        .get("currencies")
                        .get(0)
                        .get("selected")
                        .get("rungs")
                        .get(0);
        assertThat(rung.get("interestSaved").toString()).isEqualTo(saved.toString());
    }

    @Test
    void a_debt_with_no_rate_has_no_saving_and_the_totals_leave_it_out_and_say_so()
            throws Exception {
        Household household = seedHousehold();
        clock.moveTo(MID_NOVEMBER);
        UUID card = debt(household, "Card", "CREDIT_CARD", "4000.00", "21.000", "120.00", null);
        UUID loan = unknownRate(household);

        JsonNode loanDetail = JSON.readTree(household.owner().get("/api/debts/" + loan).body());
        assertThat(loanDetail.get("debt").get("aprDerivable").asBoolean()).isFalse();
        JsonNode loanSaved = loanDetail.get("interestSaved");
        assertThat(loanSaved.get("reason").asString()).isEqualTo("rate-unknown");
        assertThat(loanSaved.get("saved").isNull()).isTrue();
        assertThat(loanSaved.get("baselineInterest").isNull()).isTrue();
        assertThat(loanDetail.get("beforeAfter").isNull()).isTrue();

        JsonNode group =
                JSON.readTree(household.owner().get("/api/debt-plan").body())
                        .get("currencies")
                        .get(0);
        JsonNode cardSaved = null;
        for (JsonNode rung : group.get("selected").get("rungs")) {
            if (rung.get("debtId").asString().equals(loan.toString())) {
                assertThat(rung.get("interestSaved").get("reason").asString())
                        .isEqualTo("rate-unknown");
            } else {
                assertThat(rung.get("debtId").asString()).isEqualTo(card.toString());
                cardSaved = rung.get("interestSaved");
            }
        }
        assertThat(cardSaved).isNotNull();
        assertThat(cardSaved.get("excludedNoRate").asInt()).isZero();

        // The plan's total is the card's alone, and says it left one debt out.
        JsonNode total = group.get("interestSaved");
        assertThat(total.get("reason").isNull()).as(total.toString()).isTrue();
        assertThat(total.get("excludedNoRate").asInt()).isEqualTo(1);
        assertThat(total.get("baselineInterest").asString())
                .isEqualTo(cardSaved.get("baselineInterest").asString());
        assertThat(total.get("planInterest").asString())
                .isEqualTo(cardSaved.get("planInterest").asString());
        assertThat(total.get("baselinePayoffMonth").asString())
                .isEqualTo(cardSaved.get("baselinePayoffMonth").asString());
        assertThat(group.get("beforeAfter").isNull()).isFalse();

        // Its type's group has nothing else in it, so it has no saving at all, and says why.
        for (JsonNode type :
                JSON.readTree(household.owner().get("/api/debt-plan").body()).get("groups")) {
            JsonNode typeSaved = type.get("interestSaved");
            if (type.get("type").asString().equals("PERSONAL_LOAN")) {
                assertThat(typeSaved.get("reason").asString()).isEqualTo("rate-unknown");
                assertThat(typeSaved.get("excludedNoRate").asInt()).isEqualTo(1);
                assertThat(typeSaved.get("saved").isNull()).isTrue();
            } else {
                assertThat(typeSaved.get("excludedNoRate").asInt()).isZero();
                assertThat(typeSaved.get("saved").isNull()).isFalse();
            }
        }
    }

    // ------------------------------------------------------------------------------- helpers

    /**
     * An installment loan whose rate was solved from its payment and horizon, until a balance that
     * one payment clears at any rate under 1000% left no rate to solve for: {@code aprDerivable:
     * false}, ranked at 0% (debt-plan.md, Known gaps).
     */
    private UUID unknownRate(Household household) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Loan","kind":"INSTALLMENT","type":"PERSONAL_LOAN",
                                 "balance":"1200.00","balanceDate":"%s","minimumPayment":"100.00",
                                 "payment":"100.00","monthsLeft":12}
                                """
                                        .formatted(TODAY));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        UUID id = UUID.fromString(created.stringField("id"));
        // What a statement confirmed later says: 50 left, which 100 a month clears in month 1 at
        // every rate, so no rate gives the twelve months entered.
        jdbc.update("UPDATE debts SET anchor_balance = 50.0000 WHERE id = ?", id);
        return id;
    }

    private UUID debt(
            Household household,
            String name,
            String type,
            String balance,
            String apr,
            String minimum,
            UUID billId) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"%s","kind":"%s","type":"%s","balance":"%s",
                                 "balanceDate":"%s","apr":"%s","minimumPayment":"%s","billId":%s}
                                """
                                        .formatted(
                                                name,
                                                "CREDIT_CARD".equals(type)
                                                        ? "CREDIT_CARD"
                                                        : "INSTALLMENT",
                                                type,
                                                balance,
                                                TODAY,
                                                apr,
                                                minimum,
                                                billId == null ? "null" : "\"" + billId + "\""));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID bill(Household household, String name, String amount) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"%s","expectedAmount":"%s",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                                """
                                        .formatted(name, amount));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }
}
