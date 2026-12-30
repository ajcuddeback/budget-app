package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Net worth history after a sale (#103): the days before the sale keep the asset, the days from it
 * do not, and the money it brought is in the account from the same day. Undoing the sale puts the
 * line back.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"AssetSaleService#sell"},
        writers = {com.budgetowl.asset.service.AssetSaleService.class})
class AssetSaleNetWorthHistoryIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Autowired private NetWorthHistoryJob job;

    @Test
    void a_sale_moves_the_asset_out_and_the_money_in_from_its_day_and_keeps_the_days_before() {
        Household household = seedHousehold();
        UUID home = createAsset(household.owner(), today().minusDays(60));
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        // History starts on the latest day any held account was created, so an account made today
        // would start it today. Say the account has been there for a while.
        jdbc.update(
                "UPDATE accounts SET created_at = now() - interval '70 days' WHERE id = ?",
                riverbank);
        UUID household_ = householdId();
        job.rebuildStale();
        LocalDate before = today().minusDays(30);
        LocalDate after = today().minusDays(5);
        Map<String, Object> pointBefore = point(household_, before);
        assertThat((BigDecimal) pointBefore.get("assets")).isEqualByComparingTo("410000");

        ApiResponse sold =
                household
                        .owner()
                        .post(
                                "/api/assets/" + home + "/sale",
                                "{\"date\":\"%s\",\"amount\":\"400000.00\",\"intoAccountId\":\"%s\"}"
                                        .formatted(today().minusDays(10), riverbank));
        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
        job.rebuildStale();

        // Before the sale: the home counts, and the account has not had the money.
        Map<String, Object> was = point(household_, before);
        assertThat((BigDecimal) was.get("assets")).isEqualByComparingTo("410000");
        assertThat((BigDecimal) was.get("accounts"))
                .isEqualByComparingTo((BigDecimal) pointBefore.get("accounts"));
        assertThat((BigDecimal) was.get("netWorth"))
                .isEqualByComparingTo(pointBefore.get("net_worth").toString());
        // From the sale: the home is gone and the money is in the account.
        Map<String, Object> now = point(household_, after);
        assertThat((BigDecimal) now.get("assets")).isEqualByComparingTo("0");
        assertThat(((BigDecimal) now.get("accounts")).subtract((BigDecimal) was.get("accounts")))
                .isEqualByComparingTo("400000");
        // The day of the sale itself already reads it.
        Map<String, Object> day = point(household_, today().minusDays(10));
        assertThat((BigDecimal) day.get("assets")).isEqualByComparingTo("0");

        // Undo it, and the line is back as it was.
        assertThat(household.owner().delete("/api/assets/" + home + "/sale").status())
                .isEqualTo(204);
        job.rebuildStale();
        Map<String, Object> restored = point(household_, after);
        assertThat((BigDecimal) restored.get("assets")).isEqualByComparingTo("410000");
        assertThat((BigDecimal) restored.get("accounts"))
                .isEqualByComparingTo((BigDecimal) was.get("accounts"));
    }

    private UUID createAsset(ApiClient owner, LocalDate valued) {
        ApiResponse created =
                owner.post(
                        "/api/assets",
                        """
                        {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
                         "valueAsOf":"%s","currency":"GBP"}
                        """
                                .formatted(valued));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID householdId() {
        return jdbc.queryForObject("SELECT id FROM households", UUID.class);
    }

    private Map<String, Object> point(UUID household, LocalDate day) {
        Map<String, Object> row =
                jdbc.queryForMap(
                        "SELECT net_worth, assets, accounts FROM net_worth_points"
                                + " WHERE household_id = ? AND day = ?",
                        household,
                        day);
        return Map.of(
                "net_worth", row.get("net_worth"),
                "netWorth", row.get("net_worth"),
                "assets", row.get("assets"),
                "accounts", row.get("accounts"));
    }
}
