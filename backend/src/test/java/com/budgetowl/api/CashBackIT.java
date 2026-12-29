package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cash back on a credit card (#148, docs/features/money-flow.md, "Cash back"): a statement credit
 * or a deposit, owned by its record (ADR-0045), counted as money in and never as spending reversed,
 * and the bank's own row used when it is already there (rule 30).
 *
 * <p>Every money case asserts the account balances, not only the record.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CashBackIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    @Autowired private PlatformTransactionManager transactionManager;

    // ------------------------------------------------------------------------ where it goes

    @Test
    void a_statement_credit_lowers_what_the_card_owes_and_undo_puts_it_back() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "-500.00");

        ApiResponse recorded = record(owner, card, "25.50", today(), null);

        assertThat(recorded.status()).as(recorded.body()).isEqualTo(201);
        assertThat(recorded.header("Location").orElseThrow())
                .endsWith("/api/accounts/" + card + "/cash-back/" + recorded.stringField("id"));
        assertThat(recorded.body()).contains("\"statementCredit\":true");
        assertThat(recorded.body()).contains("\"recordedTransaction\":true");
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("-474.5000");
        assertThat(owed(owner, card)).isEqualTo("474.5000");
        UUID row = UUID.fromString(recorded.stringField("transactionId"));
        JsonNode ledgerRow = read(owner.get("/api/transactions/" + row));
        assertThat(ledgerRow.get("amount").asString()).isEqualTo("25.5000");
        assertThat(categoryOf(row)).isEqualTo("Cash back");
        assertThat(kindOf(row)).isEqualTo("INCOME");

        ApiResponse undone = undo(owner, card, recorded.stringField("id"));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("-500.0000");
        assertThat(rows()).isZero();
        assertThat(count("card_cash_backs")).isZero();
    }

    @Test
    void a_deposit_records_money_in_the_chosen_account_and_undo_removes_only_that() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "-500.00");
        UUID checking = createAccount(owner, "Checking", null);
        UUID coffee = createTransaction(owner, checking, today().toString(), "-4.00", null);

        ApiResponse recorded = record(owner, card, "40.00", today(), checking);

        assertThat(recorded.status()).as(recorded.body()).isEqualTo(201);
        assertThat(recorded.body()).contains("\"statementCredit\":false");
        assertThat(recorded.stringField("accountName")).isEqualTo("Checking");
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("136.0000");
        assertThat(accountBalance(owner, card))
                .as("the card owes what it did")
                .isEqualByComparingTo("-500.0000");

        assertThat(undo(owner, card, recorded.stringField("id")).status()).isEqualTo(204);

        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("96.0000");
        assertThat(owner.get("/api/transactions/" + coffee).status()).isEqualTo(200);
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void deleting_the_row_from_the_ledger_takes_its_cash_back_with_it() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        ApiResponse recorded = record(owner, card, "10.00", today(), null);

        assertThat(
                        owner.delete("/api/transactions/" + recorded.stringField("transactionId"))
                                .status())
                .isEqualTo(204);

        assertThat(count("card_cash_backs")).isZero();
        assertThat(summary(owner, card).get("thisYear").asString()).isEqualTo("0.0000");
    }

    // ---------------------------------------------------------------------------- the plan

    @Test
    void cash_back_is_money_in_never_spending_reversed_and_moves_nothing_in_the_plan() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID checking = createAccount(owner, "Checking", null);
        createTransaction(owner, card, today().toString(), "-60.00", seededCategoryId("Groceries"));
        String period = "/api/periods/" + month() + "/summary";
        String income = "/api/reports/income-and-spending?from=" + month() + "&to=" + month();
        String spending = "/api/reports/spending-by-category?from=" + month() + "&to=" + month();
        JsonNode periodBefore = read(owner.get(period));
        JsonNode spendingBefore = read(owner.get(spending));
        JsonNode incomeBefore = month(read(owner.get(income)));

        assertThat(record(owner, card, "5.00", today(), null).status()).isEqualTo(201);
        assertThat(record(owner, card, "7.00", today(), checking).status()).isEqualTo(201);

        assertThat(read(owner.get(period)))
                .as("What's left and Spent outside your plan do not move")
                .isEqualTo(periodBefore);
        assertThat(read(owner.get(spending)))
                .as("no category's spending falls")
                .isEqualTo(spendingBefore);
        JsonNode incomeAfter = month(read(owner.get(income)));
        assertThat(new BigDecimal(incomeAfter.get("income").asString()))
                .isEqualByComparingTo(
                        new BigDecimal(incomeBefore.get("income").asString())
                                .add(new BigDecimal("12")));
        assertThat(incomeAfter.get("spending").asString())
                .isEqualTo(incomeBefore.get("spending").asString());
        assertThat(incomeAfter.get("uncategorisedIn").asString())
                .isEqualTo(incomeBefore.get("uncategorisedIn").asString());
        assertThat(
                        read(owner.get("/api/transactions?uncategorised=true"))
                                .get("totalElements")
                                .asLong())
                .isZero();
    }

    // ------------------------------------------------------------------------------ totals

    @Test
    void the_card_and_the_report_total_this_year_and_last_year_per_card() {
        ApiClient owner = seedHousehold().owner();
        UUID travel = card(owner, "Travel Card", "0.00");
        UUID grocery = card(owner, "Grocery Card", "0.00");
        LocalDate lastYear = today().minusYears(1).withDayOfMonth(1);
        record(owner, travel, "10.00", today(), null);
        record(owner, travel, "2.50", today(), null);
        jdbc.update(
                "UPDATE transactions SET date = ? WHERE id = ?",
                lastYear,
                UUID.fromString(
                        record(owner, travel, "30.00", today(), null)
                                .stringField("transactionId")));
        record(owner, grocery, "4.00", today(), null);

        JsonNode summary = summary(owner, travel);
        assertThat(summary.get("year").asInt()).isEqualTo(today().getYear());
        assertThat(summary.get("thisYear").asString()).isEqualTo("12.5000");
        assertThat(summary.get("lastYear").asString()).isEqualTo("30.0000");
        assertThat(summary.get("recent")).hasSize(3);
        assertThat(summary.get("recent").get(0).get("date").asString())
                .isEqualTo(today().toString());

        JsonNode report = read(owner.get("/api/reports/cash-back"));
        assertThat(report.get("cards")).hasSize(2);
        assertThat(report.get("cards").get(0).get("name").asString()).isEqualTo("Travel Card");
        assertThat(report.get("cards").get(0).get("thisYear").asString()).isEqualTo("12.5000");
        assertThat(report.get("cards").get(1).get("thisYear").asString()).isEqualTo("4.0000");
        assertThat(report.get("totals")).hasSize(1);
        assertThat(report.get("totals").get(0).get("currency").asString()).isEqualTo("GBP");
        assertThat(report.get("totals").get(0).get("thisYear").asString()).isEqualTo("16.5000");
        assertThat(report.get("totals").get(0).get("lastYear").asString()).isEqualTo("30.0000");
    }

    @Test
    void a_reward_rate_gives_an_estimate_from_this_months_purchases_and_moves_no_money() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        createTransaction(owner, card, today().withDayOfMonth(1).toString(), "-150.00", null);
        createTransaction(owner, card, today().withDayOfMonth(1).toString(), "-50.33", null);
        // A refund, interest and last month's spending earn nothing in the estimate.
        createTransaction(owner, card, today().withDayOfMonth(1).toString(), "20.00", null);
        assertThat(
                        owner.post(
                                        "/api/accounts/" + card + "/card-charges",
                                        "{\"kind\":\"INTEREST\",\"amount\":\"9.00\",\"date\":\"%s\"}"
                                                .formatted(today()))
                                .status())
                .isEqualTo(201);
        createTransaction(
                owner, card, today().withDayOfMonth(1).minusDays(1).toString(), "-1000.00", null);
        BigDecimal before = accountBalance(owner, card);

        ApiResponse rated = rate(owner, card, "1.5");

        assertThat(rated.status()).as(rated.body()).isEqualTo(200);
        JsonNode summary = JSON.readTree(rated.body());
        assertThat(summary.get("rate").asString()).isEqualTo("1.500");
        assertThat(summary.get("purchasesThisMonth").asString()).isEqualTo("200.3300");
        assertThat(summary.get("estimateThisMonth").asString()).isEqualTo("3.0000");
        assertThat(summary.get("month").asString()).isEqualTo(month().toString());
        assertThat(accountBalance(owner, card)).isEqualByComparingTo(before);
        assertThat(count("card_cash_backs")).isZero();

        JsonNode cleared = JSON.readTree(rate(owner, card, null).body());
        assertThat(cleared.get("rate").isNull()).isTrue();
        assertThat(cleared.get("estimateThisMonth").isNull()).isTrue();
    }

    @Test
    void a_rate_out_of_range_or_on_an_account_that_is_not_a_card_is_refused() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID checking = createAccount(owner, "Checking", null);

        assertThat(rate(owner, card, "0").status()).isEqualTo(400);
        assertThat(rate(owner, card, "100.5").status()).isEqualTo(400);
        assertThat(rate(owner, card, "abc").stringField("field")).isEqualTo("rate");
        assertThat(rate(owner, checking, "1.5").status()).isEqualTo(404);
        assertThat(rate(owner, card, "100").status()).isEqualTo(200);
    }

    @Test
    void a_card_that_stops_being_a_card_loses_its_rate() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        rate(owner, card, "2");
        long version = owner.get("/api/accounts/" + card).numberField("version");

        ApiResponse changed =
                owner.patch(
                        "/api/accounts/" + card,
                        "{\"version\":%d,\"type\":\"CHECKING\"}".formatted(version));

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT cash_back_rate FROM accounts WHERE id = ?",
                                BigDecimal.class,
                                card))
                .isNull();
    }

    @Test
    void a_card_with_cash_back_stays_a_card_until_the_cash_back_is_undone() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        ApiResponse recorded = record(owner, card, "5.00", today(), null);

        ApiResponse refused = changeType(owner, card, "CHECKING");

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("account-has-cash-back");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT type FROM accounts WHERE id = ?", String.class, card))
                .isEqualTo("CREDIT_CARD");

        undo(owner, card, recorded.stringField("id"));
        assertThat(changeType(owner, card, "CHECKING").status()).isEqualTo(200);
    }

    @Test
    void a_recorded_cash_back_since_matched_to_the_bank_is_not_undone_here() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        ApiResponse recorded = record(owner, card, "25.00", today(), null);
        UUID row = UUID.fromString(recorded.stringField("transactionId"));
        // "Same one?" answered: the recorded row took the bank's line.
        jdbc.update("UPDATE transactions SET external_id = ? WHERE id = ?", "sfin1:" + row, row);

        ApiResponse refused = undo(owner, card, recorded.stringField("id"));

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("cash-back-transaction-linked");
        assertThat(count("card_cash_backs")).isEqualTo(1);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("25.0000");
        assertThat(categoryOf(row)).isEqualTo("Cash back");

        // Deleting the row from the ledger is the way out, and takes the cash back with it.
        assertThat(owner.delete("/api/transactions/" + row).status()).isEqualTo(204);
        assertThat(count("card_cash_backs")).isZero();
    }

    @Test
    void a_reconciled_recorded_cash_back_is_not_undone_here_either() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        ApiResponse recorded = record(owner, card, "25.00", today(), null);
        jdbc.update(
                "UPDATE transactions SET status = 'RECONCILED' WHERE id = ?",
                UUID.fromString(recorded.stringField("transactionId")));

        ApiResponse refused = undo(owner, card, recorded.stringField("id"));

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("cash-back-transaction-linked");
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("25.0000");
    }

    @Test
    void a_stale_undo_finds_nothing_and_leaves_a_newer_cash_back_on_the_same_row_alone() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID row = bankRow(owner, card, today(), "15.00");
        ApiResponse first = recordWith(owner, card, "15.00", null, token(owner, card, "15.00"));
        assertThat(undo(owner, card, first.stringField("id")).status()).isEqualTo(204);
        ApiResponse second = recordWith(owner, card, "15.00", null, token(owner, card, "15.00"));
        assertThat(second.stringField("transactionId")).isEqualTo(row.toString());

        ApiResponse stale = undo(owner, card, first.stringField("id"));

        assertThat(stale.status()).as(stale.body()).isEqualTo(404);
        assertThat(count("card_cash_backs")).isEqualTo(1);
        assertThat(categoryOf(row))
                .as("the newer cash back keeps its category")
                .isEqualTo("Cash back");
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void two_undos_of_one_cash_back_at_once_act_once() throws Exception {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        String id = record(owner, card, "5.00", today(), null).stringField("id");

        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> undo(owner, card, id).status());
            var b = pool.submit(() -> undo(owner, card, id).status());
            assertThat(java.util.List.of(a.get(), b.get())).containsExactlyInAnyOrder(204, 404);
        } finally {
            pool.shutdown();
        }
        assertThat(rows()).isZero();
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("0.0000");
    }

    // -------------------------------------------------------------------------- validation

    @Test
    void an_amount_that_is_not_above_zero_or_a_date_not_yet_come_is_refused_naming_the_field() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");

        assertThat(record(owner, card, "0", today(), null).stringField("field"))
                .isEqualTo("amount");
        assertThat(record(owner, card, "-5.00", today(), null).stringField("field"))
                .isEqualTo("amount");
        ApiResponse future = record(owner, card, "5.00", today().plusDays(3), null);
        assertThat(future.status()).isEqualTo(400);
        assertThat(future.stringField("field")).isEqualTo("date");
        assertThat(record(owner, card, "5.00", LocalDate.of(1800, 1, 1), null).status())
                .isEqualTo(400);
        assertThat(
                        owner.post(
                                        "/api/accounts/" + card + "/cash-back",
                                        "{\"amount\":\"5.00\",\"date\":\"%s\",\"surprise\":1}"
                                                .formatted(today()))
                                .status())
                .isEqualTo(400);
        assertThat(rows()).isZero();
    }

    @Test
    void a_deposit_into_another_currency_or_an_archived_account_is_refused() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID euros = account(owner, "Euros", "CHECKING", "EUR", "0.00");
        UUID old = createAccount(owner, "Old", null);
        archive(owner, old);

        ApiResponse foreign = record(owner, card, "5.00", today(), euros);
        assertThat(foreign.status()).isEqualTo(400);
        assertThat(foreign.stringField("reason")).isEqualTo("currency-mismatch");
        assertThat(record(owner, card, "5.00", today(), old).status()).isEqualTo(409);
        assertThat(rows()).isZero();
    }

    @Test
    void an_account_that_is_not_a_card_or_not_this_households_is_not_found() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID card = card(owner, "Travel Card", "0.00");

        assertThat(record(owner, checking, "5.00", today(), null).status()).isEqualTo(404);
        assertThat(owner.get("/api/accounts/" + checking + "/cash-back").status()).isEqualTo(404);
        assertThat(record(owner, UUID.randomUUID(), "5.00", today(), null).status()).isEqualTo(404);
        assertThat(record(owner, card, "5.00", today(), UUID.randomUUID()).status()).isEqualTo(404);
        assertThat(undo(owner, card, UUID.randomUUID().toString()).status()).isEqualTo(404);
        assertThat(rows()).isZero();
    }

    @Test
    void a_cash_back_is_undone_only_from_its_own_card() {
        ApiClient owner = seedHousehold().owner();
        UUID travel = card(owner, "Travel Card", "0.00");
        UUID grocery = card(owner, "Grocery Card", "0.00");
        ApiResponse recorded = record(owner, travel, "5.00", today(), null);

        assertThat(undo(owner, grocery, recorded.stringField("id")).status()).isEqualTo(404);
        assertThat(count("card_cash_backs")).isEqualTo(1);
    }

    @Test
    void an_archived_card_records_nothing_but_still_shows_and_undoes() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        ApiResponse recorded = record(owner, card, "5.00", today(), null);
        archive(owner, card);

        assertThat(record(owner, card, "5.00", today(), null).status()).isEqualTo(409);
        assertThat(summary(owner, card).get("thisYear").asString()).isEqualTo("5.0000");
        assertThat(undo(owner, card, recorded.stringField("id")).status()).isEqualTo(204);
    }

    // ---------------------------------------------------------------------------- the role

    @Test
    void a_viewer_reads_cash_back_and_writes_nothing() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        ApiResponse recorded = record(household.owner(), card, "5.00", today(), null);

        assertThat(household.viewer().get("/api/accounts/" + card + "/cash-back").status())
                .isEqualTo(200);
        assertThat(household.viewer().get("/api/reports/cash-back").status()).isEqualTo(200);
        assertThat(record(household.viewer(), card, "5.00", today(), null).status()).isEqualTo(403);
        assertThat(undo(household.viewer(), card, recorded.stringField("id")).status())
                .isEqualTo(403);
        assertThat(rate(household.viewer(), card, "1.5").status()).isEqualTo(403);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("5.0000");
        assertThat(count("card_cash_backs")).isEqualTo(1);
    }

    @Test
    void a_member_records_and_undoes_cash_back() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");

        ApiResponse recorded = record(household.member(), card, "5.00", today(), null);

        assertThat(recorded.status()).isEqualTo(201);
        assertThat(undo(household.member(), card, recorded.stringField("id")).status())
                .isEqualTo(204);
    }

    @Test
    void the_phone_records_cash_back_and_is_refused_as_a_viewer_exactly_as_the_web_is() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Phone");

        assertThat(record(viewerPhone, card, "5.00", today(), null).status()).isEqualTo(403);
        assertThat(record(phone, card, "5.00", today(), null).status()).isEqualTo(201);
        assertThat(phone.get("/api/accounts/" + card + "/cash-back").status()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("5.0000");
    }

    @Test
    void cash_back_needs_a_signed_in_caller_and_a_csrf_token_on_the_session() {
        seedHousehold();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        UUID card = card(owner, "Travel Card", "0.00");

        assertThat(anonymous().get("/api/accounts/" + card + "/cash-back").status()).isEqualTo(401);
        assertThat(anonymous().get("/api/reports/cash-back").status()).isEqualTo(401);
        assertThat(
                        owner.withoutCsrfToken()
                                .post(
                                        "/api/accounts/" + card + "/cash-back",
                                        "{\"amount\":\"5.00\",\"date\":\"%s\"}".formatted(today()))
                                .status())
                .isEqualTo(403);
        assertThat(rows()).isZero();
    }

    @Test
    void another_households_card_and_cash_back_are_not_found() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        ApiResponse recorded = record(owner, card, "5.00", today(), null);
        UUID stranger = UUID.randomUUID();
        UUID them = UUID.randomUUID();
        UUID theirs = UUID.randomUUID();
        // Another household's card, written straight in: an instance holds one household.
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        try {
            // In one transaction: a household may not be left without an owner at commit.
            new TransactionTemplate(transactionManager)
                    .executeWithoutResult(
                            status -> {
                                jdbc.update(
                                        "INSERT INTO users (id, email, display_name)"
                                                + " VALUES (?, 'their-owner@example.com', 'Them')",
                                        them);
                                jdbc.update(
                                        "INSERT INTO households (id, name, base_currency)"
                                                + " VALUES (?, 'Theirs', 'GBP')",
                                        stranger);
                                jdbc.update(
                                        "INSERT INTO household_members (id, household_id,"
                                                + " user_id, role) VALUES (?, ?, ?, 'OWNER')",
                                        UUID.randomUUID(),
                                        stranger,
                                        them);
                                jdbc.update(
                                        "INSERT INTO accounts (id, household_id, name, type,"
                                                + " currency, opening_balance)"
                                                + " VALUES (?, ?, 'Theirs', 'CREDIT_CARD', 'GBP', 0)",
                                        theirs,
                                        stranger);
                            });

            assertThat(owner.get("/api/accounts/" + theirs + "/cash-back").status()).isEqualTo(404);
            assertThat(record(owner, theirs, "5.00", today(), null).status()).isEqualTo(404);
            assertThat(record(owner, card, "5.00", today(), theirs).status()).isEqualTo(404);
            assertThat(undo(owner, theirs, recorded.stringField("id")).status()).isEqualTo(404);
            assertThat(read(owner.get("/api/reports/cash-back")).get("cards")).hasSize(1);
        } finally {
            jdbc.update("DELETE FROM households WHERE id = ?", stranger);
            jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
        }
    }

    // ------------------------------------------------------------------------- the one owner

    @Test
    void cash_back_cannot_be_paired_linked_to_a_bill_or_turned_into_spending() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID checking = createAccount(owner, "Checking", null);
        UUID row =
                UUID.fromString(
                        record(owner, card, "20.00", today(), null).stringField("transactionId"));
        UUID out = createTransaction(owner, checking, today().toString(), "-20.00", null);

        ApiResponse paired =
                owner.post(
                        "/api/transactions/" + out + "/pair",
                        "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                .formatted(row, version(owner, out), version(owner, row)));
        assertThat(paired.status()).as(paired.body()).isEqualTo(409);
        assertThat(paired.stringField("code")).isEqualTo("transaction-already-planned");

        ApiResponse negative =
                owner.patch(
                        "/api/transactions/" + row,
                        "{\"version\":%d,\"amount\":\"-20.00\"}".formatted(version(owner, row)));
        assertThat(negative.status()).as(negative.body()).isEqualTo(400);
        assertThat(negative.stringField("reason")).isEqualTo("cash-back-money-in");

        ApiResponse restated =
                owner.patch(
                        "/api/transactions/" + row,
                        "{\"version\":%d,\"amount\":\"22.00\"}".formatted(version(owner, row)));
        assertThat(restated.status()).as(restated.body()).isEqualTo(200);
        assertThat(summary(owner, card).get("thisYear").asString())
                .as("the row's amount is the cash back's")
                .isEqualTo("22.0000");

        UUID bill = bill(owner, checking);
        ApiResponse linked =
                owner.put(
                        "/api/bills/" + bill + "/occurrences/" + today(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(row));
        assertThat(linked.status()).as(linked.body()).isEqualTo(409);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("22.0000");
    }

    @Test
    void the_database_refuses_a_cash_back_row_turned_negative_or_moved() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID checking = createAccount(owner, "Checking", null);
        UUID row =
                UUID.fromString(
                        record(owner, card, "20.00", today(), null).stringField("transactionId"));

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> jdbc.update("UPDATE transactions SET amount = -20 WHERE id = ?", row))
                .hasMessageContaining("cash back");
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE transactions SET account_id = ? WHERE id = ?",
                                        checking,
                                        row))
                .hasMessageContaining("cash back");
        UUID spend = createTransaction(owner, card, today().toString(), "-3.00", null);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO card_cash_backs (id, household_id,"
                                                + " card_account_id, transaction_id,"
                                                + " recorded_transaction)"
                                                + " SELECT gen_random_uuid(), household_id, ?, ?,"
                                                + " true FROM accounts WHERE id = ?",
                                        card,
                                        spend,
                                        card))
                .hasMessageContaining("cash back");
    }

    @Test
    void a_retried_cash_back_is_recorded_once() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");

        Retry.twice(
                owner,
                "POST",
                "/api/accounts/" + card + "/cash-back",
                "{\"amount\":\"5.00\",\"date\":\"%s\"}".formatted(today()));

        assertThat(rows()).isEqualTo(1);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("5.0000");
    }

    @Test
    void a_retried_cash_back_deposit_moves_the_chosen_account_once() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "-500.00");
        UUID checking = createAccount(owner, "Checking", null);

        Retry.twice(
                owner,
                "POST",
                "/api/accounts/" + card + "/cash-back",
                "{\"amount\":\"40.00\",\"date\":\"%s\",\"depositAccountId\":\"%s\"}"
                        .formatted(today(), checking));

        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("140.0000");
        assertThat(accountBalance(owner, card))
                .as("the card owes what it did")
                .isEqualByComparingTo("-500.0000");
        assertThat(count("card_cash_backs")).isEqualTo(1);
    }

    // ------------------------------------------------------------------- the bank's own row

    @Test
    void the_banks_row_is_used_and_undo_leaves_it() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "-100.00");
        UUID row = bankRow(owner, card, today().minusDays(1), "15.00");
        BigDecimal before = accountBalance(owner, card);
        String token = token(owner, card, "15.00");

        ApiResponse used = recordWith(owner, card, "15.00", null, token);

        assertThat(used.status()).as(used.body()).isEqualTo(201);
        assertThat(used.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(used.body()).contains("\"recordedTransaction\":false");
        assertThat(used.body()).contains("\"fromBank\":true");
        assertThat(used.stringField("date")).isEqualTo(today().minusDays(1).toString());
        assertThat(accountBalance(owner, card))
                .as("nothing new was recorded")
                .isEqualByComparingTo(before);
        assertThat(rows()).isEqualTo(1);
        assertThat(categoryOf(row)).isEqualTo("Cash back");
        assertThat(candidates(owner, card, "15.00")).as("used, so not offered again").isEmpty();

        assertThat(undo(owner, card, used.stringField("id")).status()).isEqualTo(204);

        assertThat(rows()).isEqualTo(1);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo(before);
        assertThat(categoryOf(row)).as("the category it gave the row goes again").isNull();
        assertThat(candidates(owner, card, "15.00")).hasSize(1);
    }

    @Test
    void a_deposit_uses_the_banks_row_in_that_account() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID checking = createAccount(owner, "Checking", null);
        UUID row = bankRow(owner, checking, today(), "30.00");

        ApiResponse used =
                recordWith(owner, card, "30.00", checking, token(owner, checking, "30.00"));

        assertThat(used.status()).as(used.body()).isEqualTo(201);
        assertThat(used.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("130.0000");
        assertThat(summary(owner, card).get("thisYear").asString()).isEqualTo("30.0000");
    }

    @Test
    void a_bank_row_already_filed_keeps_its_category_through_use_and_undo() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID other = createCategory(owner, "Rewards", "INCOME", null);
        UUID row = createTransaction(owner, card, today().toString(), "8.00", other);
        jdbc.update("UPDATE transactions SET external_id = ? WHERE id = ?", "sfin1:" + row, row);

        ApiResponse used = recordWith(owner, card, "8.00", null, token(owner, card, "8.00"));
        assertThat(used.status()).as(used.body()).isEqualTo(201);
        assertThat(categoryOf(row)).isEqualTo("Rewards");

        undo(owner, card, used.stringField("id"));
        assertThat(categoryOf(row)).isEqualTo("Rewards");
    }

    @Test
    void a_stale_or_mismatched_token_is_409_and_writes_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID checking = createAccount(owner, "Checking", null);
        UUID row = bankRow(owner, card, today(), "15.00");
        String token = token(owner, card, "15.00");

        assertStale(recordWith(owner, card, "14.00", null, token));
        assertStale(recordWith(owner, card, "15.00", checking, token));
        assertStale(recordWith(owner, card, "15.00", null, "nonsense"));
        jdbc.update("UPDATE transactions SET version = version + 1 WHERE id = ?", row);
        assertStale(recordWith(owner, card, "15.00", null, token));
        assertThat(rows()).isEqualTo(1);
        assertThat(count("card_cash_backs")).isZero();
    }

    @Test
    void repeating_a_request_that_used_the_banks_row_answers_with_the_one_recorded() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        bankRow(owner, card, today(), "15.00");
        String token = token(owner, card, "15.00");
        ApiResponse first = recordWith(owner, card, "15.00", null, token);

        ApiResponse again = recordWith(owner, card, "15.00", null, token);

        assertThat(again.status()).as(again.body()).isEqualTo(201);
        assertThat(again.stringField("id")).isEqualTo(first.stringField("id"));
        assertThat(count("card_cash_backs")).isEqualTo(1);
        assertStale(recordWith(owner, card, "16.00", null, token));
    }

    @Test
    void
            a_row_another_plan_item_holds_is_not_offered_and_a_cash_back_row_is_not_offered_to_others() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        UUID checking = createAccount(owner, "Checking", null);
        UUID row = bankRow(owner, checking, today(), "-42.00");
        UUID bill = bill(owner, checking);
        ApiResponse paid =
                owner.put(
                        "/api/bills/" + bill + "/occurrences/" + today(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(row));
        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(candidates(owner, checking, "-42.00")).isEmpty();

        bankRow(owner, checking, today(), "9.00");
        recordWith(owner, card, "9.00", checking, token(owner, checking, "9.00"));
        assertThat(candidates(owner, checking, "9.00")).isEmpty();
    }

    @Test
    void declining_the_banks_row_records_a_new_one_and_asks_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID card = card(owner, "Travel Card", "0.00");
        bankRow(owner, card, today(), "15.00");

        ApiResponse recorded =
                owner.post(
                        "/api/accounts/" + card + "/cash-back",
                        "{\"amount\":\"15.00\",\"date\":\"%s\",\"bankRowsDeclined\":true}"
                                .formatted(today()));

        assertThat(recorded.status()).as(recorded.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(2);
        assertThat(count("bank_pending_matches")).isZero();
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("30.0000");
    }

    @Test
    void a_viewers_token_request_is_refused() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "0.00");
        bankRow(household.owner(), card, today(), "15.00");

        assertThat(
                        household
                                .viewer()
                                .post(
                                        "/api/bank-candidates",
                                        "{\"legs\":[{\"accountId\":\"%s\",\"amount\":\"15.00\",\"date\":\"%s\"}]}"
                                                .formatted(card, today()))
                                .status())
                .isEqualTo(403);
    }

    // ------------------------------------------------------------------------------- internals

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
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private static void archive(ApiClient client, UUID account) {
        ApiResponse archived = client.post("/api/accounts/" + account + "/archive", null);
        assertThat(archived.status()).as(archived.body()).isBetween(200, 204);
    }

    private UUID bill(ApiClient client, UUID paidFrom) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"Power","expectedAmount":"42.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d},"paidFromAccountId":"%s"}
                        """
                                .formatted(today().getDayOfMonth(), paidFrom));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    /** A row as the sync writes it: an ordinary row carrying the bank's identity. */
    private UUID bankRow(ApiClient client, UUID account, LocalDate date, String amount) {
        UUID id = createTransaction(client, account, date.toString(), amount, null);
        jdbc.update("UPDATE transactions SET external_id = ? WHERE id = ?", "sfin1:" + id, id);
        return id;
    }

    private static ApiResponse record(
            ApiClient client, UUID card, String amount, LocalDate date, UUID into) {
        return client.post(
                "/api/accounts/" + card + "/cash-back",
                "{\"amount\":\"%s\",\"date\":\"%s\"%s}"
                        .formatted(
                                amount,
                                date,
                                into == null ? "" : ",\"depositAccountId\":\"" + into + "\""));
    }

    private static ApiResponse recordWith(
            ApiClient client, UUID card, String amount, UUID into, String token) {
        return client.post(
                "/api/accounts/" + card + "/cash-back",
                "{\"amount\":\"%s\",\"date\":\"%s\"%s,\"bankMatchToken\":\"%s\"}"
                        .formatted(
                                amount,
                                today(),
                                into == null ? "" : ",\"depositAccountId\":\"" + into + "\"",
                                token));
    }

    private static ApiResponse changeType(ApiClient client, UUID account, String type) {
        long version = client.get("/api/accounts/" + account).numberField("version");
        return client.patch(
                "/api/accounts/" + account,
                "{\"version\":%d,\"type\":\"%s\"}".formatted(version, type));
    }

    private static ApiResponse undo(ApiClient client, UUID card, String cashBack) {
        return client.delete("/api/accounts/" + card + "/cash-back/" + cashBack);
    }

    private static ApiResponse rate(ApiClient client, UUID card, String rate) {
        return client.put(
                "/api/accounts/" + card + "/cash-back-rate",
                rate == null ? "{\"rate\":null}" : "{\"rate\":\"" + rate + "\"}");
    }

    private static JsonNode summary(ApiClient client, UUID card) {
        return read(client.get("/api/accounts/" + card + "/cash-back"));
    }

    private static JsonNode candidates(ApiClient client, UUID account, String amount) {
        ApiResponse response =
                client.post(
                        "/api/bank-candidates",
                        "{\"legs\":[{\"accountId\":\"%s\",\"amount\":\"%s\",\"date\":\"%s\"}]}"
                                .formatted(account, amount, today()));
        return read(response).get("legs").get(0).get("candidates");
    }

    private static String token(ApiClient client, UUID account, String amount) {
        return candidates(client, account, amount).get(0).get("token").asString();
    }

    private static void assertStale(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(409);
        assertThat(response.stringField("code")).isEqualTo("bank-match-stale");
    }

    private static JsonNode read(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode month(JsonNode report) {
        JsonNode currencies = report.get("currencies");
        return currencies.get(0).get("months").get(currencies.get(0).get("months").size() - 1);
    }

    private static String owed(ApiClient client, UUID card) {
        return read(client.get("/api/accounts/" + card + "/card")).get("owed").asString();
    }

    private static long version(ApiClient client, UUID transaction) {
        return client.get("/api/transactions/" + transaction).numberField("version");
    }

    private String categoryOf(UUID transaction) {
        return jdbc.queryForObject(
                "SELECT c.name FROM transactions t LEFT JOIN categories c ON c.id = t.category_id"
                        + " WHERE t.id = ?",
                String.class,
                transaction);
    }

    private String kindOf(UUID transaction) {
        return jdbc.queryForObject(
                "SELECT c.kind FROM transactions t JOIN categories c ON c.id = t.category_id"
                        + " WHERE t.id = ?",
                String.class,
                transaction);
    }

    private long rows() {
        return jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
