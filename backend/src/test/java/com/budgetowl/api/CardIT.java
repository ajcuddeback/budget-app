package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Card items, Pay from, logged charges, card terms and Add to debt plan
 * (docs/features/money-flow.md, "Card items" and "Cards and the debt plan").
 *
 * <p>The cases are the ones that would leave what the household owes disagreeing with what it
 * recorded: an item paid twice, a payment that covers nothing, a ticked item on another card, a
 * debt counted from its ledger and from a payment row at once.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CardIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    // ------------------------------------------------------------------------------ card items

    @Test
    void spending_on_a_card_is_an_unpaid_item_until_a_payment_covers_it() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID coffee = createTransaction(household.owner(), card, "2026-08-01", "-4.50", null);

        JsonNode page = card(household.owner(), card);

        assertThat(page.get("unpaidCount").asLong()).isEqualTo(1);
        assertThat(page.get("unpaidTotal").asString()).isEqualTo("4.5000");
        assertThat(page.get("items").get(0).get("transactionId").asString())
                .isEqualTo(coffee.toString());
        assertThat(page.get("items").get(0).get("owed").asString()).isEqualTo("4.5000");
        JsonNode row = transaction(household.owner(), coffee);
        assertThat(row.get("cardItem").get("paid").asBoolean()).isFalse();
        assertThat(row.get("cardItem").get("owed").asString()).isEqualTo("4.5000");
        assertThat(row.get("cardItem").get("paidOn").isNull()).isTrue();
    }

    @Test
    void money_arriving_on_a_card_and_spending_on_a_checking_account_are_not_items() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID refund = createTransaction(household.owner(), card, "2026-08-01", "12.00", null);
        UUID spend = createTransaction(household.owner(), checking, "2026-08-01", "-3.00", null);

        assertThat(card(household.owner(), card).get("unpaidCount").asLong()).isZero();
        assertThat(transaction(household.owner(), refund).get("cardItem").isNull()).isTrue();
        assertThat(transaction(household.owner(), spend).get("cardItem").isNull()).isTrue();
    }

    @Test
    void the_card_page_is_not_found_for_an_account_that_is_not_a_card_or_not_there() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", null);

        assertThat(household.owner().get("/api/accounts/" + checking + "/card").status())
                .isEqualTo(404);
        assertThat(household.owner().get("/api/accounts/" + UUID.randomUUID() + "/card").status())
                .isEqualTo(404);
    }

    // -------------------------------------------------------------------------------- pay from

    @Test
    void pay_from_records_one_transfer_pays_the_ticks_and_leaves_a_part_paid_item_owing() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID older = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        UUID newer = createTransaction(household.owner(), card, "2026-08-03", "-30.00", null);

        ApiResponse paid = pay(household.owner(), card, checking, "50.00", older);

        assertThat(paid.status()).isEqualTo(201);
        assertThat(paid.numberField("itemsPaid")).isEqualTo(2);
        assertThat(paid.stringField("fromAccountName")).isEqualTo("Checking");
        JsonNode first = transaction(household.owner(), older).get("cardItem");
        assertThat(first.get("paid").asBoolean()).isTrue();
        assertThat(first.get("paidFromAccountName").asString()).isEqualTo("Checking");
        assertThat(first.get("paidOn").asString()).isEqualTo("2026-08-05");
        JsonNode second = transaction(household.owner(), newer).get("cardItem");
        assertThat(second.get("paid").asBoolean())
                .as("what the amount had left over pays part of the next oldest")
                .isFalse();
        assertThat(second.get("owed").asString()).isEqualTo("20.0000");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("50.0000");
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("-20.0000");
        JsonNode page = card(household.owner(), card);
        assertThat(page.get("unpaidTotal").asString()).isEqualTo("20.0000");
        assertThat(page.get("payments").get(0).get("transferGroupId").asString())
                .isEqualTo(paid.stringField("transferGroupId"));
        assertThat(page.get("payments").get(0).get("itemsPaid").asLong()).isEqualTo(2);
    }

    @Test
    void pay_from_refuses_ticks_that_need_more_than_the_amount_and_writes_nothing() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);

        ApiResponse refused = pay(household.owner(), card, checking, "39.99", item);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("reason")).isEqualTo("items-exceed-amount");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
    }

    @Test
    void an_item_already_paid_cannot_be_ticked_again() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        assertThat(pay(household.owner(), card, checking, "40.00", item).status()).isEqualTo(201);

        ApiResponse again = pay(household.owner(), card, checking, "40.00", item);

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("card-item-paid");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("60.0000");
    }

    @Test
    void an_item_on_another_card_or_an_unknown_one_is_not_found() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID other = card(household.owner(), "Store Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID theirs = createTransaction(household.owner(), other, "2026-08-01", "-9.00", null);

        assertThat(pay(household.owner(), card, checking, "9.00", theirs).status()).isEqualTo(404);
        assertThat(pay(household.owner(), card, checking, "9.00", UUID.randomUUID()).status())
                .isEqualTo(404);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
    }

    @Test
    void a_row_that_is_not_a_card_item_cannot_be_ticked() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID refund = createTransaction(household.owner(), card, "2026-08-01", "5.00", null);

        ApiResponse refused = pay(household.owner(), card, checking, "5.00", refund);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("reason")).isEqualTo("not-a-card-item");
    }

    @Test
    void pay_from_takes_an_account_in_the_cards_currency_and_never_the_card_itself() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID euros = account(household.owner(), "Berlin", "CHECKING", "EUR", "100.00");
        createTransaction(household.owner(), card, "2026-08-01", "-9.00", null);

        ApiResponse foreign = pay(household.owner(), card, euros, "9.00");
        ApiResponse itself = pay(household.owner(), card, card, "9.00");

        assertThat(foreign.status()).isEqualTo(400);
        assertThat(foreign.stringField("reason")).isEqualTo("currency-mismatch");
        assertThat(itself.status()).isEqualTo(400);
        assertThat(itself.stringField("reason")).isEqualTo("same-account");
    }

    @Test
    void paying_the_whole_balance_pays_every_item_and_what_was_owed_before_them() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "-100.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID one = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        UUID two = createTransaction(household.owner(), card, "2026-08-02", "-25.50", null);
        String owed = card(household.owner(), card).get("owed").asString();

        ApiResponse paid = pay(household.owner(), card, checking, owed, one, two);

        assertThat(owed).isEqualTo("165.5000");
        assertThat(paid.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("0.0000");
        assertThat(card(household.owner(), card).get("unpaidCount").asLong()).isZero();
    }

    @Test
    void an_unknown_source_account_or_an_id_that_is_not_an_account_is_not_found() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-9.00", null);

        ApiResponse unknown = pay(household.owner(), card, UUID.randomUUID(), "9.00", item);
        ApiResponse notAnAccount = pay(household.owner(), card, item, "9.00", item);

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(notAnAccount.status()).isEqualTo(404);
        assertThat(card(household.owner(), card).get("unpaidCount").asLong()).isEqualTo(1);
    }

    @Test
    void paying_an_account_that_is_not_a_card_is_not_found_and_moves_nothing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID savings = account(household.owner(), "Savings", "SAVINGS", "GBP", "100.00");

        ApiResponse refused = pay(household.owner(), savings, checking, "10.00");

        assertThat(refused.status()).isEqualTo(404);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("100.0000");
    }

    // ----------------------------------------------------------------------------- concurrency

    /**
     * Two people pay the same item at once. The card's row lock queues them, and the second finds
     * the item paid: {@code card-item-paid}, with nothing of its own written.
     *
     * <p>Deterministic, not a race: another transaction holds the card's row while both payments
     * start, and lets go only once both are waiting on it. With the lock both wait at {@code Pay
     * from}'s first read, and run one after the other. Without it both read the item unpaid first
     * and only then wait (inserting a leg on the card takes a key-share lock), and the database's
     * trigger is all that stands between them and two payments of one item: never {@code
     * card-item-paid}.
     */
    @Test
    void two_payments_of_one_item_at_once_pay_it_once_and_the_second_is_told_it_is_paid()
            throws Exception {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);

        List<ApiResponse> answers = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            hold(gate, "accounts", card);
            Future<ApiResponse> first =
                    pool.submit(() -> pay(household.owner(), card, checking, "40.00", item));
            Future<ApiResponse> second =
                    pool.submit(() -> pay(household.member(), card, checking, "40.00", item));
            awaitBackendsBlockedBy(gate, 2);
            gate.rollback();
            answers.add(first.get(60, TimeUnit.SECONDS));
            answers.add(second.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(201, 409);
        ApiResponse refused =
                answers.stream().filter(a -> a.status() == 409).findFirst().orElseThrow();
        assertThat(refused.stringField("code")).as(refused.body()).isEqualTo("card-item-paid");
        assertThat(stillOwed(item)).as("never paid more than it was").isEqualByComparingTo("0");
        assertThat(accountBalance(household.owner(), checking))
                .as("one payment left the checking account")
                .isEqualByComparingTo("460.0000");
    }

    /**
     * One member pays an item in full while another re-states it from 100.00 to 50.00. The edit
     * must not land under a payment it cannot see: that would leave 100.00 paid on a 50.00 item.
     *
     * <p>Deterministic: another transaction holds a second, later item, so the payment — which puts
     * its 10.00 left over there — stops after writing what it paid the first item, and before it
     * commits. The edit is then sent. It must wait for the payment (the card's row, or the item row
     * the trigger holds) and, once the payment commits, be refused {@code card-item-paid}. Without
     * either lock the edit sees no payment yet, commits, and the payment commits after it.
     */
    @Test
    void an_edit_of_an_item_while_a_payment_of_it_is_in_flight_waits_and_is_refused()
            throws Exception {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-100.00", null);
        UUID later = createTransaction(household.owner(), card, "2026-08-02", "-10.00", null);
        long version = transaction(household.owner(), item).get("version").asLong();

        ApiResponse paid;
        ApiResponse edited;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            hold(gate, "transactions", later);
            Future<ApiResponse> paying =
                    pool.submit(() -> pay(household.owner(), card, checking, "110.00", item));
            awaitBackendsBlockedBy(gate, 1);
            Future<ApiResponse> editing =
                    pool.submit(
                            () ->
                                    household
                                            .member()
                                            .patch(
                                                    "/api/transactions/" + item,
                                                    "{\"amount\":\"-50.00\",\"version\":%d}"
                                                            .formatted(version)));
            awaitDoneOrBlockedBehindAnother(editing, gate);
            gate.rollback();
            paid = paying.get(60, TimeUnit.SECONDS);
            edited = editing.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(edited.status()).as(edited.body()).isEqualTo(409);
        assertThat(edited.stringField("code")).isEqualTo("card-item-paid");
        assertThat(stillOwed(item)).as("never paid more than it is").isEqualByComparingTo("0");
        assertThat(transaction(household.owner(), item).get("amount").asString())
                .isEqualTo("-100.0000");
    }

    // ------------------------------------------------------------------------------------ undo

    @Test
    void deleting_the_payment_returns_its_items_to_unpaid() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        ApiResponse paid = pay(household.owner(), card, checking, "40.00", item);

        ApiResponse undone =
                household.owner().delete("/api/transfers/" + paid.stringField("transferGroupId"));

        assertThat(undone.status()).isEqualTo(204);
        assertThat(transaction(household.owner(), item).get("cardItem").get("paid").asBoolean())
                .isFalse();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
        assertThat(card(household.owner(), card).get("unpaidCount").asLong()).isEqualTo(1);
    }

    @Test
    void undoing_a_card_payment_takes_back_only_the_transfer_and_leaves_the_charge_owed() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        ApiResponse paid = pay(household.owner(), card, checking, "40.00", item);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("0.00");

        household.owner().delete("/api/transfers/" + paid.stringField("transferGroupId"));

        assertThat(household.owner().get("/api/transactions/" + item).status()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("-40.00");
    }

    @Test
    void a_paid_item_cannot_be_deleted_or_restated_until_its_payment_is_undone() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        pay(household.owner(), card, checking, "40.00", item);
        long version = transaction(household.owner(), item).get("version").asLong();

        ApiResponse deleted = household.owner().delete("/api/transactions/" + item);
        ApiResponse restated =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + item,
                                "{\"amount\":\"-45.00\",\"version\":%d}".formatted(version));
        ApiResponse renamed =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + item,
                                "{\"note\":\"Flights\",\"version\":%d}".formatted(version));

        assertThat(deleted.status()).isEqualTo(409);
        assertThat(deleted.stringField("code")).isEqualTo("card-item-paid");
        assertThat(restated.status()).isEqualTo(409);
        assertThat(restated.stringField("code")).isEqualTo("card-item-paid");
        assertThat(renamed.status()).as("anything but the amount may change").isEqualTo(200);
    }

    @Test
    void a_payment_that_paid_items_cannot_be_split_or_restated_below_what_it_paid() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        String transfer =
                pay(household.owner(), card, checking, "50.00", item)
                        .stringField("transferGroupId");
        long version = household.owner().get("/api/transfers/" + transfer).numberField("version");

        ApiResponse split =
                household
                        .owner()
                        .post(
                                "/api/transfers/" + transfer + "/split",
                                "{\"version\":%d}".formatted(version));
        ApiResponse lowered =
                household
                        .owner()
                        .patch(
                                "/api/transfers/" + transfer,
                                "{\"amount\":\"39.00\",\"version\":%d}".formatted(version));
        ApiResponse raised =
                household
                        .owner()
                        .patch(
                                "/api/transfers/" + transfer,
                                "{\"amount\":\"45.00\",\"version\":%d}".formatted(version));

        assertThat(split.status()).isEqualTo(409);
        assertThat(split.stringField("code")).isEqualTo("card-payment-allocated");
        assertThat(lowered.status()).isEqualTo(409);
        assertThat(lowered.stringField("code")).isEqualTo("card-payment-allocated");
        assertThat(raised.status()).as("down to what it paid is still a payment").isEqualTo(200);
    }

    @Test
    void the_database_refuses_an_allocation_that_pays_more_than_the_item_owes() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        UUID other = createTransaction(household.owner(), card, "2026-08-02", "-5.00", null);
        pay(household.owner(), card, checking, "40.00", item);
        UUID leg =
                jdbc.queryForObject(
                        "SELECT payment_id FROM card_item_payments WHERE item_id = ?",
                        UUID.class,
                        item);

        assertThatThrownBy(() -> allocate(item, leg, "1.00"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("pays more than is owed");
        assertThatThrownBy(() -> allocate(other, other, "1.00"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("does not pay a card item");
    }

    @Test
    void deleting_the_household_deletes_its_card_payments_with_it() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        pay(household.owner(), card, checking, "40.00", item);

        jdbc.update("DELETE FROM households");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_item_payments", Long.class))
                .isZero();
    }

    // ------------------------------------------------------------------------------- charges

    @Test
    void logged_interest_is_a_card_item_filed_under_interest_and_fees() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");

        ApiResponse interest = charge(household.owner(), card, "INTEREST", "18.27");
        ApiResponse fee = charge(household.owner(), card, "ANNUAL_FEE", "95.00");

        assertThat(interest.status()).isEqualTo(201);
        assertThat(interest.stringField("amount")).isEqualTo("-18.2700");
        assertThat(interest.stringField("cardCharge")).isEqualTo("INTEREST");
        assertThat(interest.stringField("categoryName")).isEqualTo("Interest & fees");
        assertThat(fee.stringField("cardCharge")).isEqualTo("ANNUAL_FEE");
        assertThat(fee.stringField("categoryId"))
                .as("the category is made once")
                .isEqualTo(interest.stringField("categoryId"));
        assertThat(card(household.owner(), card).get("unpaidCount").asLong()).isEqualTo(2);
    }

    @Test
    void a_charge_is_logged_only_on_a_card() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", null);

        assertThat(charge(household.owner(), checking, "INTEREST", "1.00").status()).isEqualTo(404);
    }

    // ---------------------------------------------------------------------------- card terms

    @Test
    void a_card_keeps_its_limit_and_days_and_its_page_shows_owed_over_limit() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                """
                                {"name":"Travel Card","type":"CREDIT_CARD","currency":"GBP",
                                 "openingBalance":"-1725.00","creditLimit":"5000.00",
                                 "statementDay":3,"dueDay":28,"apr":"22.900"}
                                """);
        UUID card = UUID.fromString(created.stringField("id"));

        JsonNode page = card(household.owner(), card);

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("creditLimit")).isEqualTo("5000.0000");
        assertThat(created.numberField("dueDay")).isEqualTo(28);
        assertThat(page.get("utilization").asString()).isEqualTo("0.3450");
        assertThat(page.get("apr").asString()).isEqualTo("22.900");
    }

    @Test
    void card_terms_are_cleared_one_at_a_time_and_go_when_the_type_changes() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                """
                                {"name":"Travel Card","type":"CREDIT_CARD","currency":"GBP",
                                 "openingBalance":"0","creditLimit":"5000","dueDay":28}
                                """);
        String path = "/api/accounts/" + created.stringField("id");

        ApiResponse cleared =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"creditLimit\":null,\"version\":%d}"
                                        .formatted(created.numberField("version")));
        ApiResponse retyped =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"type\":\"CHECKING\",\"version\":%d}"
                                        .formatted(cleared.numberField("version")));

        assertThat(cleared.body()).contains("\"creditLimit\":null").contains("\"dueDay\":28");
        assertThat(retyped.status()).isEqualTo(200);
        assertThat(retyped.body()).contains("\"dueDay\":null");
    }

    @Test
    void card_terms_on_an_account_that_is_not_a_card_are_refused_naming_the_field() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                """
                                {"name":"Checking","type":"CHECKING","currency":"GBP",
                                 "openingBalance":"0","dueDay":28}
                                """);
        ApiResponse outOfRange =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                """
                                {"name":"Card","type":"CREDIT_CARD","currency":"GBP",
                                 "openingBalance":"0","dueDay":32}
                                """);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("field")).isEqualTo("dueDay");
        assertThat(refused.stringField("reason")).isEqualTo("not-a-card");
        assertThat(outOfRange.status()).isEqualTo(400);
    }

    // ------------------------------------------------------------------------ add to debt plan

    @Test
    void a_card_added_to_the_plan_owes_what_its_ledger_owes_and_moves_with_it() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "-1000.00");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP", "500.00");

        ApiResponse added =
                addToPlan(
                        household.owner(),
                        card,
                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.900\"}");
        String debt = added.stringField("id");
        createTransaction(household.owner(), card, "2026-08-01", "-200.00", null);
        pay(household.owner(), card, checking, "300.00");

        assertThat(added.status()).isEqualTo(201);
        assertThat(added.body()).contains("\"balanceFromAccount\":true");
        assertThat(added.stringField("balance")).isEqualTo("1000.0000");
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .as("charges and payments on the card are the debt's")
                .isEqualTo("900.0000");
        assertThat(card(household.owner(), card).get("debtId").asString()).isEqualTo(debt);
    }

    @Test
    void a_card_in_the_plan_is_paid_from_the_card_and_never_by_a_debt_payment() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "-1000.00");
        String debt =
                addToPlan(
                                household.owner(),
                                card,
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}")
                        .stringField("id");

        ApiResponse logged =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                "{\"amount\":\"50.00\",\"paidDate\":\"2026-08-01\"}");
        ApiResponse confirmed =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/balance",
                                "{\"balance\":\"10.00\",\"balanceDate\":\"2026-08-01\"}");

        assertThat(logged.status()).isEqualTo(409);
        assertThat(logged.stringField("code")).isEqualTo("debt-balance-from-account");
        assertThat(confirmed.status()).isEqualTo(409);
        assertThat(confirmed.stringField("code")).isEqualTo("debt-balance-from-account");
    }

    @Test
    void a_card_joins_the_plan_once_and_only_while_it_owes_something() {
        Household household = seedHousehold();
        UUID owing = card(household.owner(), "Travel Card", "-1000.00");
        UUID clear = card(household.owner(), "Store Card", "0.00");
        addToPlan(household.owner(), owing, "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");

        ApiResponse twice =
                addToPlan(
                        household.owner(),
                        owing,
                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");
        ApiResponse nothingOwed =
                addToPlan(
                        household.owner(),
                        clear,
                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");
        ApiResponse noRate = addToPlan(household.owner(), clear, "{\"minimumPayment\":\"35.00\"}");

        assertThat(twice.status()).isEqualTo(409);
        assertThat(twice.stringField("code")).isEqualTo("card-in-debt-plan");
        assertThat(nothingOwed.status()).isEqualTo(422);
        assertThat(noRate.status()).isIn(400, 422);
    }

    @Test
    void the_cards_own_apr_is_used_when_none_is_given() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                """
                                {"name":"Travel Card","type":"CREDIT_CARD","currency":"GBP",
                                 "openingBalance":"-800.00","apr":"19.990"}
                                """);

        ApiResponse added =
                addToPlan(
                        household.owner(),
                        UUID.fromString(created.stringField("id")),
                        "{\"minimumPayment\":\"25.00\"}");

        assertThat(added.status()).isEqualTo(201);
        assertThat(added.stringField("apr")).startsWith("19.99");
    }

    // ------------------------------------------------------------------------- authorization

    @Test
    void a_viewer_reads_the_card_page_and_writes_nothing_on_it() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "-500.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);

        assertThat(household.viewer().get("/api/accounts/" + card + "/card").status())
                .isEqualTo(200);
        assertThat(pay(household.viewer(), card, checking, "40.00").status()).isEqualTo(403);
        assertThat(charge(household.viewer(), card, "INTEREST", "1.00").status()).isEqualTo(403);
        assertThat(
                        addToPlan(
                                        household.viewer(),
                                        card,
                                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}")
                                .status())
                .isEqualTo(403);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
    }

    @Test
    void a_member_may_pay_a_card() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);

        assertThat(pay(household.member(), card, checking, "40.00", item).status()).isEqualTo(201);
    }

    @Test
    void the_card_endpoints_need_a_signed_in_caller_and_a_csrf_token_on_the_session() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        String body =
                "{\"fromAccountId\":\"%s\",\"amount\":\"1.00\",\"date\":\"2026-08-05\"}"
                        .formatted(checking);

        assertThat(anonymous().get("/api/accounts/" + card + "/card").status()).isEqualTo(401);
        assertThat(
                        signIn(OWNER_EMAIL, OWNER_SECRET)
                                .withoutCsrfToken()
                                .post("/api/accounts/" + card + "/card-payments", body)
                                .status())
                .isEqualTo(403);
        assertThat(
                        signIn(OWNER_EMAIL, OWNER_SECRET)
                                .withoutCsrfToken()
                                .post(
                                        "/api/accounts/" + card + "/card-charges",
                                        "{\"kind\":\"INTEREST\",\"amount\":\"1\","
                                                + "\"date\":\"2026-08-05\"}")
                                .status())
                .isEqualTo(403);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
    }

    @Test
    void the_phone_pays_a_card_and_is_refused_as_a_viewer_exactly_as_the_web_is() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Phone");

        assertThat(pay(viewerPhone, card, checking, "40.00", item).status()).isEqualTo(403);
        assertThat(pay(phone, card, checking, "40.00", item).status()).isEqualTo(201);
        assertThat(phone.get("/api/accounts/" + card + "/card").status()).isEqualTo(200);
    }

    @Test
    void the_phone_logs_a_charge_and_is_refused_as_a_viewer_exactly_as_the_web_is() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Phone");

        ApiResponse refused = charge(viewerPhone, card, "INTEREST", "1.00");
        ApiResponse logged = charge(phone, card, "INTEREST", "1.00");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(card(household.owner(), card).get("unpaidCount").asLong()).isEqualTo(1);
    }

    @Test
    void the_phone_adds_a_card_to_the_plan_and_is_refused_as_a_viewer_exactly_as_the_web_is() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "-500.00");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Phone");
        String body = "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}";

        ApiResponse refused = addToPlan(viewerPhone, card, body);
        ApiResponse added = addToPlan(phone, card, body);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(card(household.owner(), card).get("debtId").asString())
                .isEqualTo(added.stringField("id"));
    }

    @Test
    void adding_a_card_to_the_plan_needs_a_csrf_token_on_the_session() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "-500.00");

        ApiResponse refused =
                signIn(OWNER_EMAIL, OWNER_SECRET)
                        .withoutCsrfToken()
                        .post(
                                "/api/accounts/" + card + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(card(household.owner(), card).get("debtId").isNull()).isTrue();
    }

    @Test
    void a_charge_of_an_unknown_kind_is_refused_naming_the_field() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");

        ApiResponse refused = charge(household.owner(), card, "CASHBACK", "1.00");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("field")).isEqualTo("kind");
        assertThat(card(household.owner(), card).get("unpaidCount").asLong()).isZero();
    }

    @Test
    void a_malformed_payment_is_refused_naming_the_field() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        UUID checking = createAccount(household.owner(), "Checking", null);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/card-payments",
                                "{\"fromAccountId\":\"%s\",\"amount\":\"-5\",\"date\":\"2026-08-05\"}"
                                        .formatted(checking));
        ApiResponse zero = pay(household.owner(), card, checking, "0.00");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("field")).isEqualTo("amount");
        assertThat(zero.status()).isEqualTo(400);
    }

    // ---------------------------------------------------------------------------- helpers

    private UUID card(ApiClient client, String name, String opening) {
        return account(client, name, "CREDIT_CARD", "GBP", opening);
    }

    private UUID account(
            ApiClient client, String name, String type, String currency, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"%s","openingBalance":"%s"}
                        """
                                .formatted(name, type, currency, opening));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static ApiResponse pay(
            ApiClient client, UUID card, UUID from, String amount, UUID... items) {
        List<String> ids = new ArrayList<>();
        for (UUID item : items) {
            ids.add("\"" + item + "\"");
        }
        return client.post(
                "/api/accounts/" + card + "/card-payments",
                """
                {"fromAccountId":"%s","amount":"%s","date":"2026-08-05","itemIds":[%s]}
                """
                        .formatted(from, amount, String.join(",", ids)));
    }

    private static ApiResponse charge(ApiClient client, UUID card, String kind, String amount) {
        return client.post(
                "/api/accounts/" + card + "/card-charges",
                "{\"kind\":\"%s\",\"amount\":\"%s\",\"date\":\"2026-08-05\"}"
                        .formatted(kind, amount));
    }

    private static ApiResponse addToPlan(ApiClient client, UUID card, String body) {
        return client.post("/api/accounts/" + card + "/debt", body);
    }

    private static JsonNode card(ApiClient client, UUID card) {
        ApiResponse response = client.get("/api/accounts/" + card + "/card");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode transaction(ApiClient client, UUID id) {
        return JSON.readTree(client.get("/api/transactions/" + id).body());
    }

    /** What is still owed on an item, from the database: below zero is an item paid twice over. */
    private BigDecimal stillOwed(UUID item) {
        return jdbc.queryForObject(
                """
                SELECT -t.amount - COALESCE(SUM(p.amount), 0)
                  FROM transactions t LEFT JOIN card_item_payments p ON p.item_id = t.id
                 WHERE t.id = ?
                 GROUP BY t.amount
                """,
                BigDecimal.class,
                item);
    }

    /** Takes one row's lock on the gate's connection. The table name is a literal from a test. */
    private static void hold(Connection gate, String table, UUID id) throws SQLException {
        try (PreparedStatement select =
                gate.prepareStatement("SELECT id FROM " + table + " WHERE id = ? FOR UPDATE")) {
            select.setObject(1, id);
            select.executeQuery().close();
        }
    }

    private static int pidOf(Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("SELECT pg_backend_pid()");
                ResultSet row = select.executeQuery()) {
            row.next();
            return row.getInt(1);
        }
    }

    /**
     * Waits until {@code count} backends are waiting on the gate, directly or in the queue behind
     * it: a second waiter for one row waits on the first waiter, not on the row's holder.
     */
    private void awaitBackendsBlockedBy(Connection gate, int count) throws Exception {
        int pid = pidOf(gate);
        for (int poll = 0; poll < 200; poll++) {
            Long waiting =
                    jdbc.queryForObject(
                            """
                            WITH RECURSIVE queued(pid) AS (
                                SELECT pid FROM pg_stat_activity
                                 WHERE ? = ANY(pg_blocking_pids(pid))
                                UNION
                                SELECT a.pid FROM pg_stat_activity a, queued q
                                 WHERE q.pid = ANY(pg_blocking_pids(a.pid)))
                            SELECT count(*) FROM queued
                            """,
                            Long.class,
                            pid);
            if (waiting != null && waiting >= count) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError(count + " requests never waited on the gate");
    }

    /**
     * Waits until the request has answered, or is waiting on a lock held by someone other than the
     * gate — the request the gate is holding up.
     */
    private void awaitDoneOrBlockedBehindAnother(Future<ApiResponse> request, Connection gate)
            throws Exception {
        int pid = pidOf(gate);
        for (int poll = 0; poll < 200; poll++) {
            if (request.isDone()) {
                return;
            }
            Long waiting =
                    jdbc.queryForObject(
                            "SELECT count(*) FROM pg_stat_activity"
                                    + " WHERE cardinality(pg_blocking_pids(pid)) > 0"
                                    + " AND NOT ? = ANY(pg_blocking_pids(pid))",
                            Long.class,
                            pid);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the request neither answered nor waited");
    }

    private void allocate(UUID item, UUID payment, String amount) {
        jdbc.update(
                """
                INSERT INTO card_item_payments (id, household_id, item_id, payment_id, amount)
                SELECT gen_random_uuid(), id, ?, ?, ?::numeric FROM households
                """,
                item,
                payment,
                amount);
    }
}
