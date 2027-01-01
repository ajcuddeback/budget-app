package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Paying a bill that saves up, and taking the payment back (#212, ADR-0093, rule 13): Move later,
 * recorded or the bank's transfer linked; the amount frozen while a move exists, in Transactions
 * too (D13); un-paying by deleting the row, by forgetting the date and by detaching a linked row,
 * each taking the move with it; the earmark cap counting the fund's own money (H1); the savings
 * account kept from deletion (H2); another household's ids a {@code 404} everywhere; and a linked
 * set-aside. Every test asserts both accounts' balances.
 *
 * <p>The bill is a one-time $600 due today, so every date is this month's.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestPropertySource(properties = "budgetowl.save-up.enabled=true")
@CoversMoneyWrites(
        value = {"BillSaveUpService#setAside", "BillSaveUpService#moveLater"},
        writers = {com.budgetowl.bill.service.BillSaveUpService.class})
class BillFundPaymentIT extends PlannerTestBase {

    private static final String ELSEWHERE = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", ELSEWHERE);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute(
                "CREATE UNIQUE INDEX IF NOT EXISTS uq_households_singleton ON households ((true))");
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private record Setup(ApiClient owner, UUID checking, UUID savings, UUID bill) {}

    private Setup saving(String setAside) {
        return saving(setAside, false);
    }

    /**
     * @param paidFromChecking whether the bill names Checking as the account it is paid from, as
     *     Mark paid's sheet offers
     */
    private Setup saving(String setAside, boolean paidFromChecking) {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID bill =
                created(
                        owner.post(
                                "/api/bills",
                                """
                                {"name":"Car insurance","expectedAmount":"600.00",
                                 "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                                 "saveUp":{"accountId":"%s"}%s}
                                """
                                        .formatted(
                                                today(),
                                                savings,
                                                paidFromChecking
                                                        ? ",\"paidFromAccountId\":\"%s\""
                                                                .formatted(checking)
                                                        : "")),
                        "a bill that saves up");
        if (setAside != null) {
            assertThat(setAside(owner, bill, setAside, checking).status()).isEqualTo(201);
        }
        return new Setup(owner, checking, savings, bill);
    }

    private static ApiResponse setAside(ApiClient owner, UUID bill, String amount, UUID from) {
        return owner.post(
                "/api/bills/" + bill + "/set-asides",
                "{\"date\":\"%s\",\"amount\":\"%s\",\"fromAccountId\":\"%s\"}"
                        .formatted(today(), amount, from));
    }

    private static JsonNode pay(Setup s, boolean move) {
        ApiResponse paid =
                s.owner()
                        .put(
                                "/api/bills/" + s.bill() + "/occurrences/" + today(),
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"%s}"
                                        .formatted(
                                                s.checking(),
                                                move ? ",\"moveFromSavings\":true" : ""));
        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        return json(paid);
    }

    private static ApiResponse moveLater(Setup s, UUID transactionId) {
        return s.owner()
                .post(
                        "/api/bills/" + s.bill() + "/occurrences/" + today() + "/move-from-savings",
                        transactionId == null
                                ? "{}"
                                : "{\"transactionId\":\"%s\"}".formatted(transactionId));
    }

    /** The bank's own transfer of {@code amount} from Savings into Checking: its arriving leg. */
    private UUID banksTransfer(Setup s, String amount) {
        ApiResponse bank =
                s.owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\"}"
                                        .formatted(s.savings(), s.checking(), today(), amount));
        assertThat(bank.status()).as(bank.body()).isEqualTo(201);
        return jdbc.queryForObject(
                "SELECT id FROM transactions WHERE transfer_group_id = ? AND amount > 0",
                UUID.class,
                UUID.fromString(bank.stringField("id")));
    }

    /** Today's date of the bill, as the month's list shows it. */
    private static JsonNode listed(Setup s) {
        for (JsonNode bill : ok(s.owner().get("/api/bills?period=" + now())).get("content")) {
            if (bill.get("id").asString().equals(s.bill().toString())) {
                for (JsonNode occurrence : bill.get("occurrences")) {
                    if (occurrence.get("dueDate").asString().equals(today().toString())) {
                        return occurrence;
                    }
                }
            }
        }
        throw new AssertionError("today's date of the bill is not listed");
    }

    private long transfers() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                Long.class);
    }

    // ----------------------------------------------------------------------------- move later

    @Test
    void move_later_records_what_the_fund_covered() {
        Setup s = saving("250.00");
        pay(s, false);
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());

        ApiResponse moved = moveLater(s, null);
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.body()).contains("\"fundMoveTransactionId\":");
        assertThat(accountBalance(s.owner(), s.checking()))
                .isEqualByComparingTo(checking.add(bd("250")));
        assertThat(accountBalance(s.owner(), s.savings()))
                .isEqualByComparingTo(savings.subtract(bd("250")));
        assertThat(moveLater(s, null).status()).isEqualTo(409);
    }

    @Test
    void move_later_links_the_banks_transfer_instead_of_recording_a_second() {
        Setup s = saving("250.00");
        pay(s, false);
        ApiResponse bank =
                s.owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"250.00\"}"
                                        .formatted(s.savings(), s.checking(), today()));
        assertThat(bank.status()).isEqualTo(201);
        UUID arriving =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE transfer_group_id = ? AND amount > 0",
                        UUID.class,
                        UUID.fromString(bank.stringField("id")));
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        long before = transfers();

        ApiResponse linked = moveLater(s, arriving);
        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.stringField("fundMoveTransactionId")).isEqualTo(arriving.toString());
        assertThat(transfers()).isEqualTo(before);
        assertThat(accountBalance(s.owner(), s.checking())).isEqualByComparingTo(checking);
        assertThat(accountBalance(s.owner(), s.savings())).isEqualByComparingTo(savings);
    }

    @Test
    void also_move_from_savings_links_a_left_behind_transfer_rather_than_a_second() {
        Setup s = saving("250.00");
        s.owner()
                .post(
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"250.00\"}"
                                .formatted(s.savings(), s.checking(), today()));
        long before = transfers();
        JsonNode paid = pay(s, true);
        assertThat(paid.get("fundMoveTransactionId").isNull()).isFalse();
        assertThat(transfers()).isEqualTo(before);
    }

    // ---------------------------------------------- what a move would link, and what it was

    @Test
    void a_date_still_due_says_which_bank_transfer_mark_paid_would_link() {
        Setup s = saving("250.00", true);
        assertThat(listed(s).has("bankTransferToLink")).isFalse();
        assertThat(listed(s).has("fundMoveRecorded")).isFalse();
        UUID arriving = banksTransfer(s, "250.00");
        JsonNode toLink = listed(s).get("bankTransferToLink");
        assertThat(toLink).isNotNull();
        assertThat(toLink.get("transactionId").asString()).isEqualTo(arriving.toString());
        assertThat(toLink.get("date").asString()).isEqualTo(today().toString());
        assertThat(bd(toLink.get("amount").asString())).isEqualByComparingTo("250");
        assertThat(
                        ok(s.owner().get("/api/bills/" + s.bill() + "?period=" + now()))
                                .get("occurrences")
                                .get(0)
                                .get("bankTransferToLink")
                                .get("transactionId")
                                .asString())
                .isEqualTo(arriving.toString());
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        long before = transfers();

        // What it said is what Mark paid did: linked, nothing recorded, no money moved twice.
        JsonNode paid = pay(s, true);
        assertThat(paid.get("fundMoveTransactionId").asString()).isEqualTo(arriving.toString());
        assertThat(paid.get("fundMoveRecorded").asBoolean()).isFalse();
        assertThat(transfers()).isEqualTo(before);
        assertThat(accountBalance(s.owner(), s.checking()))
                .isEqualByComparingTo(checking.subtract(bd("600")));
        assertThat(accountBalance(s.owner(), s.savings())).isEqualByComparingTo(savings);
        assertThat(listed(s).has("bankTransferToLink")).isFalse();
        assertThat(listed(s).get("fundMoveRecorded").asBoolean()).isFalse();
    }

    @Test
    void a_paid_date_says_which_bank_transfer_move_later_would_link() {
        Setup s = saving("250.00");
        pay(s, false);
        assertThat(listed(s).has("bankTransferToLink")).isFalse();
        // Another amount is not the move: only what the fund covered is offered.
        banksTransfer(s, "249.00");
        assertThat(listed(s).has("bankTransferToLink")).isFalse();
        UUID arriving = banksTransfer(s, "250.00");
        assertThat(listed(s).get("bankTransferToLink").get("transactionId").asString())
                .isEqualTo(arriving.toString());
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());

        ApiResponse moved = moveLater(s, null);
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.stringField("fundMoveTransactionId")).isEqualTo(arriving.toString());
        assertThat(json(moved).get("fundMoveRecorded").asBoolean()).isFalse();
        assertThat(accountBalance(s.owner(), s.checking())).isEqualByComparingTo(checking);
        assertThat(accountBalance(s.owner(), s.savings())).isEqualByComparingTo(savings);
        assertThat(listed(s).has("bankTransferToLink")).isFalse();
    }

    @Test
    void a_recorded_move_says_so_and_a_bill_not_saving_up_carries_neither_field() {
        Setup s = saving("250.00", true);
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        JsonNode paid = pay(s, true);
        assertThat(paid.get("fundMoveRecorded").asBoolean()).isTrue();
        assertThat(listed(s).get("fundMoveRecorded").asBoolean()).isTrue();
        assertThat(listed(s).has("bankTransferToLink")).isFalse();
        assertThat(accountBalance(s.owner(), s.checking()))
                .isEqualByComparingTo(checking.subtract(bd("600")).add(bd("250")));
        assertThat(accountBalance(s.owner(), s.savings()))
                .isEqualByComparingTo(savings.subtract(bd("250")));

        UUID plain =
                created(
                        s.owner()
                                .post(
                                        "/api/bills",
                                        """
                                        {"name":"Water","expectedAmount":"40.00",
                                         "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                                         "paidFromAccountId":"%s"}
                                        """
                                                .formatted(today(), s.checking())),
                        "a bill that does not save up");
        ApiResponse water =
                s.owner()
                        .put(
                                "/api/bills/" + plain + "/occurrences/" + today(),
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(s.checking()));
        assertThat(water.status()).as(water.body()).isEqualTo(200);
        assertThat(water.body()).doesNotContain("fundMoveRecorded", "bankTransferToLink");
    }

    @Test
    void no_transfer_into_another_account_or_in_another_household_is_offered_as_the_move() {
        Setup s = saving("250.00", true);
        createTransaction(s.owner(), s.savings(), today().toString(), "1000.00", null);
        UUID holiday = createAccount(s.owner(), "Holiday", null);
        // From savings, of what the fund covers, today: but into another account than Checking.
        ApiResponse elsewhere =
                s.owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"250.00\"}"
                                        .formatted(s.savings(), holiday, today()));
        assertThat(elsewhere.status()).as(elsewhere.body()).isEqualTo(201);
        // The same amount and date between another household's accounts.
        theirTransfer("250.00");

        assertThat(listed(s).has("bankTransferToLink")).isFalse();
        pay(s, false);
        assertThat(listed(s).has("bankTransferToLink")).isFalse();

        // What it said is what Move later does: neither is linked, the move is recorded.
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        long before = transfers();
        ApiResponse moved = moveLater(s, null);
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(json(moved).get("fundMoveRecorded").asBoolean()).isTrue();
        assertThat(transfers()).isEqualTo(before + 2);
        assertThat(accountBalance(s.owner(), s.checking()))
                .isEqualByComparingTo(checking.add(bd("250")));
        assertThat(accountBalance(s.owner(), s.savings()))
                .isEqualByComparingTo(savings.subtract(bd("250")));
    }

    /** A transfer of {@code amount} today between two accounts of another household. */
    private void theirTransfer(String amount) {
        UUID from = seedASecondHousehold()[0];
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, from);
        UUID into = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Their checking',"
                                            + " 'CHECKING', 'GBP', 0)",
                                    into,
                                    household);
                            for (Object[] leg :
                                    new Object[][] {
                                        {from, new BigDecimal(amount).negate()},
                                        {into, new BigDecimal(amount)}
                                    }) {
                                jdbc.update(
                                        "INSERT INTO transactions (id, household_id, account_id,"
                                                + " date, amount, status, transfer_group_id)"
                                                + " VALUES (?, ?, ?, ?, ?, 'CLEARED', ?)",
                                        UUID.randomUUID(),
                                        household,
                                        leg[0],
                                        today(),
                                        leg[1],
                                        group);
                            }
                        });
    }

    // ------------------------------------------------------------------------ frozen (D13)

    @Test
    void the_payments_amount_is_frozen_in_transactions_while_the_move_exists() {
        Setup s = saving("250.00");
        JsonNode paid = pay(s, true);
        String row = paid.get("transactionId").asString();
        long version = s.owner().get("/api/transactions/" + row).numberField("version");

        ApiResponse edited =
                s.owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"amount\":\"-550.00\"}".formatted(version));
        assertThat(edited.status()).as(edited.body()).isEqualTo(409);
        assertThat(edited.body()).contains("bill-fund-moved");
    }

    // ------------------------------------------------------------------------------ un-pay

    @Test
    void deleting_the_payment_row_unpays_it_and_removes_the_move() {
        Setup s = saving("250.00");
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        String row = pay(s, true).get("transactionId").asString();

        assertThat(s.owner().delete("/api/transactions/" + row).status()).isEqualTo(204);
        assertThat(accountBalance(s.owner(), s.checking())).isEqualByComparingTo(checking);
        assertThat(accountBalance(s.owner(), s.savings())).isEqualByComparingTo(savings);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND (status = 'PAID' OR fund_covered IS NOT NULL)",
                                Long.class,
                                s.bill()))
                .isZero();
    }

    @Test
    void forgetting_the_date_removes_the_payment_and_the_move() {
        Setup s = saving("250.00");
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        pay(s, true);

        assertThat(s.owner().delete("/api/bills/" + s.bill() + "/occurrences/" + today()).status())
                .isEqualTo(204);
        assertThat(accountBalance(s.owner(), s.checking())).isEqualByComparingTo(checking);
        assertThat(accountBalance(s.owner(), s.savings())).isEqualByComparingTo(savings);
    }

    @Test
    void detaching_a_linked_payment_unpays_it_and_removes_the_move_it_recorded() {
        Setup s = saving("250.00");
        UUID row = createTransaction(s.owner(), s.checking(), today().toString(), "-600.00", null);
        ApiResponse linked =
                s.owner()
                        .put(
                                "/api/bills/" + s.bill() + "/occurrences/" + today(),
                                "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(row));
        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        assertThat(moveLater(s, null).status()).isEqualTo(200);

        assertThat(s.owner().delete("/api/transactions/" + row + "/plan-link").status())
                .isIn(200, 204);
        assertThat(accountBalance(s.owner(), s.checking())).isEqualByComparingTo(checking);
        assertThat(accountBalance(s.owner(), s.savings())).isEqualByComparingTo(savings);
    }

    @Test
    void the_move_back_cannot_be_deleted_on_its_own() {
        Setup s = saving("250.00");
        String leg = pay(s, true).get("fundMoveTransactionId").asString();
        UUID group =
                jdbc.queryForObject(
                        "SELECT transfer_group_id FROM transactions WHERE id = ?::uuid",
                        UUID.class,
                        leg);
        assertThat(s.owner().delete("/api/transfers/" + group).status()).isEqualTo(409);
    }

    // ----------------------------------------------------------------------------- the caps

    @Test
    void two_earmarks_cannot_claim_the_same_money() {
        Setup s = saving(null);
        BigDecimal savings = accountBalance(s.owner(), s.savings());

        assertThat(setAside(s.owner(), s.bill(), savings.toPlainString(), s.savings()).status())
                .isEqualTo(201);
        ApiResponse again = setAside(s.owner(), s.bill(), "1.00", s.savings());
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body()).contains("more-than-unclaimed");
    }

    @Test
    void a_transfer_and_an_earmark_claim_only_what_savings_holds() {
        Setup s = saving("50.00");
        BigDecimal savings = accountBalance(s.owner(), s.savings());
        BigDecimal unclaimed = savings.subtract(bd("50"));

        assertThat(setAside(s.owner(), s.bill(), unclaimed.toPlainString(), s.savings()).status())
                .isEqualTo(201);
        assertThat(setAside(s.owner(), s.bill(), "1.00", s.savings()).status()).isEqualTo(400);
    }

    @Test
    void a_linked_bank_transfer_is_not_deleted_while_it_is_the_move() {
        // N3: an import undo, or a person, reaching it is told to undo the payment first.
        Setup s = saving("250.00");
        pay(s, false);
        ApiResponse bank =
                s.owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"250.00\"}"
                                        .formatted(s.savings(), s.checking(), today()));
        UUID group = UUID.fromString(bank.stringField("id"));
        UUID arriving =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE transfer_group_id = ? AND amount > 0",
                        UUID.class,
                        group);
        assertThat(moveLater(s, arriving).status()).isEqualTo(200);

        ApiResponse deleted = s.owner().delete("/api/transfers/" + group);
        assertThat(deleted.status()).isEqualTo(409);
        assertThat(json(deleted).get("code").asString()).isEqualTo("transaction-recorded-by-bill");
        assertThat(json(deleted).get("params").get("reason").asString())
                .isEqualTo("bill-fund-move");
    }

    @Test
    void the_savings_account_keeps_its_currency_while_a_fund_is_kept_in_it() {
        Setup s = saving(null);
        long version = s.owner().get("/api/accounts/" + s.savings()).numberField("version");
        ApiResponse changed =
                s.owner()
                        .patch(
                                "/api/accounts/" + s.savings(),
                                "{\"version\":%d,\"currency\":\"EUR\"}".formatted(version));
        assertThat(changed.status()).isEqualTo(409);
        assertThat(changed.body()).contains("account-saves-for-a-bill");
    }

    @Test
    void the_savings_account_is_not_deleted_from_under_the_fund() {
        Setup s = saving(null);
        ApiResponse deleted = s.owner().delete("/api/accounts/" + s.savings());
        assertThat(deleted.status()).isEqualTo(409);
        assertThat(deleted.body()).contains("account-saves-for-a-bill");
        assertThat(s.owner().get("/api/bills?period=" + now()).status()).isEqualTo(200);
    }

    // ----------------------------------------------------------------------------- linking

    @Test
    void a_set_aside_can_link_the_banks_money_in_savings_and_moves_nothing() {
        Setup s = saving(null);
        UUID deposit = createTransaction(s.owner(), s.savings(), today().toString(), "80.00", null);
        BigDecimal checking = accountBalance(s.owner(), s.checking());
        BigDecimal savings = accountBalance(s.owner(), s.savings());

        ApiResponse linked =
                s.owner()
                        .post(
                                "/api/bills/" + s.bill() + "/set-asides",
                                "{\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), deposit));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(linked.body()).contains("\"recordedTransaction\":false");
        assertThat(accountBalance(s.owner(), s.checking())).isEqualByComparingTo(checking);
        assertThat(accountBalance(s.owner(), s.savings())).isEqualByComparingTo(savings);
        JsonNode saveUp = null;
        for (JsonNode bill : ok(s.owner().get("/api/bills?period=" + now())).get("content")) {
            if (bill.get("id").asString().equals(s.bill().toString())) {
                saveUp = bill.get("saveUp");
            }
        }
        assertThat(saveUp).isNotNull();
        assertThat(bd(saveUp.get("setAside").asString())).isEqualByComparingTo("80");
    }

    // ----------------------------------------------------------------------- another household

    @Test
    void another_households_accounts_rows_and_set_asides_are_not_found() {
        Setup s = saving("100.00");
        UUID[] theirs = seedASecondHousehold();
        UUID theirAccount = theirs[0];
        UUID theirRow = theirs[1];

        assertThat(setAside(s.owner(), s.bill(), "10.00", theirAccount).status()).isEqualTo(404);
        assertThat(
                        s.owner()
                                .post(
                                        "/api/bills/" + s.bill() + "/set-asides",
                                        "{\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                                .formatted(today(), theirRow))
                                .status())
                .isEqualTo(404);
        pay(s, false);
        assertThat(moveLater(s, theirRow).status()).isEqualTo(404);
        assertThat(s.owner().delete("/api/bills/" + s.bill() + "/set-asides/" + theirs[2]).status())
                .isEqualTo(404);
        assertThat(
                        s.owner()
                                .post(
                                        "/api/bills",
                                        """
                                        {"name":"Water","expectedAmount":"120.00",
                                         "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                                         "saveUp":{"accountId":"%s"}}
                                        """
                                                .formatted(today(), theirAccount))
                                .status())
                .isEqualTo(404);
    }

    /** Another household with an account, a money-in row in it, and a goal contribution. */
    private UUID[] seedASecondHousehold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        UUID goal = UUID.randomUUID();
        UUID contribution = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-hopper@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'GBP')",
                                    household,
                                    ELSEWHERE);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Their savings',"
                                            + " 'SAVINGS', 'GBP', 500)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount, status) VALUES (?, ?, ?, ?, 250,"
                                            + " 'CLEARED')",
                                    row,
                                    household,
                                    account,
                                    today());
                            jdbc.update(
                                    "INSERT INTO goals (id, household_id, name, currency,"
                                            + " target_amount, starting_amount) VALUES (?, ?,"
                                            + " 'Theirs', 'GBP', 100, 0)",
                                    goal,
                                    household);
                            jdbc.update(
                                    "INSERT INTO goal_contributions (id, household_id, goal_id,"
                                            + " contributed_on, period, amount, provenance)"
                                            + " VALUES (?, ?, ?, ?, ?, 5, 'USER_LOGGED')",
                                    contribution,
                                    household,
                                    goal,
                                    today(),
                                    today().withDayOfMonth(1));
                        });
        return new UUID[] {account, row, contribution};
    }
}
