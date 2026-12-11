package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The weekly check-in's MARK_PAID records or links when the answer says how (#115, ADR-0045): the
 * bill's own "Paid from", or the hand attach, both at Finish. A bare MARK_PAID is still accepted
 * unless the client opts in with {@code requireTransaction}. Every case asserts the account balance
 * (CLAUDE.md rule 13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CheckInMarkPaidIT extends CheckInTestBase {

    private static final String DUE = "2026-08-19";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    @Test
    void a_mark_paid_answer_from_an_account_records_the_payment_at_finish_and_moves_the_balance() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID chase = canvas.id("chase");
        UUID store = bill(owner, "Store card", "25.00", 19, null);
        answerTheCanvas(canvas, owner);

        JsonNode week =
                answer(
                        owner,
                        key(store),
                        "{\"choice\":\"MARK_PAID\",\"paidFromAccountId\":\"%s\"}".formatted(chase));
        assertThat(item(week, key(store)).at("/answer/paidFromAccountId").asString())
                .isEqualTo(chase.toString());
        assertThat(item(week, key(store)).at("/answer/transactionId").isNull()).isTrue();
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        BigDecimal before = balance(owner, chase);
        long rows = count("transactions");

        ok(complete(owner), 200);

        assertThat(balance(owner, chase))
                .isEqualByComparingTo(before.subtract(new BigDecimal("25.00")));
        assertThat(count("transactions")).isEqualTo(rows + 1);
        JsonNode paid = occurrence(owner, store);
        assertThat(paid.get("status").asString()).isEqualTo("PAID");
        assertThat(paid.get("recordedTransaction").asBoolean()).isTrue();
        assertThat(paid.get("paidFromAccountId").asString()).isEqualTo(chase.toString());
    }

    @Test
    void a_mark_paid_answer_linking_a_charge_links_it_at_finish_and_moves_no_balance() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID chase = canvas.id("chase");
        UUID store = bill(owner, "Store card", "25.00", 19, null);
        UUID charge = spend(owner, chase, DUE, "-25.00", "Store", null);

        JsonNode week =
                answerFirstThenTheCanvas(
                        canvas,
                        owner,
                        key(store),
                        "{\"choice\":\"MARK_PAID\",\"transactionId\":\"%s\"}".formatted(charge));
        assertThat(item(week, key(store)).at("/answer/transactionId").asString())
                .isEqualTo(charge.toString());
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        BigDecimal before = balance(owner, chase);
        long rows = count("transactions");

        ok(complete(owner), 200);

        assertThat(balance(owner, chase)).isEqualByComparingTo(before);
        assertThat(count("transactions")).isEqualTo(rows);
        JsonNode paid = occurrence(owner, store);
        assertThat(paid.get("status").asString()).isEqualTo("PAID");
        assertThat(paid.get("transactionId").asString()).isEqualTo(charge.toString());
        assertThat(paid.get("recordedTransaction").asBoolean()).isFalse();
    }

    @Test
    void a_bare_mark_paid_still_works_and_records_nothing_unless_the_client_opts_in() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID chase = canvas.id("chase");
        UUID store = bill(owner, "Store card", "25.00", 19, null);
        answerTheCanvas(canvas, owner);
        ok(owner.put(W34 + "/answers/" + key(store), "{\"choice\":\"SKIP\"}"), 200);

        ApiResponse refused =
                owner.put(
                        W34 + "/answers/" + key(store),
                        "{\"choice\":\"MARK_PAID\",\"requireTransaction\":true,\"version\":0}");
        JsonNode week = json(owner.get(W34));
        long version = item(week, key(store)).at("/answer/version").asLong();
        ApiResponse bare =
                owner.put(
                        W34 + "/answers/" + key(store),
                        "{\"choice\":\"MARK_PAID\",\"version\":%d}".formatted(version));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        BigDecimal before = balance(owner, chase);
        long rows = count("transactions");
        ok(complete(owner), 200);

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("bill-paid-needs-transaction");
        assertThat(bare.status()).as(bare.body()).isEqualTo(200);
        assertThat(balance(owner, chase)).isEqualByComparingTo(before);
        assertThat(count("transactions")).isEqualTo(rows);
        assertThat(occurrence(owner, store).get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence(owner, store).get("paidWithoutTransaction").asBoolean()).isTrue();
    }

    @Test
    void a_new_answer_that_opts_in_and_says_how_is_accepted_and_one_that_says_both_is_not() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID chase = canvas.id("chase");
        UUID store = bill(owner, "Store card", "25.00", 19, null);
        UUID charge = spend(owner, chase, DUE, "-25.00", "Store", null);
        answerTheCanvas(canvas, owner);
        String path = W34 + "/answers/" + key(store);

        ApiResponse both =
                owner.put(
                        path,
                        "{\"choice\":\"MARK_PAID\",\"paidFromAccountId\":\"%s\",\"transactionId\":\"%s\"}"
                                .formatted(chase, charge));
        ApiResponse onASkip =
                owner.put(path, "{\"choice\":\"SKIP\",\"transactionId\":\"%s\"}".formatted(charge));
        ApiResponse ok =
                owner.put(
                        path,
                        "{\"choice\":\"MARK_PAID\",\"requireTransaction\":true,\"transactionId\":\"%s\"}"
                                .formatted(charge));

        assertThat(both.status()).as(both.body()).isEqualTo(400);
        assertThat(onASkip.status()).as(onASkip.body()).isEqualTo(400);
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
    }

    @Test
    void a_viewer_cannot_answer_and_another_households_account_or_charge_is_a_404() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID store = bill(owner, "Store card", "25.00", 19, null);
        answerTheCanvas(canvas, owner);
        UUID[] theirs = seedTheirs();
        String path = W34 + "/answers/" + key(store);

        ApiResponse viewerAccount =
                canvas.household()
                        .viewer()
                        .put(
                                path,
                                "{\"choice\":\"MARK_PAID\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(canvas.id("chase")));
        ApiResponse viewerLink =
                canvas.household()
                        .viewer()
                        .put(
                                path,
                                "{\"choice\":\"MARK_PAID\",\"transactionId\":\"%s\"}"
                                        .formatted(UUID.randomUUID()));
        ApiResponse theirAccount =
                owner.put(
                        path,
                        "{\"choice\":\"MARK_PAID\",\"paidFromAccountId\":\"%s\"}"
                                .formatted(theirs[0]));
        ApiResponse theirCharge =
                owner.put(
                        path,
                        "{\"choice\":\"MARK_PAID\",\"transactionId\":\"%s\"}".formatted(theirs[1]));

        assertThat(viewerAccount.status()).isEqualTo(403);
        assertThat(viewerLink.status()).isEqualTo(403);
        assertThat(theirAccount.status()).isEqualTo(404);
        assertThat(theirCharge.status()).isEqualTo(404);
    }

    @Test
    void a_charge_something_already_owns_cannot_be_named_and_one_owned_in_between_refuses_finish() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        UUID chase = canvas.id("chase");
        UUID store = bill(owner, "Store card", "25.00", 19, null);
        UUID other = bill(owner, "Other", "25.00", 20, null);
        UUID charge = spend(owner, chase, DUE, "-25.00", "Store", null);
        UUID owned = spend(owner, chase, DUE, "-25.00", "Store", null);
        ok(
                owner.post(
                        "/api/transactions/" + owned + "/plan-link",
                        "{\"billId\":\"%s\",\"dueDate\":\"2026-08-20\"}".formatted(other)),
                200);
        String path = W34 + "/answers/" + key(store);

        owner.put(W34, null);
        ApiResponse alreadyOwned =
                owner.put(
                        path,
                        "{\"choice\":\"MARK_PAID\",\"transactionId\":\"%s\"}".formatted(owned));
        answerFirstThenTheCanvas(
                canvas,
                owner,
                key(store),
                "{\"choice\":\"MARK_PAID\",\"transactionId\":\"%s\"}".formatted(charge));
        answer(owner, "alloc", "{\"choice\":\"ROLL_OVER\",\"amount\":\"63.00\"}");
        // Owned in between: somebody links the charge to another bill after the answer was saved.
        UUID third = bill(owner, "Third", "25.00", 21, null);
        ok(
                owner.post(
                        "/api/transactions/" + charge + "/plan-link",
                        "{\"billId\":\"%s\",\"dueDate\":\"2026-08-21\"}".formatted(third)),
                200);
        BigDecimal before = balance(owner, chase);
        long rows = count("transactions");
        long paid = count("bill_occurrences WHERE status = 'PAID'");

        ApiResponse finish = complete(owner);

        assertThat(alreadyOwned.status()).as(alreadyOwned.body()).isEqualTo(409);
        assertThat(alreadyOwned.stringField("code")).isEqualTo("transaction-already-planned");
        assertThat(finish.status()).as(finish.body()).isEqualTo(409);
        assertThat(count("bill_occurrences WHERE status = 'PAID'")).isEqualTo(paid);
        assertThat(occurrence(owner, store).get("status").asString()).isEqualTo("DUE");
        assertThat(balance(owner, chase)).isEqualByComparingTo(before);
        assertThat(count("transactions")).isEqualTo(rows);
    }

    // ------------------------------------------------------------------------------- helpers

    /**
     * Opens the draft (if it is not open), answers one item, then the canvas's own answers: a
     * charge the check-in has not been told about moves the surplus, so the canvas's allocation is
     * only right once the charge is accounted for.
     */
    private JsonNode answerFirstThenTheCanvas(
            Canvas canvas, ApiClient owner, String itemKey, String body) {
        owner.put(W34, null); // opens the draft; a second call answers with the draft as it is
        JsonNode last = answer(owner, itemKey, body);
        for (java.util.Map.Entry<String, String> each :
                CanvasWeek.answers(canvas.ids(), this::seededCategoryId).entrySet()) {
            last = answer(owner, each.getKey(), each.getValue());
        }
        return last;
    }

    private static String key(UUID bill) {
        return "bill." + bill + "." + DUE;
    }

    private JsonNode occurrence(ApiClient client, UUID bill) {
        for (JsonNode each :
                json(client.get("/api/bills/" + bill + "?period=2026-08")).get("occurrences")) {
            if (DUE.equals(each.get("dueDate").asString())) {
                return each;
            }
        }
        throw new AssertionError("no occurrence on " + DUE);
    }

    private BigDecimal balance(ApiClient client, UUID account) {
        return new BigDecimal(client.get("/api/accounts/" + account).stringField("balance"));
    }

    private long count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndWhere, Long.class);
    }

    /** A second household's account and transaction, which this household must never reach. */
    private UUID[] seedTheirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID transaction = UUID.randomUUID();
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
                                            + " VALUES (?, 'Hopper', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Hers', 'CHECKING',"
                                            + " 'GBP', 50)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount) VALUES (?, ?, ?, '2026-08-19', -25.00)",
                                    transaction,
                                    household,
                                    account);
                        });
        return new UUID[] {account, transaction};
    }
}
