package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * <b>Another household's bill, item, account or row is indistinguishable from one that never
 * existed</b> on every statement-name route (#163): a real signed-in owner sending real ids of a
 * second household gets {@code 404 not-found}, never {@code 403}, and nothing of theirs changes.
 *
 * <p>Seeding the second household drops {@code uq_households_singleton} for the test and puts it
 * back after, as {@code AccountCrossHouseholdIT} does and for the reasons it gives.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillMatchCrossHouseholdIT extends ApiTestBase {

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    /** Their bill, account, row, a question and a mark. */
    private record Theirs(UUID bill, UUID account, UUID row, UUID asked, UUID marked) {}

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    private static void notFound(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(404);
        assertThat(response.stringField("code")).isEqualTo("not-found");
    }

    @Test
    void their_bill_is_not_found_on_every_statement_name_route() {
        Household home = seedHousehold();
        Theirs theirs = seedTheirs();

        notFound(home.owner().get("/api/bills/" + theirs.bill() + "/statement-names"));
        notFound(
                home.owner()
                        .put(
                                "/api/bills/" + theirs.bill() + "/statement-names",
                                "{\"names\":[{\"matchText\":\"VOLTA\"}]}"));
        notFound(
                home.owner()
                        .post(
                                "/api/bills/" + theirs.bill() + "/statement-names",
                                "{\"matchText\":\"VOLTA\"}"));
        assertThat(count("bill_statement_names")).isZero();
    }

    @Test
    void their_items_are_not_found_and_stay_as_they_were() {
        Household home = seedHousehold();
        Theirs theirs = seedTheirs();

        notFound(home.owner().post("/api/bill-matches/" + theirs.marked() + "/undo", null));
        notFound(
                home.owner()
                        .post(
                                "/api/bill-matches/" + theirs.asked() + "/mark-paid",
                                "{\"billId\":\""
                                        + theirs.bill()
                                        + "\",\"dueDate\":\"2026-11-01\"}"));
        notFound(home.owner().post("/api/bill-matches/" + theirs.asked() + "/not-this-bill", null));
        notFound(
                home.owner()
                        .post(
                                "/api/bill-matches/reviewed",
                                "{\"ids\":[\"" + theirs.marked() + "\"]}"));

        assertThat(
                        jdbc.queryForList(
                                "SELECT kind FROM bill_match_outcomes WHERE household_id <> ?"
                                        + " AND reviewed_at IS NULL ORDER BY kind",
                                String.class,
                                householdIdOf()))
                .containsExactly("ASKED", "MARKED");
        assertThat(home.owner().get("/api/bill-matches").body())
                .doesNotContain(theirs.asked().toString())
                .doesNotContain(theirs.marked().toString());
    }

    @Test
    void their_account_and_row_are_not_found_when_matching_a_bill_of_ours() {
        Household home = seedHousehold();
        Theirs theirs = seedTheirs();
        ApiResponse ours =
                home.owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"VOLTA","expectedAmount":"65.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                                """);
        assertThat(ours.status()).as(ours.body()).isEqualTo(201);
        String bill = ours.stringField("id");

        notFound(
                home.owner()
                        .post(
                                "/api/bills/" + bill + "/statement-names",
                                "{\"matchText\":\"VOLTA\",\"accountId\":\""
                                        + theirs.account()
                                        + "\"}"));
        notFound(
                home.owner()
                        .post(
                                "/api/bills/" + bill + "/statement-names",
                                "{\"matchText\":\"VOLTA\",\"transactionId\":\""
                                        + theirs.row()
                                        + "\"}"));
        notFound(
                home.owner()
                        .put(
                                "/api/bills/" + bill + "/statement-names",
                                "{\"names\":[{\"matchText\":\"VOLTA\",\"accountId\":\""
                                        + theirs.account()
                                        + "\"}]}"));
        assertThat(count("bill_statement_names")).isZero();
        assertThat(count("bill_match_outcomes")).as("only theirs").isEqualTo(2);
    }

    @Test
    void really_has_two_households() {
        seedHousehold();
        seedTheirs();

        assertThat(count("households")).isEqualTo(2);
    }

    /**
     * Their mortgage: a held bill date ("was your payment on the 3rd the 19th's?") and its payment.
     */
    private record TheirQuestion(UUID debt, UUID occurrence, UUID payment) {}

    private TheirQuestion seedTheirQuestion() {
        Theirs theirs = seedTheirs();
        UUID household =
                jdbc.queryForObject(
                        "SELECT id FROM households WHERE name = ?", UUID.class, THEIR_HOUSEHOLD);
        TheirQuestion question =
                new TheirQuestion(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO debts (id, household_id, name, kind, type,"
                                            + " currency, apr, minimum_payment, anchor_balance,"
                                            + " anchor_date, balance_source, bill_id) VALUES (?, ?,"
                                            + " 'Mortgage', 'INSTALLMENT', 'MORTGAGE', 'GBP', 6.000,"
                                            + " 65.0000, 10000.0000, DATE '2026-08-01',"
                                            + " 'CONFIRMED', ?)",
                                    question.debt(),
                                    household,
                                    theirs.bill());
                            jdbc.update(
                                    "INSERT INTO bill_occurrences (id, household_id, bill_id,"
                                            + " period, due_date, expected_amount, status,"
                                            + " actual_amount, paid_date, transaction_id,"
                                            + " status_source, debt_payment_held) VALUES (?, ?, ?,"
                                            + " DATE '2026-10-01', DATE '2026-10-01', 65.0000,"
                                            + " 'PAID', 65.0000, DATE '2026-10-02', ?,"
                                            + " 'AUTO_MATCHED', true)",
                                    question.occurrence(),
                                    household,
                                    theirs.bill(),
                                    jdbc.queryForObject(
                                            "SELECT transaction_id FROM bill_match_outcomes"
                                                    + " WHERE id = ?",
                                            UUID.class,
                                            theirs.marked()));
                            jdbc.update(
                                    "INSERT INTO debt_payments (id, household_id, debt_id,"
                                            + " paid_date, amount, interest, principal,"
                                            + " balance_after, provenance) VALUES (?, ?, ?,"
                                            + " DATE '2026-09-10', 65, 0, 65, 9935,"
                                            + " 'USER_LOGGED')",
                                    question.payment(),
                                    household,
                                    question.debt());
                        });
        return question;
    }

    @Test
    void their_bill_date_and_payment_are_not_found_on_yes_no_and_undo_alone_or_mixed() {
        Household home = seedHousehold();
        TheirQuestion theirs = seedTheirQuestion();
        ApiClient owner = home.owner();
        UUID ourDebt = createDebt(owner, "Car loan", "5000.00", "6", "100.00", null);
        ApiResponse logged =
                owner.post(
                        "/api/debts/" + ourDebt + "/payments",
                        "{\"paidDate\":\"2026-09-10\",\"amount\":\"100.00\"}");
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        UUID ourPayment = UUID.fromString(logged.stringField("id"));

        for (UUID payment : new UUID[] {theirs.payment(), ourPayment}) {
            notFound(
                    owner.post(
                            "/api/bill-matches/claims/" + theirs.occurrence() + "/yes",
                            "{\"paymentId\":\"%s\"}".formatted(payment)));
        }
        notFound(owner.post("/api/bill-matches/claims/" + theirs.occurrence() + "/no", "{}"));
        notFound(owner.post("/api/bill-matches/held/" + theirs.occurrence() + "/record", "{}"));
        notFound(owner.post("/api/bill-matches/held/" + theirs.occurrence() + "/leave", "{}"));
        notFound(
                owner.delete("/api/debts/" + ourDebt + "/payments/" + theirs.payment() + "/claim"));
        notFound(
                owner.delete(
                        "/api/debts/"
                                + theirs.debt()
                                + "/payments/"
                                + theirs.payment()
                                + "/claim"));
        notFound(
                owner.delete("/api/debts/" + theirs.debt() + "/payments/" + ourPayment + "/claim"));

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ?",
                                Long.class,
                                theirs.debt()))
                .as("nothing of theirs was logged")
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT claimed_due_date IS NULL FROM debt_payments WHERE id = ?",
                                Boolean.class,
                                theirs.payment()))
                .isTrue();
    }

    private UUID householdIdOf() {
        return jdbc.queryForObject(
                "SELECT id FROM households WHERE name <> ?", UUID.class, THEIR_HOUSEHOLD);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private Theirs seedTheirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        Theirs theirs =
                new Theirs(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID());
        UUID markedRow = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'grace-elsewhere@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Grace''s checking',"
                                            + " 'CHECKING', 'GBP', 100.0000)",
                                    theirs.account(),
                                    household);
                            jdbc.update(
                                    "INSERT INTO bills (id, household_id, name, expected_amount,"
                                            + " schedule, day_of_month) VALUES (?, ?, 'VOLTA',"
                                            + " 65.0000, 'MONTHLY', 1)",
                                    theirs.bill(),
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount) VALUES (?, ?, ?, DATE '2026-11-03',"
                                            + " -142.1000), (?, ?, ?, DATE '2026-10-02', -65.0000)",
                                    theirs.row(),
                                    household,
                                    theirs.account(),
                                    markedRow,
                                    household,
                                    theirs.account());
                            jdbc.update(
                                    "INSERT INTO bill_match_outcomes (id, household_id,"
                                            + " transaction_id, kind, reason, bill_id, due_date)"
                                            + " VALUES (?, ?, ?, 'ASKED', 'OUT_OF_RANGE', ?,"
                                            + " DATE '2026-11-01'), (?, ?, ?, 'MARKED', NULL, ?,"
                                            + " DATE '2026-10-01')",
                                    theirs.asked(),
                                    household,
                                    theirs.row(),
                                    theirs.bill(),
                                    theirs.marked(),
                                    household,
                                    markedRow,
                                    theirs.bill());
                        });
        return theirs;
    }
}
