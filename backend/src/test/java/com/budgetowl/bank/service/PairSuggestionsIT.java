package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The hand pairing's suggestions for a synced row ({@code GET
 * /api/bank-pairs/rows/{id}/suggestions}, rule 12 as amended by ADR-0082 on 2026-12-30): equal and
 * opposite synced rows in another account, nearest date first. Suggests only; values invented.
 */
class PairSuggestionsIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired PlatformTransactionManager transactionManager;

    private record World(Household home, UUID connection, UUID savings, UUID checking, UUID card) {}

    private World world() {
        Household home = seedHousehold();
        UUID savings = createAccount(home.owner(), "Joint Savings", null);
        UUID checking = createAccount(home.owner(), "Joint Checking", null);
        ApiResponse card =
                home.owner()
                        .post(
                                "/api/accounts",
                                """
                                {"name":"Northbank Card","type":"CREDIT_CARD","currency":"GBP",
                                 "openingBalance":"0.00"}
                                """);
        assertThat(card.status()).as(card.body()).isEqualTo(201);
        UUID cardId = UUID.fromString(card.stringField("id"));
        bank("s1", "Saver");
        bank("k1", "Everyday");
        bank("c1", "Card");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        link("s1", savings, day(30)),
                        link("k1", checking, day(30)),
                        link("c1", cardId, day(30))));
        return new World(home, connection, savings, checking, cardId);
    }

    private UUID rowIn(UUID account, String externalTail) {
        return jdbc.queryForObject(
                "SELECT id FROM transactions WHERE account_id = ? AND note LIKE ?",
                UUID.class,
                account,
                "%" + externalTail);
    }

    private static List<String> suggested(ApiClient client, UUID row) {
        JsonNode body =
                JSON.readTree(
                        ok(client.get("/api/bank-pairs/rows/" + row + "/suggestions")).body());
        List<String> ids = new ArrayList<>();
        body.get("suggestions").forEach(one -> ids.add(one.get("id").asString()));
        return ids;
    }

    @Test
    void theExactOtherHalfIsFirstThenFurtherOnesAndNothingThatCouldNeverPair() {
        World world = world();
        // Two equal deposits within the window, so the matcher asks rather than pairs: the hand
        // path is where the person goes.
        bank("s1", "Saver").row("o1", daysAgo(14), "-612.40", "Overdraft to Joint Checking");
        bank("k1", "Everyday").row("i1", daysAgo(14), "612.40", "From Joint Savings");
        bank("c1", "Card").row("i2", daysAgo(12), "612.40", "THANK YOU");
        // Further out, still equal and opposite.
        bank("k1", "Everyday").row("i3", daysAgo(3), "612.40", "From Joint Savings");
        // Never a partner: the same sign, another amount, the same account.
        bank("c1", "Card").row("x1", daysAgo(14), "-14.72", "Corner Cafe");
        bank("k1", "Everyday").row("x2", daysAgo(14), "-612.40", "Rent");
        bank("s1", "Saver").row("x3", daysAgo(13), "612.40", "Back in");
        forgetQuota();
        ok(syncNow(world.home().owner(), world.connection()));
        // A typed row is never suggested (rule 12).
        UUID typed =
                createTransaction(world.home().owner(), world.checking(), day(25), "612.40", null);

        UUID out = rowIn(world.savings(), "o1");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT transfer_group_id FROM transactions WHERE id = ?",
                                UUID.class,
                                out))
                .isNull();

        List<String> ids = suggested(world.home().viewer(), out);
        assertThat(ids)
                .containsExactly(
                        rowIn(world.checking(), "i1").toString(),
                        rowIn(world.card(), "i2").toString(),
                        rowIn(world.checking(), "i3").toString());
        assertThat(ids).doesNotContain(typed.toString());

        // Nothing is suggested for a typed row: rule 12 keeps matching manual for it.
        assertThat(suggested(world.home().owner(), typed)).isEmpty();
        // Nothing was paired by reading.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void anotherHouseholdsRowsAreNeverSuggestedAndTheirRowIsNotFound() {
        World world = world();
        bank("s1", "Saver").row("o1", daysAgo(2), "-612.40", "Overdraft to Joint Checking");
        forgetQuota();
        ok(syncNow(world.home().owner(), world.connection()));
        UUID out = rowIn(world.savings(), "o1");

        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID theirChecking = UUID.randomUUID();
        UUID theirs = UUID.randomUUID();
        try {
            new TransactionTemplate(transactionManager)
                    .executeWithoutResult(
                            status -> {
                                jdbc.update(
                                        "INSERT INTO users (id, email, display_name)"
                                                + " VALUES (?, ?, 'Grace')",
                                        owner,
                                        "grace-elsewhere@example.com");
                                jdbc.update(
                                        "INSERT INTO households (id, name, base_currency)"
                                                + " VALUES (?, 'Theirs', 'GBP')",
                                        household);
                                jdbc.update(
                                        "INSERT INTO household_members (id, household_id, user_id,"
                                                + " role) VALUES (?, ?, ?, 'OWNER')",
                                        UUID.randomUUID(),
                                        household,
                                        owner);
                                jdbc.update(
                                        "INSERT INTO accounts (id, household_id, name, type,"
                                                + " currency, opening_balance) VALUES (?, ?,"
                                                + " 'Their checking', 'CHECKING', 'GBP', 0)",
                                        theirChecking,
                                        household);
                                jdbc.update(
                                        "INSERT INTO transactions (id, household_id, account_id,"
                                                + " date, amount, external_id) VALUES"
                                                + " (?, ?, ?, ?::date, 612.40, ?)",
                                        theirs,
                                        household,
                                        theirChecking,
                                        day(2),
                                        "sfin1:" + "5".repeat(64));
                            });

            ApiClient bearer = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");
            for (ApiClient client : List.of(world.home().owner(), bearer)) {
                assertThat(suggested(client, out)).doesNotContain(theirs.toString()).isEmpty();
                assertThat(client.get("/api/bank-pairs/rows/" + theirs + "/suggestions").status())
                        .isEqualTo(404);
            }
            assertThat(anonymous().get("/api/bank-pairs/rows/" + out + "/suggestions").status())
                    .isEqualTo(401);
        } finally {
            jdbc.update("DELETE FROM households WHERE id = ?", household);
            jdbc.update("DELETE FROM users WHERE id = ?", owner);
            jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
        }
    }

    @Test
    void aPairSomebodyUndidIsNotSuggestedAgain() {
        World world = world();
        bank("s1", "Saver").row("o1", daysAgo(2), "-80.00", "To checking");
        bank("k1", "Everyday").row("i1", daysAgo(2), "80.00", "From savings");
        forgetQuota();
        ok(syncNow(world.home().owner(), world.connection()));
        UUID out = rowIn(world.savings(), "o1");
        JsonNode paired =
                JSON.readTree(ok(world.home().owner().get("/api/bank-pairs")).body()).get("paired");
        assertThat(paired).hasSize(1);
        ok(
                world.home()
                        .owner()
                        .post(
                                "/api/bank-pairs/" + paired.get(0).get("id").asString() + "/undo",
                                "{}"));

        assertThat(suggested(world.home().owner(), out)).isEmpty();
    }
}
