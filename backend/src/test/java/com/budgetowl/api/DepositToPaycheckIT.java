package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Matching a bank deposit to income (0.10.2): the owner's synced "Northwind Pay" deposit, larger
 * than the paycheck planned, that the phone said nothing could be matched to.
 *
 * <ul>
 *   <li>A paycheck near the date is offered whatever the amount, with what linking adds or takes
 *       from the month's income, and linking counts the deposit's own amount: the account does not
 *       move (the bank's row already moved it), and the month's income and What's left move by the
 *       difference.
 *   <li>"Use this bank deposit instead": a paycheck marked received by hand, whose receipt recorded
 *       its own deposit, takes the bank's row in its place. Only that recorded deposit is removed
 *       (ADR-0045), so the account counts the money once. Refused, with nothing changed, for a
 *       deposit a person edited or the bank reconciled; another household's paycheck is a 404 and a
 *       {@code VIEWER} is a 403.
 *   <li>An irregular source is offered on the deposit's date, and the wider list reaches a paycheck
 *       months away.
 * </ul>
 *
 * <p>Every case asserts the account balance (CLAUDE.md rule 13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"PlanLinkService#replaceRecordedDeposit", "IncomeService#replaceRecordedDeposit"},
        writers = {
            com.budgetowl.planlink.service.PlanLinkService.class,
            com.budgetowl.income.service.IncomeService.class
        })
class DepositToPaycheckIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private PlatformTransactionManager transactionManager;

    private static YearMonth month() {
        return YearMonth.from(LocalDate.now(ZoneOffset.UTC));
    }

    /** The paycheck's date: the 1st of this month, never in the future. */
    private static LocalDate payDate() {
        return month().atDay(1);
    }

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // -------------------------------------------------------------- a deposit of another size

    @Test
    void a_deposit_larger_than_planned_is_offered_and_linking_counts_the_extra_as_income() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Paycheck", "2000.00", checking, monthly());
        UUID deposit = deposit(household.owner(), checking, payDate(), "2150.00", "Northwind Pay");
        BigDecimal balance = accountBalance(household.owner(), checking);
        BigDecimal incomeBefore = summaryFigure(household.owner(), "income");
        BigDecimal leftBefore = summaryFigure(household.owner(), "left");

        JsonNode found = candidates(household.owner(), deposit, false);

        assertThat(found.get("kind").asString()).isEqualTo("INCOME");
        JsonNode first = found.at("/income/0");
        assertThat(first.get("incomeSourceId").asString()).isEqualTo(pay.toString());
        assertThat(first.get("payDate").asString()).isEqualTo(payDate().toString());
        // The amount keeps nothing out; it says by how much it differs.
        assertThat(first.get("amountMatches").asBoolean()).isFalse();
        assertThat(first.get("amountDifference").asString()).isEqualTo("150.0000");
        // The payee is not the source's name, so nothing is pre-picked for the person.
        assertThat(first.get("suggested").asBoolean()).isFalse();
        assertThat(found.get("received")).isEmpty();
        assertThat(found.get("wider").asBoolean()).isFalse();

        ApiResponse linked = attach(household.owner(), deposit, pay, payDate(), false);

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.stringField("amount")).isEqualTo("2150.0000");
        JsonNode paycheck = paycheck(household.owner(), payDate());
        assertThat(paycheck.get("receivedAmount").asString()).isEqualTo("2150.0000");
        assertThat(paycheck.get("transactionId").asString()).isEqualTo(deposit.toString());
        // The bank's row already moved the account; linking moves nothing.
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
        // The month counted the plan's $2,000.00; now it counts the $2,150.00 that arrived.
        assertThat(summaryFigure(household.owner(), "income"))
                .isEqualByComparingTo(incomeBefore.add(new BigDecimal("150.00")));
        assertThat(summaryFigure(household.owner(), "left"))
                .isEqualByComparingTo(leftBefore.add(new BigDecimal("150.00")));
    }

    @Test
    void a_deposit_smaller_than_planned_says_how_much_less_and_counts_what_arrived() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Paycheck", "2000.00", checking, monthly());
        UUID deposit = deposit(household.owner(), checking, payDate(), "1950.00", "Northwind Pay");
        BigDecimal balance = accountBalance(household.owner(), checking);
        BigDecimal leftBefore = summaryFigure(household.owner(), "left");

        JsonNode first = candidates(household.owner(), deposit, false).at("/income/0");

        assertThat(first.get("amountDifference").asString()).isEqualTo("-50.0000");
        assertThat(attach(household.owner(), deposit, pay, payDate(), false).status())
                .isEqualTo(200);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
        assertThat(summaryFigure(household.owner(), "left"))
                .isEqualByComparingTo(leftBefore.subtract(new BigDecimal("50.00")));
    }

    @Test
    void a_deposit_within_the_plan_has_no_difference() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        income(household.owner(), "Paycheck", "2000.00", checking, monthly());
        UUID deposit = deposit(household.owner(), checking, payDate(), "2000.00", "Northwind Pay");

        JsonNode first = candidates(household.owner(), deposit, false).at("/income/0");

        assertThat(first.get("amountMatches").asBoolean()).isTrue();
        assertThat(first.get("amountDifference").isNull()).isTrue();
    }

    // ------------------------------------------------------- use this bank deposit instead

    @Test
    void the_bank_deposit_replaces_the_one_marking_received_recorded_and_counts_once() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Northwind Pay", "2000.00", checking, monthly());
        UUID recorded = receiveRecording(household.owner(), pay, "2000.00");
        BigDecimal opening =
                accountBalance(household.owner(), checking).subtract(new BigDecimal("2000.00"));
        UUID bank = deposit(household.owner(), checking, payDate(), "2150.00", "NORTHWIND PAY");
        // Both rows count until it is settled: the money looks like it arrived twice.
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(opening.add(new BigDecimal("4150.00")));
        long rows = count("transactions");

        JsonNode found = candidates(household.owner(), bank, false);

        // Received already, so it is not an open paycheck any more, but it is offered to replace.
        for (JsonNode each : found.get("income")) {
            assertThat(each.get("payDate").asString()).isNotEqualTo(payDate().toString());
        }
        JsonNode offer = found.at("/received/0");
        assertThat(offer.get("incomeSourceId").asString()).isEqualTo(pay.toString());
        assertThat(offer.get("payDate").asString()).isEqualTo(payDate().toString());
        assertThat(offer.get("receivedAmount").asString()).isEqualTo("2000.0000");
        assertThat(offer.get("depositId").asString()).isEqualTo(recorded.toString());
        assertThat(offer.get("depositAccountName").asString()).isEqualTo("Riverbank Checking");
        assertThat(offer.get("replaceable").asBoolean()).isTrue();
        assertThat(offer.get("notReplaceable").isNull()).isTrue();

        ApiResponse swapped = attach(household.owner(), bank, pay, payDate(), true);

        assertThat(swapped.status()).as(swapped.body()).isEqualTo(200);
        assertThat(swapped.stringField("kind")).isEqualTo("INCOME");
        assertThat(swapped.stringField("amount")).isEqualTo("2150.0000");
        // Only the deposit the paycheck recorded is gone; the bank's row stays.
        assertThat(count("transactions")).isEqualTo(rows - 1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id = ?",
                                Long.class,
                                recorded))
                .isZero();
        // Counted once: the bank's $2,150.00, not that and the $2,000.00 recorded by hand.
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(opening.add(new BigDecimal("2150.00")));
        JsonNode paycheck = paycheck(household.owner(), payDate());
        assertThat(paycheck.get("received").asBoolean()).isTrue();
        assertThat(paycheck.get("receivedAmount").asString()).isEqualTo("2150.0000");
        assertThat(paycheck.get("transactionId").asString()).isEqualTo(bank.toString());
        assertThat(paycheck.get("recordedTransaction").asBoolean()).isFalse();
        // A link it did not record: unlinking leaves the bank's row and puts the paycheck back.
        assertThat(household.owner().delete("/api/transactions/" + bank + "/plan-link").status())
                .isEqualTo(204);
        assertThat(paycheck(household.owner(), payDate()).get("received").asBoolean()).isFalse();
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(opening.add(new BigDecimal("2150.00")));
    }

    @Test
    void a_recorded_deposit_a_person_edited_is_not_replaced_and_nothing_changes() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Northwind Pay", "2000.00", checking, monthly());
        UUID recorded = receiveRecording(household.owner(), pay, "2000.00");
        jdbc.update("UPDATE transactions SET note = 'December pay' WHERE id = ?", recorded);
        UUID bank = deposit(household.owner(), checking, payDate(), "2150.00", "NORTHWIND PAY");
        BigDecimal balance = accountBalance(household.owner(), checking);

        JsonNode offer = candidates(household.owner(), bank, false).at("/received/0");
        assertThat(offer.get("replaceable").asBoolean()).isFalse();
        assertThat(offer.get("notReplaceable").asString()).isEqualTo("EDITED");

        ApiResponse refused = attach(household.owner(), bank, pay, payDate(), true);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("deposit-not-replaceable");
        assertThat(JSON.readTree(refused.body()).at("/params/reason").asString())
                .isEqualTo("EDITED");
        assertUnchanged(household.owner(), checking, balance, recorded, bank);
    }

    @Test
    void a_reconciled_recorded_deposit_is_not_replaced_and_nothing_changes() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Northwind Pay", "2000.00", checking, monthly());
        UUID recorded = receiveRecording(household.owner(), pay, "2000.00");
        jdbc.update("UPDATE transactions SET status = 'RECONCILED' WHERE id = ?", recorded);
        UUID bank = deposit(household.owner(), checking, payDate(), "2150.00", "NORTHWIND PAY");
        BigDecimal balance = accountBalance(household.owner(), checking);

        assertThat(
                        candidates(household.owner(), bank, false)
                                .at("/received/0/notReplaceable")
                                .asString())
                .isEqualTo("RECONCILED");

        ApiResponse refused = attach(household.owner(), bank, pay, payDate(), true);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("deposit-not-replaceable");
        assertThat(JSON.readTree(refused.body()).at("/params/reason").asString())
                .isEqualTo("RECONCILED");
        assertUnchanged(household.owner(), checking, balance, recorded, bank);
    }

    @Test
    void a_viewer_cannot_replace_a_deposit_and_nothing_changes() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Northwind Pay", "2000.00", checking, monthly());
        UUID recorded = receiveRecording(household.owner(), pay, "2000.00");
        UUID bank = deposit(household.owner(), checking, payDate(), "2150.00", "NORTHWIND PAY");
        BigDecimal balance = accountBalance(household.owner(), checking);

        // A viewer reads the same offer, and may not act on it.
        assertThat(candidates(household.viewer(), bank, false).get("received")).hasSize(1);
        ApiResponse refused = attach(household.viewer(), bank, pay, payDate(), true);

        assertThat(refused.status()).isEqualTo(403);
        assertUnchanged(household.owner(), checking, balance, recorded, bank);
    }

    @Test
    void another_households_paycheck_is_a_404_and_nothing_changes() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Northwind Pay", "2000.00", checking, monthly());
        UUID recorded = receiveRecording(household.owner(), pay, "2000.00");
        UUID bank = deposit(household.owner(), checking, payDate(), "2150.00", "NORTHWIND PAY");
        BigDecimal balance = accountBalance(household.owner(), checking);
        UUID theirSource = seedTheirPaycheck();

        ApiResponse refused = attach(household.owner(), bank, theirSource, payDate(), true);

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertUnchanged(household.owner(), checking, balance, recorded, bank);
        // Their paycheck and its deposit are untouched too.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM income_receipts WHERE income_source_id = ?",
                                Long.class,
                                theirSource))
                .isEqualTo(1);
    }

    @Test
    void replacing_needs_a_deposit_the_paycheck_recorded() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Northwind Pay", "2000.00", checking, monthly());
        UUID bank = deposit(household.owner(), checking, payDate(), "2150.00", "NORTHWIND PAY");
        BigDecimal balance = accountBalance(household.owner(), checking);

        ApiResponse refused = attach(household.owner(), bank, pay, payDate(), true);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("conflict");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
        assertThat(paycheck(household.owner(), payDate()).get("received").asBoolean()).isFalse();
    }

    @Test
    void the_entry_form_refuses_to_replace_a_deposit() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID pay = income(household.owner(), "Northwind Pay", "2000.00", checking, monthly());
        long rows = count("transactions");

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"%s","amount":"2150.00",
                                 "payeeName":"NORTHWIND PAY",
                                 "planLink":{"incomeSourceId":"%s","payDate":"%s",
                                             "replaceRecordedDeposit":true}}
                                """
                                        .formatted(checking, payDate(), pay, payDate()));

        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(count("transactions")).isEqualTo(rows);
    }

    // ------------------------------------------------------------- the way forward

    @Test
    void an_irregular_source_is_offered_on_the_deposits_own_date_and_can_be_received() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        UUID gigs =
                income(
                        household.owner(),
                        "Gig work",
                        "300.00",
                        checking,
                        "{\"kind\":\"IRREGULAR\"}");
        LocalDate date =
                payDate().plusDays(2).isAfter(LocalDate.now(ZoneOffset.UTC))
                        ? payDate()
                        : payDate().plusDays(2);
        UUID deposit = deposit(household.owner(), checking, date, "340.00", "Riverside Events");
        BigDecimal balance = accountBalance(household.owner(), checking);

        JsonNode first = candidates(household.owner(), deposit, false).at("/income/0");

        assertThat(first.get("incomeSourceId").asString()).isEqualTo(gigs.toString());
        assertThat(first.get("payDate").asString()).isEqualTo(date.toString());
        assertThat(attach(household.owner(), deposit, gigs, date, false).status()).isEqualTo(200);
        JsonNode paycheck = paycheck(household.owner(), date);
        assertThat(paycheck.get("receivedAmount").asString()).isEqualTo("340.0000");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
    }

    @Test
    void the_wider_list_reaches_a_paycheck_months_away() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Riverbank Checking", "4412");
        LocalDate bonusDate = payDate().minusMonths(3);
        UUID bonus =
                income(
                        household.owner(),
                        "Year-end bonus",
                        "500.00",
                        checking,
                        "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"" + bonusDate + "\"}");
        UUID deposit = deposit(household.owner(), checking, payDate(), "500.00", "Northwind Pay");

        JsonNode near = candidates(household.owner(), deposit, false);
        JsonNode wider = candidates(household.owner(), deposit, true);

        assertThat(near.get("income")).isEmpty();
        assertThat(wider.get("wider").asBoolean()).isTrue();
        assertThat(wider.at("/income/0/incomeSourceId").asString()).isEqualTo(bonus.toString());
        assertThat(wider.at("/income/0/payDate").asString()).isEqualTo(bonusDate.toString());
        // Any member may read it, as the near list.
        assertThat(candidates(household.viewer(), deposit, true).get("income")).hasSize(1);
    }

    // ------------------------------------------------------------------------------ helpers

    private void assertUnchanged(
            ApiClient client, UUID account, BigDecimal balance, UUID recorded, UUID bank) {
        assertThat(accountBalance(client, account)).isEqualByComparingTo(balance);
        JsonNode paycheck = paycheck(client, payDate());
        assertThat(paycheck.get("transactionId").asString()).isEqualTo(recorded.toString());
        assertThat(paycheck.get("recordedTransaction").asBoolean()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id IN (?, ?)",
                                Long.class,
                                recorded,
                                bank))
                .isEqualTo(2);
    }

    private static String monthly() {
        return "{\"kind\":\"MONTHLY\",\"dayOfMonth\":1}";
    }

    private UUID income(
            ApiClient client, String name, String amount, UUID account, String schedule) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        """
                        {"name":"%s","amount":"%s","accountId":"%s","schedule":%s}
                        """
                                .formatted(name, amount, account, schedule));
        if (response.status() != 201) {
            throw new AssertionError("could not create an income source: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /** Marks the paycheck received by hand, recording its own deposit (#87). */
    private UUID receiveRecording(ApiClient client, UUID source, String amount) {
        ApiResponse received =
                client.put(
                        "/api/income/" + source + "/paychecks/" + payDate(),
                        "{\"receivedAmount\":\"%s\",\"recordDeposit\":true,\"requireDeposit\":true}"
                                .formatted(amount));
        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(received.body()).contains("\"recordedTransaction\":true");
        return UUID.fromString(received.stringField("transactionId"));
    }

    private UUID deposit(
            ApiClient client, UUID account, LocalDate date, String amount, String payee) {
        ApiResponse response =
                client.post(
                        "/api/transactions",
                        """
                        {"accountId":"%s","date":"%s","amount":"%s","payeeName":"%s"}
                        """
                                .formatted(account, date, amount, payee));
        if (response.status() != 201) {
            throw new AssertionError("could not create a transaction: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private ApiResponse attach(
            ApiClient client, UUID transaction, UUID source, LocalDate payDate, boolean replace) {
        return client.post(
                "/api/transactions/" + transaction + "/plan-link",
                "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"%s}"
                        .formatted(
                                source,
                                payDate,
                                replace ? ",\"replaceRecordedDeposit\":true" : ""));
    }

    private JsonNode candidates(ApiClient client, UUID transaction, boolean wider) {
        ApiResponse response =
                client.get(
                        "/api/transactions/"
                                + transaction
                                + "/plan-candidates"
                                + (wider ? "?wider=true" : ""));
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private JsonNode paycheck(ApiClient client, LocalDate date) {
        ApiResponse page = client.get("/api/income?period=" + YearMonth.from(date));
        assertThat(page.status()).as(page.body()).isEqualTo(200);
        for (JsonNode source : JSON.readTree(page.body()).get("content")) {
            for (JsonNode each : source.get("paychecks")) {
                if (date.toString().equals(each.get("payDate").asString())) {
                    return each;
                }
            }
        }
        throw new AssertionError("no paycheck on " + date + " in " + page.body());
    }

    private BigDecimal summaryFigure(ApiClient client, String field) {
        ApiResponse summary = client.get("/api/periods/" + month() + "/summary");
        assertThat(summary.status()).as(summary.body()).isEqualTo(200);
        return new BigDecimal(summary.stringField(field));
    }

    /**
     * A second household with a paycheck received and its deposit recorded, never to be reached.
     */
    private UUID seedTheirPaycheck() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID transaction = UUID.randomUUID();
        UUID source = UUID.randomUUID();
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
                                            + " amount) VALUES (?, ?, ?, ?, 2000.00)",
                                    transaction,
                                    household,
                                    account,
                                    payDate());
                            jdbc.update(
                                    "INSERT INTO income_sources (id, household_id, name, amount,"
                                            + " schedule, day_of_month, account_id) VALUES (?, ?,"
                                            + " 'Their pay', 2000, 'MONTHLY', 1, ?)",
                                    source,
                                    household,
                                    account);
                            jdbc.update(
                                    "INSERT INTO income_receipts (id, household_id,"
                                            + " income_source_id, pay_date, received_amount,"
                                            + " transaction_id, recorded_transaction) VALUES (?, ?,"
                                            + " ?, ?, 2000, ?, true)",
                                    UUID.randomUUID(),
                                    household,
                                    source,
                                    payDate(),
                                    transaction);
                        });
        return source;
    }
}
