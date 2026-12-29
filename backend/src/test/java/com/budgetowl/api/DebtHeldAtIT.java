package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A debt held at an account that is not a card is still counted in net worth (#176, G6). Net worth
 * counts a card's balance in place of the debt held at it, so a mortgage "held at" checking used to
 * vanish from net worth. The current clients offer cards only; the API accepts any of the
 * household's accounts (#176 review, L4: the API only grows, and an older phone lists them all),
 * and net worth counts the debt whatever it is held at.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"DebtService#update"},
        writers = {com.budgetowl.debt.service.DebtService.class})
class DebtHeldAtIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Test
    void an_older_phone_may_still_hold_a_debt_at_checking_and_it_stays_in_net_worth() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);

        ApiResponse created = owner.post("/api/debts", mortgage(checking));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.stringField("accountId")).isEqualTo(checking.toString());
        assertThat(new BigDecimal(owner.get("/api/net-worth").stringField("debts")))
                .as("still owed, so still in net worth")
                .isEqualByComparingTo("200000");
    }

    @Test
    void a_debt_held_at_checking_before_is_still_counted_and_keeps_its_account() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID mortgage = UUID.fromString(owner.post("/api/debts", mortgage(null)).stringField("id"));
        // What an older release let the form write: the mortgage "held at" the account it is
        // paid from.
        jdbc.update("UPDATE debts SET account_id = ? WHERE id = ?", checking, mortgage);

        ApiResponse worth = owner.get("/api/net-worth");
        assertThat(new BigDecimal(worth.stringField("debts")))
                .as("still owed, so still in net worth")
                .isEqualByComparingTo("200000");

        long version = owner.get("/api/debts/" + mortgage).numberField("version");
        ApiResponse renamed =
                owner.patch(
                        "/api/debts/" + mortgage,
                        "{\"name\":\"Home loan\",\"accountId\":\"%s\",\"version\":%d}"
                                .formatted(checking, version));
        assertThat(renamed.status()).as("an edit that keeps the account").isEqualTo(200);
        assertThat(renamed.stringField("accountId")).isEqualTo(checking.toString());

        UUID savings = createAccount(owner, "Savings", null);
        ApiResponse moved =
                owner.patch(
                        "/api/debts/" + mortgage,
                        "{\"accountId\":\"%s\",\"version\":%d}"
                                .formatted(savings, renamed.numberField("version")));
        assertThat(moved.status()).as("moving it to savings, as an older phone may").isEqualTo(200);
        assertThat(new BigDecimal(owner.get("/api/net-worth").stringField("debts")))
                .isEqualByComparingTo("200000");
    }

    @Test
    void a_viewer_cannot_hold_a_debt_anywhere() {
        Household home = seedHousehold();
        UUID card =
                UUID.fromString(
                        home.owner()
                                .post(
                                        "/api/accounts",
                                        "{\"name\":\"Visa\",\"type\":\"CREDIT_CARD\","
                                                + "\"currency\":\"GBP\",\"openingBalance\":\"0\"}")
                                .stringField("id"));

        assertThat(home.viewer().post("/api/debts", mortgage(card)).status()).isEqualTo(403);
    }

    private static String mortgage(UUID accountId) {
        return """
               {"name":"Mortgage","kind":"INSTALLMENT","type":"MORTGAGE","balance":"200000.00",
                "balanceDate":"%s","apr":"6","minimumPayment":"1800.00","accountId":%s}
               """
                .formatted(today(), accountId == null ? "null" : "\"" + accountId + "\"");
    }
}
