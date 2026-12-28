package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.CoversMoneyWrites;
import com.budgetowl.api.NeedsYouCounts;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A card payment the bank paired by itself (ADR-0082) is asked about in Needs you when the card's
 * debt has a planned extra open that month (#172): Yes counts the extra toward it, Stop counting
 * this takes it back, and neither moves a balance. Over real HTTP, with the fake bank.
 */
@CoversMoneyWrites(
        value = {"CardPaymentExtras#answer"},
        writers = {com.budgetowl.card.service.CardPaymentExtras.class})
class CardExtraBankIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** A day back when it is still this month, so the planned extra can be for this month. */
    private static int back() {
        return LocalDate.now(ZoneOffset.UTC).getDayOfMonth() > 1 ? 1 : 0;
    }

    @Test
    void theBanksPairIsAskedAboutAndYesCountsAndStopCountingTakesItBack() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID card = account(owner, "Visa", "CREDIT_CARD", "-2000.00");
        bank("b1", "Everyday");
        bank("c1", "Card");
        UUID connection = connect(owner);
        listBankAccounts(owner, connection);
        ok(save(owner, connection, link("b1", checking, day(30)), link("c1", card, day(30))));
        ApiResponse added =
                owner.post(
                        "/api/accounts/" + card + "/debt",
                        "{\"minimumPayment\":\"50.00\",\"apr\":\"20.000\"}");
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        UUID debt = UUID.fromString(added.stringField("id"));
        String month = YearMonth.from(LocalDate.parse(day(back()))).toString();
        ApiResponse planned =
                owner.post(
                        "/api/debt-plan/planned-extras",
                        "{\"month\":\"%s\",\"amount\":\"1400.00\",\"debtId\":\"%s\"}"
                                .formatted(month, debt));
        assertThat(planned.status()).as(planned.body()).isEqualTo(201);
        UUID extra = UUID.fromString(planned.stringField("id"));

        bank("c1", "Card").row("p1", daysAgo(back()), "1400.00", "PAYMENT THANK YOU");
        bank("b1", "Everyday").row("o1", daysAgo(back()), "-1400.00", "VISA EPAYMENT");
        forgetQuota();
        ok(syncNow(owner, connection));
        BigDecimal cardAfterThePayment = accountBalance(owner, card);
        BigDecimal checkingAfterThePayment = accountBalance(owner, checking);

        JsonNode asks = cardExtras(owner);
        assertThat(asks).as("the bank paired it, so Needs you asks").hasSize(1);
        assertThat(NeedsYouCounts.assertSummaryMatchesReads(owner).get("cardExtraAsks").asLong())
                .isEqualTo(1);
        JsonNode ask = asks.get(0);
        assertThat(ask.get("countExtra").get("amount").asString())
                .as("the payment less the month's minimum")
                .isEqualTo("1350.0000");
        String transfer = ask.get("transferGroupId").asString();
        ApiResponse yes =
                owner.post(
                        "/api/card-payments/" + transfer + "/count-extra",
                        "{\"count\":true,\"plannedExtraId\":\"%s\",\"amount\":\"1350.0000\"}"
                                .formatted(extra));

        assertThat(yes.status()).as(yes.body()).isEqualTo(204);
        assertThat(paid(owner, extra)).isEqualTo("1350.0000");
        assertThat(accountBalance(owner, card)).isEqualByComparingTo(cardAfterThePayment);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingAfterThePayment);
        assertThat(cardExtras(owner)).isEmpty();

        ApiResponse stop = owner.delete("/api/card-payments/" + transfer + "/count-extra");

        assertThat(stop.status()).as(stop.body()).isEqualTo(204);
        assertThat(paid(owner, extra)).as("back to before").isEqualTo("0.0000");
        assertThat(accountBalance(owner, card)).isEqualByComparingTo(cardAfterThePayment);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingAfterThePayment);
        assertThat(cardExtras(owner)).as("not asked again").isEmpty();
    }

    private UUID account(ApiClient client, String name, String type, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s"}
                        """
                                .formatted(name, type, opening));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private static JsonNode cardExtras(ApiClient client) {
        return JSON.readTree(ok(client.get("/api/bill-matches")).body()).get("cardExtras");
    }

    private static String paid(ApiClient client, UUID extra) {
        for (JsonNode row :
                JSON.readTree(ok(client.get("/api/debt-plan/planned-extras")).body())
                        .get("content")) {
            if (row.get("id").asString().equals(extra.toString())) {
                return row.get("paid").asString();
            }
        }
        throw new AssertionError("no planned extra " + extra);
    }
}
