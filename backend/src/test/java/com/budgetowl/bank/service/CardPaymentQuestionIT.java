package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.CoversMoneyWrites;
import com.budgetowl.api.NeedsYouCounts;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Was this a payment to {card}?" (#176, G11 and AG4): a synced row out of checking that reads as a
 * card payment, for a card the household keeps by hand. Asked in Needs you, never decided; Yes is
 * Pay a card with the bank's row, and its undo leaves the row; No stops asking.
 */
@CoversMoneyWrites(
        value = "CardPaymentQuestions#pay",
        writers = com.budgetowl.bankpair.service.CardPaymentQuestions.class)
class CardPaymentQuestionIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired PlatformTransactionManager transactionManager;

    private record World(Household home, UUID connection, UUID checking, UUID card) {}

    /**
     * Checking linked to the bank, and a card typed by hand with a 900 purchase: the card's bank is
     * not connected.
     */
    private World world() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID card = account(home.owner(), "US Bank", "CREDIT_CARD", "0.00");
        createTransaction(home.owner(), card, day(20), "-900.00", null);
        bank("b1", "Everyday");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, link("b1", checking, day(30))));
        return new World(home, connection, checking, card);
    }

    private void sync(World world) {
        forgetQuota();
        ok(syncNow(world.home().owner(), world.connection()));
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

    private UUID rowIn(UUID account, String externalTail) {
        return jdbc.queryForObject(
                "SELECT id FROM transactions WHERE account_id = ? AND note LIKE ?",
                UUID.class,
                account,
                "%" + externalTail);
    }

    private static JsonNode asks(ApiClient client) {
        return JSON.readTree(ok(client.get("/api/bill-matches")).body()).get("cardPaymentAsks");
    }

    private static BigDecimal unpaid(ApiClient client, UUID card) {
        return new BigDecimal(
                JSON.readTree(ok(client.get("/api/accounts/" + card + "/card")).body())
                        .get("unpaidTotal")
                        .asString());
    }

    /** A second household with a card kept by hand and a synced card payment, by plain SQL. */
    private record Theirs(UUID card, UUID row) {}

    private Theirs theirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID checking = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        // One transaction: a household must have its owner by the time it commits.
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency) VALUES (?, 'Hopper', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                                            + " VALUES (?, ?, 'Theirs', 'CHECKING', 'GBP', 5000.0000),"
                                            + " (?, ?, 'Their card', 'CREDIT_CARD', 'GBP', 0)",
                                    checking,
                                    household,
                                    card,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                                            + " external_id) VALUES (?, ?, ?, CURRENT_DATE - 2, -900.0000, 'CLEARED',"
                                            + " ?)",
                                    row,
                                    household,
                                    checking,
                                    "sfin1:" + "9".repeat(64));
                        });
        return new Theirs(card, row);
    }

    @Test
    void a_synced_card_payment_to_a_card_kept_by_hand_is_asked_and_yes_pays_the_card_once() {
        World world = world();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-900.00", "US BANK ONLINE PMT");
        sync(world);
        UUID row = rowIn(world.checking(), "o1");
        BigDecimal checking = accountBalance(world.home().owner(), world.checking());

        JsonNode asked = asks(world.home().viewer());
        assertThat(asked).as("a viewer reads the question").hasSize(1);
        assertThat(
                        NeedsYouCounts.assertSummaryMatchesReads(world.home().viewer())
                                .get("cardPaymentAsks")
                                .asLong())
                .isEqualTo(1);
        JsonNode ask = asked.get(0);
        assertThat(ask.get("transactionId").asString()).isEqualTo(row.toString());
        assertThat(new BigDecimal(ask.get("amount").asString())).isEqualByComparingTo("900");
        assertThat(ask.get("accountName").asString()).isEqualTo("Checking");
        assertThat(ask.get("cards")).hasSize(1);
        assertThat(ask.get("cards").get(0).get("cardName").asString()).isEqualTo("US Bank");

        ApiResponse viewer =
                world.home()
                        .viewer()
                        .post(
                                "/api/card-payments/from-row/" + row,
                                "{\"cardId\":\"%s\"}".formatted(world.card()));
        assertThat(viewer.status()).isEqualTo(403);

        ApiResponse yes =
                world.home()
                        .owner()
                        .post(
                                "/api/card-payments/from-row/" + row,
                                "{\"cardId\":\"%s\"}".formatted(world.card()));
        assertThat(yes.status()).as(yes.body()).isEqualTo(201);
        String group = JSON.readTree(yes.body()).at("/payments/0/transferGroupId").asString();

        assertThat(accountBalance(world.home().owner(), world.checking()))
                .as("the bank's row is the money that left: checking is debited once")
                .isEqualByComparingTo(checking);
        assertThat(accountBalance(world.home().owner(), world.card()))
                .as("the card is paid")
                .isEqualByComparingTo("0.00");
        assertThat(unpaid(world.home().owner(), world.card())).isEqualByComparingTo("0");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions WHERE id = ?",
                                UUID.class,
                                row))
                .as("the row is the leaving leg, not spending")
                .hasToString(group);
        assertThat(asks(world.home().owner())).as("asked once").isEmpty();

        ApiResponse again =
                world.home()
                        .owner()
                        .post(
                                "/api/card-payments/from-row/" + row,
                                "{\"cardId\":\"%s\"}".formatted(world.card()));
        assertThat(again.status()).as("a repeat records nothing").isEqualTo(409);

        // Undo is Pay a card's: the card owes again, the bank's row stays in checking.
        ApiResponse undone = world.home().owner().delete("/api/transfers/" + group);
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(accountBalance(world.home().owner(), world.checking()))
                .isEqualByComparingTo(checking);
        assertThat(accountBalance(world.home().owner(), world.card()))
                .isEqualByComparingTo("-900.00");
        assertThat(unpaid(world.home().owner(), world.card())).isEqualByComparingTo("900");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id = ?", Long.class, row))
                .as("the bank's row was never deleted")
                .isEqualTo(1);
    }

    @Test
    void a_banks_own_card_payment_line_naming_only_the_card_is_asked_about_too() {
        // 2026-12-30: "ACH: NORTHBANK CREDIT CRD" carries no payment word, so before it sat in
        // Needs a
        // category and counted as spending, with nothing asked.
        World world = world();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-184.20", "ACH: NORTHBANK CREDIT CRD");
        bank("b1", "Everyday").row("o2", daysAgo(2), "-4.20", "Corner Cafe");
        sync(world);
        UUID row = rowIn(world.checking(), "o1");

        JsonNode asked = asks(world.home().owner());
        assertThat(asked).hasSize(1);
        assertThat(asked.get(0).get("transactionId").asString()).isEqualTo(row.toString());
        assertThat(asked.get(0).get("cards").get(0).get("cardName").asString())
                .isEqualTo("US Bank");
        assertThat(accountBalance(world.home().owner(), world.checking()))
                .isEqualByComparingTo("-88.40");
    }

    @Test
    void no_stops_asking_and_moves_nothing() {
        World world = world();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-900.00", "US BANK ONLINE PMT");
        sync(world);
        UUID row = rowIn(world.checking(), "o1");
        BigDecimal checking = accountBalance(world.home().owner(), world.checking());

        ApiResponse no =
                world.home()
                        .member()
                        .post("/api/card-payments/from-row/" + row + "/not-a-card-payment", "{}");
        assertThat(no.status()).as(no.body()).isEqualTo(204);

        assertThat(asks(world.home().owner())).isEmpty();
        assertThat(accountBalance(world.home().owner(), world.checking()))
                .isEqualByComparingTo(checking);
        assertThat(accountBalance(world.home().owner(), world.card()))
                .isEqualByComparingTo("-900.00");
        ApiResponse again =
                world.home()
                        .owner()
                        .post("/api/card-payments/from-row/" + row + "/not-a-card-payment", "{}");
        assertThat(again.status()).isEqualTo(409);
    }

    @Test
    void
            a_row_that_does_not_read_as_a_card_payment_or_with_no_open_card_kept_by_hand_is_not_asked() {
        World world = world();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-900.00", "TESCO STORES");
        bank("b1", "Everyday").row("o2", daysAgo(2), "-45.00", "US BANK REFUND PAYMENT");
        sync(world);
        assertThat(asks(world.home().owner())).isEmpty();

        bank("b1", "Everyday").row("o3", daysAgo(1), "-900.00", "US BANK ONLINE PMT");
        jdbc.update("UPDATE accounts SET archived = true WHERE id = ?", world.card());
        sync(world);
        assertThat(asks(world.home().owner()))
                .as("no open card kept by hand: nothing to ask")
                .isEmpty();
    }

    @Test
    void another_households_row_or_card_is_404_and_an_unasked_row_409() {
        World world = world();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-900.00", "US BANK ONLINE PMT");
        sync(world);
        UUID row = rowIn(world.checking(), "o1");
        Theirs theirs = theirs();

        assertThat(
                        world.home()
                                .owner()
                                .post(
                                        "/api/card-payments/from-row/" + theirs.row(),
                                        "{\"cardId\":\"%s\"}".formatted(world.card()))
                                .status())
                .as("another household's row")
                .isEqualTo(404);
        assertThat(
                        world.home()
                                .owner()
                                .post(
                                        "/api/card-payments/from-row/"
                                                + theirs.row()
                                                + "/not-a-card-payment",
                                        "{}")
                                .status())
                .isEqualTo(404);
        UUID theirCard = theirs.card();
        assertThat(
                        world.home()
                                .owner()
                                .post(
                                        "/api/card-payments/from-row/" + row,
                                        "{\"cardId\":\"%s\"}".formatted(theirCard))
                                .status())
                .as("a card of another household")
                .isEqualTo(404);
        assertThat(
                        world.home()
                                .owner()
                                .post(
                                        "/api/card-payments/from-row/" + row,
                                        "{\"cardId\":\"%s\"}".formatted(world.checking()))
                                .status())
                .as("not a card it offers")
                .isEqualTo(409);
        UUID typed =
                createTransaction(world.home().owner(), world.checking(), day(1), "-10.00", null);
        assertThat(
                        world.home()
                                .owner()
                                .post(
                                        "/api/card-payments/from-row/" + typed,
                                        "{\"cardId\":\"%s\"}".formatted(world.card()))
                                .status())
                .as("a typed row is never asked about")
                .isEqualTo(409);
        assertThat(world.home().owner().post("/api/card-payments/from-row/" + row, "{}").status())
                .isEqualTo(400);
        assertThat(asks(world.home().owner())).hasSize(1);
        assertThat(accountBalance(world.home().owner(), world.card()))
                .isEqualByComparingTo("-900.00");
    }
}
