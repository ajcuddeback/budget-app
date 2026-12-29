package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Debts grouped by type, each with its own debt-free month (docs/features/debt-plan.md, Groups by
 * type). A reading of the one ladder: it never changes the order or a payment.
 */
class DebtTypeGroupsIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    @Test
    void each_type_the_household_has_gets_its_own_debt_free_month_soonest_first() throws Exception {
        Household household = seedHousehold();
        debt(household, "Visa", "CREDIT_CARD", "3000.00", "24.000", "90.00");
        debt(household, "Store card", "CREDIT_CARD", "800.00", "29.000", "25.00");
        debt(household, "Wedding loan", "PERSONAL_LOAN", "4000.00", "11.000", "150.00");
        debt(household, "Mortgage", "MORTGAGE", "150000.00", "5.000", "900.00");
        UUID car = debt(household, "Car", "CAR_LOAN", "500.00", "6.000", "100.00");
        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/debts/" + car + "/payments",
                                "{\"paidDate\":\"" + today() + "\",\"amount\":\"510.00\"}");
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        long version = household.owner().get("/api/debt-plan").numberField("version");
        household
                .owner()
                .put(
                        "/api/debt-plan",
                        "{\"strategy\":\"AVALANCHE\",\"extraAmount\":\"300.00\",\"version\":"
                                + version
                                + "}");

        JsonNode plan = JSON.readTree(household.owner().get("/api/debt-plan").body());
        JsonNode selected = plan.get("currencies").get(0).get("selected");
        Map<String, YearMonth> latestByType = new HashMap<>();
        List<String> order = new ArrayList<>();
        for (JsonNode rung : selected.get("rungs")) {
            order.add(rung.get("name").asString());
            YearMonth clears = YearMonth.parse(rung.get("payoffMonth").asString());
            latestByType.merge(rung.get("type").asString(), clears, (a, b) -> a.isAfter(b) ? a : b);
        }
        // Grouping changes nothing: the order is avalanche's, by rate.
        assertThat(order).containsExactly("Store card", "Visa", "Wedding loan", "Mortgage");

        List<String> types = new ArrayList<>();
        YearMonth previous = null;
        for (JsonNode group : plan.get("groups")) {
            String type = group.get("type").asString();
            types.add(type);
            if (type.equals("CAR_LOAN")) {
                assertThat(group.get("debtFreeMonth").isNull()).isTrue();
                assertThat(group.get("paidOffMonth").asString())
                        .isEqualTo(YearMonth.from(LocalDate.parse(today())).toString());
                continue;
            }
            YearMonth debtFree = YearMonth.parse(group.get("debtFreeMonth").asString());
            assertThat(debtFree).as(type).isEqualTo(latestByType.get(type));
            if (previous != null) {
                assertThat(debtFree).isAfterOrEqualTo(previous);
            }
            previous = debtFree;
        }
        assertThat(types).containsExactly("CAR_LOAN", "CREDIT_CARD", "PERSONAL_LOAN", "MORTGAGE");
        JsonNode cards = plan.get("groups").get(1);
        assertThat(cards.get("debtCount").asInt()).isEqualTo(2);
        assertThat(cards.get("owed").asString()).isEqualTo("3800.0000");
        assertThat(cards.get("series").size()).isPositive();
        // The headline stays: the plan's own debt-free month is the latest group's.
        assertThat(selected.get("debtFreeMonth").asString()).isEqualTo(previous.toString());
    }

    @Test
    void a_viewer_reads_the_groups_and_a_household_with_no_debt_has_none() throws Exception {
        Household household = seedHousehold();
        assertThat(JSON.readTree(household.viewer().get("/api/debt-plan").body()).get("groups"))
                .isEmpty();
        debt(household, "Visa", "CREDIT_CARD", "3000.00", "24.000", "90.00");

        ApiResponse viewer = household.viewer().get("/api/debt-plan");

        assertThat(viewer.status()).isEqualTo(200);
        assertThat(JSON.readTree(viewer.body()).get("groups")).hasSize(1);
    }

    private UUID debt(
            Household household,
            String name,
            String type,
            String balance,
            String apr,
            String minimum) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"%s","kind":"%s","type":"%s","balance":"%s",
                                 "balanceDate":"%s","apr":"%s","minimumPayment":"%s"}
                                """
                                        .formatted(
                                                name,
                                                "CREDIT_CARD".equals(type)
                                                        ? "CREDIT_CARD"
                                                        : "INSTALLMENT",
                                                type,
                                                balance,
                                                today(),
                                                apr,
                                                minimum));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }
}
