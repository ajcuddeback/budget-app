package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Money moved between an account and an investment, both ways (#161, ADR-0079).
 *
 * <p>Every money case asserts the account's balance and the investment's value, not only the move:
 * CLAUDE.md rule 13 and "value stays honest, never double counted".
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "InvestmentMoveService#file",
            "InvestmentMoveService#on(Amended)",
            "InvestmentMoveService#on(Deleting)",
            "InvestmentMoveService#undo(UUID, UUID, UUID)",
            "InvestmentMoveService#unfile"
        },
        writers = {com.budgetowl.investmove.service.InvestmentMoveService.class})
class InvestmentMoveIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------------ from a row

    @Test
    void a_row_filed_as_a_contribution_is_not_spending_needs_no_category_and_moves_the_value() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "-500.00", null);
        assertThat(needsACategory(owner)).isEqualTo(1);
        JsonNode summaryBefore = summary(owner);
        JsonNode monthBefore = incomeAndSpending(owner);

        ApiResponse filed = file(owner, row, robo);

        assertThat(filed.status()).as(filed.body()).isEqualTo(200);
        assertThat(filed.stringField("kind")).isEqualTo("CONTRIBUTION");
        assertThat(filed.stringField("valueRule")).isEqualTo("VALUE_ENTRY");
        assertThat(filed.body()).contains("\"recordedTransaction\":false");
        assertThat(filed.body()).contains("\"valueChanged\":true");
        assertThat(balance(owner, checking)).as("filing moves no money").isEqualTo("-400.0000");
        assertThat(value(owner, robo)).isEqualTo("1500.0000");
        assertThat(needsACategory(owner)).isZero();
        JsonNode chip = read(owner.get("/api/transactions/" + row)).get("investment");
        assertThat(chip.get("assetId").asString()).isEqualTo(robo.toString());
        assertThat(chip.get("name").asString()).isEqualTo("Robo");
        assertThat(chip.get("kind").asString()).isEqualTo("CONTRIBUTION");

        JsonNode summaryAfter = summary(owner);
        assertThat(money(summaryAfter, "notInPlan"))
                .as("not spending")
                .isEqualByComparingTo(money(summaryBefore, "notInPlan").subtract(bd("500")));
        assertThat(money(summaryAfter, "movedToInvestments")).isEqualByComparingTo("500");
        assertThat(money(summaryAfter, "left"))
                .as("but not free to spend either")
                .isEqualByComparingTo(money(summaryBefore, "left"));
        JsonNode monthAfter = incomeAndSpending(owner);
        assertThat(money(monthAfter, "uncategorisedOut"))
                .as("out of the uncategorised money too")
                .isEqualByComparingTo(money(monthBefore, "uncategorisedOut").subtract(bd("500")));
        assertThat(money(monthAfter, "spending"))
                .isEqualByComparingTo(money(monthBefore, "spending"));

        assertThat(owner.delete("/api/transactions/" + row + "/investment-move").status())
                .isEqualTo(204);
        assertThat(value(owner, robo)).isEqualTo("1000.0000");
        assertThat(needsACategory(owner)).isEqualTo(1);
        assertThat(balance(owner, checking)).as("the row stays").isEqualTo("-400.0000");
        assertThat(read(owner.get("/api/transactions/" + row)).get("investment").isNull()).isTrue();
    }

    @Test
    void a_row_filed_as_a_withdrawal_is_not_income_and_lowers_the_value() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "100.00", null);
        JsonNode before = incomeAndSpending(owner);

        ApiResponse filed = file(owner, row, robo);

        assertThat(filed.status()).as(filed.body()).isEqualTo(200);
        assertThat(filed.stringField("kind")).isEqualTo("WITHDRAWAL");
        assertThat(value(owner, robo)).isEqualTo("900.0000");
        JsonNode after = incomeAndSpending(owner);
        assertThat(money(after, "uncategorisedIn"))
                .isEqualByComparingTo(money(before, "uncategorisedIn").subtract(bd("100")));
        assertThat(money(after, "income")).isEqualByComparingTo(money(before, "income"));
        assertThat(money(summary(owner), "movedToInvestments"))
                .as("taking money out never raises what is left")
                .isEqualByComparingTo("0");
    }

    @Test
    void filing_again_to_the_same_investment_answers_as_before_and_elsewhere_is_refused() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID ira = manualInvestment(owner, "IRA", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "-50.00", null);
        ApiResponse first = file(owner, row, robo);

        ApiResponse again = file(owner, row, robo);
        ApiResponse elsewhere = file(owner, row, ira);

        assertThat(again.status()).isEqualTo(200);
        assertThat(again.stringField("id")).isEqualTo(first.stringField("id"));
        assertThat(value(owner, robo)).isEqualTo("1050.0000");
        assertThat(elsewhere.status()).isEqualTo(409);
        assertThat(elsewhere.stringField("code")).isEqualTo("transaction-already-planned");
    }

    @Test
    void an_investment_in_another_currency_is_refused_and_nothing_is_written() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID dollars = investment(owner, "Brokerage", "MANUAL", "USD", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "-50.00", null);

        ApiResponse filed = file(owner, row, dollars);
        ApiResponse added = addMoney(owner, dollars, checking, "50.00", null);

        for (ApiResponse refused : List.of(filed, added)) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(400);
            assertThat(refused.body()).contains("currency-mismatch");
        }
        assertThat(count("investment_moves")).isZero();
        assertThat(balance(owner, checking)).isEqualTo("50.0000");
        assertThat(value(owner, dollars)).isEqualTo("1000.0000");
    }

    @Test
    void
            a_row_something_else_owns_cannot_be_filed_and_a_filed_row_cannot_be_owned_by_anything_else() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        // A transfer's leg is already money moved between two accounts.
        ApiResponse transfer =
                owner.post(
                        "/api/transfers",
                        """
                        {"fromAccountId":"%s","toAccountId":"%s","amount":"10.00","date":"%s"}
                        """
                                .formatted(checking, savings, today()));
        assertThat(transfer.status()).as(transfer.body()).isEqualTo(201);
        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ? AND amount < 0",
                        UUID.class,
                        checking);
        assertThat(file(owner, leg, robo).status()).isEqualTo(409);

        UUID filed = createTransaction(owner, checking, today().toString(), "-20.00", null);
        UUID other = createTransaction(owner, savings, today().toString(), "20.00", null);
        assertThat(file(owner, filed, robo).status()).isEqualTo(200);
        ApiResponse paired =
                owner.post(
                        "/api/transactions/" + filed + "/pair",
                        "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                .formatted(other, version(owner, filed), version(owner, other)));
        assertThat(paired.status()).as(paired.body()).isEqualTo(409);
        assertThat(count("investment_moves")).isEqualTo(1);
    }

    // --------------------------------------------------------------------- from the investment

    @Test
    void add_money_writes_the_accounts_row_and_undo_removes_only_what_it_recorded() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID coffee = createTransaction(owner, checking, today().toString(), "-4.00", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");

        ApiResponse added = addMoney(owner, robo, checking, "60.00", "Monthly");

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.header("Location").orElseThrow())
                .endsWith("/api/assets/" + robo + "/moves/" + added.stringField("id"));
        assertThat(added.body()).contains("\"recordedTransaction\":true");
        assertThat(added.stringField("accountName")).isEqualTo("Checking");
        assertThat(balance(owner, checking)).isEqualTo("36.0000");
        assertThat(value(owner, robo)).isEqualTo("1060.0000");
        JsonNode row = read(owner.get("/api/transactions/" + added.stringField("transactionId")));
        assertThat(row.get("amount").asString()).isEqualTo("-60.0000");
        assertThat(row.get("payeeName").asString()).isEqualTo("Robo");
        assertThat(row.get("note").asString()).isEqualTo("Monthly");
        assertThat(row.get("categoryId").isNull()).isTrue();
        assertThat(needsACategory(owner)).as("only the coffee").isEqualTo(1);

        ApiResponse undone =
                owner.delete("/api/assets/" + robo + "/moves/" + added.stringField("id"));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(balance(owner, checking)).isEqualTo("96.0000");
        assertThat(value(owner, robo)).isEqualTo("1000.0000");
        assertThat(owner.get("/api/transactions/" + coffee).status()).isEqualTo(200);
        assertThat(count("investment_moves")).isZero();
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void take_money_out_records_money_arriving_and_undo_takes_it_back() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");

        ApiResponse taken = takeOut(owner, robo, checking, "100.00");

        assertThat(taken.status()).as(taken.body()).isEqualTo(201);
        assertThat(taken.stringField("kind")).isEqualTo("WITHDRAWAL");
        assertThat(balance(owner, checking)).isEqualTo("200.0000");
        assertThat(value(owner, robo)).isEqualTo("900.0000");
        assertThat(money(incomeAndSpending(owner), "uncategorisedIn")).isEqualByComparingTo("0");

        assertThat(
                        owner.delete("/api/assets/" + robo + "/moves/" + taken.stringField("id"))
                                .status())
                .isEqualTo(204);
        assertThat(balance(owner, checking)).isEqualTo("100.0000");
        assertThat(value(owner, robo)).isEqualTo("1000.0000");
    }

    @Test
    void a_retried_add_money_records_it_once() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");

        Retry.twice(
                owner,
                "POST",
                "/api/assets/" + robo + "/moves",
                moveBody("CONTRIBUTION", checking, "25.00", null));

        assertThat(balance(owner, checking)).isEqualTo("75.0000");
        assertThat(value(owner, robo)).isEqualTo("1025.0000");
        assertThat(count("investment_moves")).isEqualTo(1);
    }

    @Test
    void undoing_a_row_the_bank_has_had_its_say_in_is_refused_and_changes_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        ApiResponse added = addMoney(owner, robo, checking, "60.00", null);
        jdbc.update(
                "UPDATE transactions SET external_id = 'sfin1:' || id::text WHERE id = ?",
                UUID.fromString(added.stringField("transactionId")));

        ApiResponse undone =
                owner.delete("/api/assets/" + robo + "/moves/" + added.stringField("id"));

        assertThat(undone.status()).isEqualTo(409);
        assertThat(undone.stringField("code")).isEqualTo("investment-move-settled");
        assertThat(balance(owner, checking)).isEqualTo("40.0000");
        assertThat(value(owner, robo)).isEqualTo("1060.0000");
    }

    @Test
    void a_move_dated_in_the_future_and_an_archived_account_are_refused() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");

        ApiResponse future =
                owner.post(
                        "/api/assets/" + robo + "/moves",
                        """
                        {"kind":"CONTRIBUTION","accountId":"%s","amount":"5.00","date":"%s"}
                        """
                                .formatted(checking, today().plusDays(3)));
        assertThat(future.status()).isEqualTo(400);
        ApiResponse zero = addMoney(owner, robo, checking, "0.00", null);
        assertThat(zero.status()).as(zero.body()).isEqualTo(400);
        assertThat(owner.post("/api/accounts/" + checking + "/archive", null).status())
                .isBetween(200, 204);
        assertThat(addMoney(owner, robo, checking, "5.00", null).status()).isEqualTo(409);
        assertThat(count("investment_moves")).isZero();
    }

    // ------------------------------------------------------------------- the value, per kind

    @Test
    void a_bank_valued_investment_keeps_the_banks_value_and_the_move_only_files() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID riverbank = manualInvestment(owner, "Riverbank IRA", "8000.00");
        linkToABank(riverbank);

        ApiResponse added = addMoney(owner, riverbank, checking, "500.00", null);

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.stringField("valueRule")).isEqualTo("FROM_BANK");
        assertThat(added.body()).contains("\"valueChanged\":false");
        assertThat(balance(owner, checking)).isEqualTo("-400.0000");
        assertThat(value(owner, riverbank))
                .as("the bank's figure is the value")
                .isEqualTo("8000.0000");
        assertThat(count("asset_values")).isEqualTo(1);
        assertThat(movesOf(owner, riverbank, "1m").get("valueRule").asString())
                .isEqualTo("FROM_BANK");
    }

    @Test
    void an_investment_valued_from_its_holdings_moves_its_cash_line() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID isa = investment(owner, "ISA", "HOLDINGS", "GBP", null);
        ApiResponse fund =
                owner.post(
                        "/api/assets/" + isa + "/positions",
                        "{\"symbol\":\"VUSA\",\"type\":\"FUND\",\"quantity\":\"10\",\"date\":\"%s\",\"price\":\"80\"}"
                                .formatted(today().minusDays(5)));
        assertThat(fund.status()).as(fund.body()).isEqualTo(201);
        assertThat(value(owner, isa)).isEqualTo("800.0000");

        ApiResponse added = addMoney(owner, isa, checking, "75.00", null);

        assertThat(added.stringField("valueRule")).isEqualTo("CASH_LINE");
        assertThat(value(owner, isa)).isEqualTo("875.0000");
        JsonNode cash = read(owner.get("/api/assets/" + isa + "/positions")).get("cash");
        assertThat(cash.get("quantity").asString()).startsWith("75.");

        ApiResponse tooMuch = takeOut(owner, isa, checking, "100.00");
        assertThat(tooMuch.status()).as(tooMuch.body()).isEqualTo(400);
        assertThat(tooMuch.stringField("code")).isEqualTo("investment-quantity-negative");
        assertThat(balance(owner, checking)).as("nothing written").isEqualTo("25.0000");

        assertThat(takeOut(owner, isa, checking, "25.00").status()).isEqualTo(201);
        assertThat(value(owner, isa)).isEqualTo("850.0000");
        assertThat(
                        owner.delete("/api/assets/" + isa + "/moves/" + added.stringField("id"))
                                .status())
                .as("a later Taken out relies on it")
                .isEqualTo(400);
        assertThat(balance(owner, checking)).isEqualTo("50.0000");
    }

    @Test
    void moves_build_on_each_other_and_undoing_an_earlier_one_takes_it_out_of_the_later_value() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID earlier =
                createTransaction(
                        owner, checking, today().minusDays(2).toString(), "-100.00", null);
        UUID later =
                createTransaction(
                        owner, checking, today().minusDays(1).toString(), "-200.00", null);
        file(owner, later, robo);
        file(owner, earlier, robo);
        assertThat(value(owner, robo)).isEqualTo("1300.0000");

        owner.delete("/api/transactions/" + earlier + "/investment-move");

        assertThat(value(owner, robo)).isEqualTo("1200.0000");
    }

    @Test
    void a_backdated_typed_value_is_built_on_by_the_moves_after_it_and_net_worth_follows() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = investment(owner, "Robo", "MANUAL", "GBP", "1000.00", today().minusDays(20));
        addMoney(owner, robo, checking, "100.00", null, today().minusDays(10));
        assertThat(value(owner, robo)).isEqualTo("1100.0000");
        BigDecimal before = money(read(owner.get("/api/net-worth")), "assets");

        typeValue(owner, robo, "1500.00", today().minusDays(15));

        assertThat(value(owner, robo))
                .as("the 100 put in after the typed 1500 builds on it")
                .isEqualTo("1600.0000");
        assertThat(money(read(owner.get("/api/net-worth")), "assets"))
                .isEqualByComparingTo(before.add(bd("500")));

        UUID typed =
                jdbc.queryForObject(
                        "SELECT id FROM asset_values WHERE asset_id = ? AND value_as_of = ?",
                        UUID.class,
                        robo,
                        today().minusDays(15));
        assertThat(owner.delete("/api/assets/" + robo + "/value-entries/" + typed).status())
                .isEqualTo(204);
        assertThat(value(owner, robo)).as("and back when it goes").isEqualTo("1100.0000");
        assertThat(money(read(owner.get("/api/net-worth")), "assets")).isEqualByComparingTo(before);
    }

    // ------------------------------------------------------------------- the ledger's own edits

    @Test
    void deleting_a_filed_row_takes_its_move_and_its_value_and_an_edit_moves_the_value_with_it() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "-50.00", null);
        file(owner, row, robo);

        ApiResponse edited =
                owner.patch(
                        "/api/transactions/" + row,
                        "{\"amount\":\"-80.00\",\"version\":%d}".formatted(version(owner, row)));
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(value(owner, robo)).isEqualTo("1080.0000");

        ApiResponse flipped =
                owner.patch(
                        "/api/transactions/" + row,
                        "{\"amount\":\"80.00\",\"version\":%d}".formatted(version(owner, row)));
        assertThat(flipped.status()).isEqualTo(400);
        assertThat(flipped.body()).contains("investment-move-direction");

        assertThat(owner.delete("/api/transactions/" + row).status()).isEqualTo(204);
        assertThat(count("investment_moves")).isZero();
        assertThat(value(owner, robo)).isEqualTo("1000.0000");
        assertThat(balance(owner, checking)).isEqualTo("100.0000");
    }

    // ------------------------------------------------------------------------------ growth

    @Test
    void the_investment_says_what_went_in_what_came_out_and_what_it_grew_by() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = investment(owner, "Robo", "MANUAL", "GBP", "1000.00", today().minusDays(20));
        addMoney(owner, robo, checking, "500.00", null, today().minusDays(10));
        takeOut(owner, robo, checking, "100.00", today().minusDays(8));
        typeValue(owner, robo, "1450.00", today().minusDays(1));

        JsonNode moves = movesOf(owner, robo, "1m");

        assertThat(moves.get("from").asString()).isEqualTo(today().minusDays(20).toString());
        assertThat(moves.get("to").asString()).isEqualTo(today().minusDays(1).toString());
        assertThat(moves.get("putIn").asString()).isEqualTo("500.0000");
        assertThat(moves.get("takenOut").asString()).isEqualTo("100.0000");
        assertThat(new BigDecimal(moves.get("growth").asString()))
                .as("1450 − 1000 − (500 − 100)")
                .isEqualByComparingTo("50");
        assertThat(moves.get("moves")).hasSize(2);
        assertThat(moves.get("count").asLong()).isEqualTo(2);

        typeValue(owner, robo, "1300.00", today());
        assertThat(new BigDecimal(movesOf(owner, robo, "1m").get("growth").asString()))
                .as("a fall reads as negative growth")
                .isEqualByComparingTo("-100");
        assertThat(owner.get("/api/assets/" + robo + "/moves?range=5y").status()).isEqualTo(400);
    }

    @Test
    void every_range_reads_from_the_first_value_and_a_home_has_no_money_moved() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        ApiResponse home =
                owner.post(
                        "/api/assets",
                        """
                        {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
                         "valueAsOf":"%s","currency":"GBP"}
                        """
                                .formatted(today().minusDays(30)));
        assertThat(home.status()).as(home.body()).isEqualTo(201);
        assertThat(owner.get("/api/assets/" + home.stringField("id") + "/moves").status())
                .as("only an investment has money moved")
                .isEqualTo(404);

        UUID robo = investment(owner, "Robo", "MANUAL", "GBP", "1000.00", today().minusDays(40));
        addMoney(owner, robo, checking, "200.00", null, today().minusDays(10));

        JsonNode all = movesOf(owner, robo, "all");
        assertThat(all.get("from").asString())
                .as("all of it starts at the first value")
                .isEqualTo(today().minusDays(40).toString());
        assertThat(all.get("to").asString())
                .as("a typed investment is worth its latest entry, as of that day")
                .isEqualTo(today().minusDays(10).toString());
        assertThat(all.get("putIn").asString())
                .as("on its own day, inside the end value")
                .isEqualTo("200.0000");
        JsonNode year = movesOf(owner, robo, "1y");
        assertThat(year.get("from").asString())
                .as("a year back is before the first value")
                .isEqualTo(today().minusDays(40).toString());
        JsonNode week = movesOf(owner, robo, "1w");
        assertThat(week.get("from").asString())
                .as("a range starting after the last value starts at it")
                .isEqualTo(week.get("to").asString());
        assertThat(read(owner.get("/api/assets/" + robo + "/moves")).get("range").asString())
                .isEqualTo("1m");

        UUID nothing = investment(owner, "Pension", "HOLDINGS", "GBP", null);
        JsonNode empty = movesOf(owner, nothing, "all");
        assertThat(empty.get("from").asString())
                .as("nothing held yet: it starts and ends today")
                .isEqualTo(today().toString());
        assertThat(empty.get("count").asLong()).isZero();

        UUID isa = investment(owner, "ISA", "HOLDINGS", "GBP", null);
        ApiResponse fund =
                owner.post(
                        "/api/assets/" + isa + "/positions",
                        "{\"symbol\":\"VUSA\",\"type\":\"FUND\",\"quantity\":\"10\",\"date\":\"%s\",\"price\":\"80\"}"
                                .formatted(today().minusDays(5)));
        assertThat(fund.status()).as(fund.body()).isEqualTo(201);
        addMoney(owner, isa, checking, "40.00", null, today().minusDays(2));
        JsonNode held = movesOf(owner, isa, "all");
        assertThat(held.get("from").asString())
                .as("holdings start at the first one bought")
                .isEqualTo(today().minusDays(5).toString());
        assertThat(held.get("to").asString())
                .as("holdings are worth today")
                .isEqualTo(today().toString());
        assertThat(held.get("valueRule").asString()).isEqualTo("CASH_LINE");
        assertThat(new BigDecimal(held.get("growth").asString()))
                .as("the cash it was given is not growth")
                .isEqualByComparingTo("0");
    }

    // ------------------------------------------------------------------------------ rules

    @Test
    void a_rule_files_past_rows_as_money_moved_and_its_undo_takes_them_back() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        payee(owner, checking, "-100.00", "RIVERBANK INVEST");
        payee(owner, checking, "-4.00", "Coffee");
        ApiResponse both =
                owner.post(
                        "/api/rules",
                        """
                        {"matchKind":"CONTAINS","matchText":"riverbank","investmentId":"%s",
                         "categoryId":"%s"}
                        """
                                .formatted(robo, seededCategoryId("Groceries")));
        assertThat(both.status()).isEqualTo(400);
        ApiResponse rule =
                owner.post(
                        "/api/rules",
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"investmentId\":\"%s\"}"
                                .formatted(robo));
        assertThat(rule.status()).as(rule.body()).isEqualTo(201);
        assertThat(rule.stringField("investmentName")).isEqualTo("Robo");
        String ruleId = rule.stringField("id");

        ApiResponse applied = owner.post("/api/rules/" + ruleId + "/apply", "{}");

        assertThat(applied.status()).as(applied.body()).isEqualTo(200);
        assertThat(applied.numberField("filed")).isEqualTo(1);
        assertThat(value(owner, robo)).isEqualTo("1100.0000");
        assertThat(needsACategory(owner)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT filed_by FROM investment_moves", String.class))
                .isEqualTo("RULE");

        ApiResponse undone =
                owner.post("/api/rule-runs/" + applied.stringField("id") + "/undo", "{}");
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(count("investment_moves")).isZero();
        assertThat(value(owner, robo)).isEqualTo("1000.0000");
        assertThat(needsACategory(owner)).isEqualTo(2);
        assertThat(balance(owner, checking)).isEqualTo("-4.0000");
    }

    @Test
    void an_older_client_editing_a_rule_keeps_its_investment_unless_it_files_it_under_a_category() {
        ApiClient owner = seedHousehold().owner();
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        ApiResponse rule =
                owner.post(
                        "/api/rules",
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"investmentId\":\"%s\"}"
                                .formatted(robo));
        assertThat(rule.status()).as(rule.body()).isEqualTo(201);
        String path = "/api/rules/" + rule.stringField("id");

        // A phone a release behind sends every field it knows, and no investmentId.
        ApiResponse renamed =
                owner.patch(
                        path,
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank invest\","
                                + "\"renameTo\":\"Riverbank\",\"version\":0}");
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
        assertThat(renamed.stringField("investmentId")).isEqualTo(robo.toString());
        assertThat(renamed.stringField("renameTo")).isEqualTo("Riverbank");

        ApiResponse categorised =
                owner.patch(
                        path,
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"categoryId\":\"%s\","
                                        .formatted(seededCategoryId("Groceries"))
                                + "\"version\":1}");
        assertThat(categorised.status()).as(categorised.body()).isEqualTo(200);
        assertThat(read(categorised).get("investmentId").isNull())
                .as("filed under a category instead")
                .isTrue();

        ApiResponse back =
                owner.patch(
                        path,
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"investmentId\":\"%s\","
                                        .formatted(robo)
                                + "\"version\":2}");
        assertThat(back.status()).as(back.body()).isEqualTo(200);
        ApiResponse cleared =
                owner.patch(
                        path,
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"renameTo\":\"Riverbank\","
                                + "\"investmentId\":null,\"version\":3}");
        assertThat(cleared.status()).as(cleared.body()).isEqualTo(200);
        assertThat(read(cleared).get("investmentId").isNull())
                .as("an explicit null clears it")
                .isTrue();
    }

    @Test
    void a_rule_never_forces_a_row_it_cannot_file() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID dollars = createAccountIn(owner, "Dollars", "USD");
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID isa = investment(owner, "ISA", "HOLDINGS", "GBP", null);
        payee(owner, checking, "-100.00", "RIVERBANK INVEST");
        payee(owner, dollars, "-100.00", "RIVERBANK INVEST");
        payee(owner, checking, "300.00", "ISA PAYOUT");

        ApiResponse riverbank =
                owner.post(
                        "/api/rules",
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"investmentId\":\"%s\"}"
                                .formatted(robo));
        ApiResponse payout =
                owner.post(
                        "/api/rules",
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"isa payout\",\"investmentId\":\"%s\"}"
                                .formatted(isa));
        assertThat(riverbank.status()).as(riverbank.body()).isEqualTo(201);
        assertThat(payout.status()).as(payout.body()).isEqualTo(201);

        ApiResponse filedRiverbank =
                owner.post("/api/rules/" + riverbank.stringField("id") + "/apply", "{}");
        ApiResponse filedPayout =
                owner.post("/api/rules/" + payout.stringField("id") + "/apply", "{}");

        assertThat(filedRiverbank.status()).as(filedRiverbank.body()).isEqualTo(200);
        assertThat(filedRiverbank.numberField("filed"))
                .as("the dollar row is in another currency")
                .isEqualTo(1);
        assertThat(filedPayout.status()).as(filedPayout.body()).isEqualTo(200);
        assertThat(filedPayout.numberField("filed"))
                .as("the ISA holds no cash to take 300 out of")
                .isZero();
        assertThat(count("investment_moves")).isEqualTo(1);
        assertThat(value(owner, robo)).isEqualTo("1100.0000");

        UUID correction = correctBalance(owner, checking, "1000.00");
        ApiResponse fixed = file(owner, correction, robo);
        assertThat(fixed.status()).as(fixed.body()).isEqualTo(409);
        assertThat(fixed.stringField("code")).isEqualTo("balance-correction-fixed");
    }

    @Test
    void an_edit_that_moves_no_money_leaves_the_value_and_a_bank_valued_move_has_none_to_move() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID riverbank = manualInvestment(owner, "Riverbank IRA", "8000.00");
        linkToABank(riverbank);
        UUID typed = createTransaction(owner, checking, today().toString(), "-50.00", null);
        UUID banked = createTransaction(owner, checking, today().toString(), "-70.00", null);
        file(owner, typed, robo);
        file(owner, banked, riverbank);

        ApiResponse noted =
                owner.patch(
                        "/api/transactions/" + typed,
                        "{\"note\":\"monthly\",\"version\":%d}".formatted(version(owner, typed)));
        ApiResponse bigger =
                owner.patch(
                        "/api/transactions/" + banked,
                        "{\"amount\":\"-90.00\",\"version\":%d}".formatted(version(owner, banked)));

        assertThat(noted.status()).as(noted.body()).isEqualTo(200);
        assertThat(value(owner, robo)).isEqualTo("1050.0000");
        assertThat(bigger.status()).as(bigger.body()).isEqualTo(200);
        assertThat(value(owner, riverbank))
                .as("the bank's figure is the value")
                .isEqualTo("8000.0000");
        assertThat(count("investment_moves")).isEqualTo(2);
    }

    // ---------------------------------------------------------------------- roles and scope

    /** Every money-moved route, for the authorization sweeps ({@link AuthorizationEndpoints}). */
    static List<Endpoint> everyRoute() {
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        return List.of(
                new Endpoint("GET", "/api/assets/" + any + "/moves", null),
                new Endpoint(
                        "POST",
                        "/api/assets/" + any + "/moves",
                        moveBody("CONTRIBUTION", any, "1.00", null)),
                new Endpoint("DELETE", "/api/assets/" + any + "/moves/" + any, null),
                new Endpoint(
                        "PUT",
                        "/api/transactions/" + any + "/investment-move",
                        "{\"assetId\":\"" + any + "\"}"),
                new Endpoint("DELETE", "/api/transactions/" + any + "/investment-move", null));
    }

    enum Transport {
        COOKIE,
        BEARER
    }

    static Stream<Arguments> writesOnBoth() {
        return Stream.of("FILE", "UNFILE", "ADD", "UNDO")
                .flatMap(
                        write ->
                                Arrays.stream(Transport.values())
                                        .map(transport -> Arguments.of(write, transport)));
    }

    @ParameterizedTest(name = "{0} over {1}")
    @MethodSource("writesOnBoth")
    void a_viewer_may_write_nothing_whether_or_not_the_ids_exist(
            String write, Transport transport) {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "-10.00", null);
        ApiResponse added = addMoney(owner, robo, checking, "10.00", null);
        UUID move = UUID.fromString(added.stringField("id"));
        ApiClient viewer =
                transport == Transport.COOKIE
                        ? household.viewer()
                        : mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        for (boolean real : List.of(true, false)) {
            UUID asset = real ? robo : UUID.randomUUID();
            UUID tx = real ? row : UUID.randomUUID();
            UUID id = real ? move : UUID.randomUUID();
            ApiResponse refused = send(viewer, write, asset, tx, id, checking);
            assertThat(refused.status()).as(write + " " + real).isEqualTo(403);
            assertThat(refused.stringField("code")).isEqualTo("read-only-role");
        }
        assertThat(count("investment_moves")).isEqualTo(1);
        assertThat(balance(owner, checking)).isEqualTo("80.0000");
        assertThat(viewer.get("/api/assets/" + robo + "/moves").status()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(String write) {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "-10.00", null);

        ApiResponse refused =
                send(
                        signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken(),
                        write,
                        robo,
                        row,
                        UUID.randomUUID(),
                        checking);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
    }

    static Stream<String> writes() {
        return Stream.of("FILE", "UNFILE", "ADD", "UNDO");
    }

    @Test
    void a_member_writes_over_either_transport_and_an_anonymous_caller_gets_nothing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID robo = manualInvestment(household.owner(), "Robo", "1000.00");
        ApiClient phone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone");

        assertThat(addMoney(household.member(), robo, checking, "10.00", null).status())
                .isEqualTo(201);
        assertThat(addMoney(phone, robo, checking, "10.00", null).status()).isEqualTo(201);
        assertThat(balance(household.owner(), checking)).isEqualTo("80.0000");
        assertThat(browser().get("/api/assets/" + robo + "/moves").status()).isEqualTo(401);
        UUID row =
                createTransaction(household.owner(), checking, today().toString(), "-5.00", null);
        ApiResponse added = addMoney(household.owner(), robo, checking, "1.00", null);
        UUID move = UUID.fromString(added.stringField("id"));
        for (String write : List.of("FILE", "UNFILE", "ADD", "UNDO")) {
            assertThat(send(browser(), write, robo, row, move, checking).status())
                    .as(write)
                    .isEqualTo(401);
            assertThat(
                            send(
                                            anonymous().withBearerToken("not-a-token"),
                                            write,
                                            robo,
                                            row,
                                            move,
                                            checking)
                                    .status())
                    .as(write + " with a token nobody issued")
                    .isEqualTo(401);
        }
        assertThat(count("investment_moves")).as("nothing filed or undone").isEqualTo(3);
    }

    @Test
    void another_households_investment_and_row_are_not_found() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID robo = manualInvestment(owner, "Robo", "1000.00");
        UUID row = createTransaction(owner, checking, today().toString(), "-10.00", null);
        Theirs theirs = seedTheirs();

        assertThat(file(owner, row, theirs.asset()).status()).isEqualTo(404);
        assertThat(file(owner, theirs.row(), robo).status()).isEqualTo(404);
        assertThat(addMoney(owner, theirs.asset(), checking, "1.00", null).status()).isEqualTo(404);
        assertThat(addMoney(owner, robo, theirs.account(), "1.00", null).status()).isEqualTo(404);
        assertThat(owner.get("/api/assets/" + theirs.asset() + "/moves").status()).isEqualTo(404);
        assertThat(owner.delete("/api/transactions/" + theirs.row() + "/investment-move").status())
                .isEqualTo(404);
        assertThat(owner.delete("/api/assets/" + robo + "/moves/" + theirs.move()).status())
                .as("a real move of theirs, under my investment")
                .isEqualTo(404);
        assertThat(
                        owner.delete("/api/assets/" + theirs.asset() + "/moves/" + theirs.move())
                                .status())
                .isEqualTo(404);
        UUID other = manualInvestment(owner, "Other", "10.00");
        ApiResponse mine = addMoney(owner, other, checking, "1.00", null);
        assertThat(mine.status()).as(mine.body()).isEqualTo(201);
        assertThat(
                        owner.delete("/api/assets/" + robo + "/moves/" + mine.stringField("id"))
                                .status())
                .as("a move of my other investment")
                .isEqualTo(404);
        assertThat(count("investment_moves"))
                .as("theirs and my other one, both still there")
                .isEqualTo(2);
        assertThat(balance(owner, checking)).isEqualTo("89.0000");
    }

    // ------------------------------------------------------------------------------- internals

    private static ApiResponse send(
            ApiClient client, String write, UUID asset, UUID row, UUID move, UUID account) {
        return switch (write) {
            case "FILE" ->
                    client.put(
                            "/api/transactions/" + row + "/investment-move",
                            "{\"assetId\":\"" + asset + "\"}");
            case "UNFILE" -> client.delete("/api/transactions/" + row + "/investment-move");
            case "ADD" ->
                    client.post(
                            "/api/assets/" + asset + "/moves",
                            moveBody("CONTRIBUTION", account, "1.00", null));
            case "UNDO" -> client.delete("/api/assets/" + asset + "/moves/" + move);
            default -> throw new IllegalArgumentException(write);
        };
    }

    private static void payee(ApiClient client, UUID account, String amount, String payee) {
        ApiResponse created =
                client.post(
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\",\"payeeName\":\"%s\"}"
                                .formatted(account, today(), amount, payee));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    private UUID manualInvestment(ApiClient client, String name, String value) {
        return investment(client, name, "MANUAL", "GBP", value);
    }

    private UUID investment(
            ApiClient client, String name, String valuation, String currency, String value) {
        return investment(client, name, valuation, currency, value, today().minusDays(30));
    }

    private UUID investment(
            ApiClient client,
            String name,
            String valuation,
            String currency,
            String value,
            LocalDate asOf) {
        String worth =
                value == null
                        ? ""
                        : ",\"value\":\"%s\",\"valueAsOf\":\"%s\"".formatted(value, asOf);
        ApiResponse created =
                client.post(
                        "/api/assets",
                        "{\"name\":\"%s\",\"kind\":\"INVESTMENT\",\"valuation\":\"%s\",\"currency\":\"%s\"%s}"
                                .formatted(name, valuation, currency, worth));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static void typeValue(ApiClient client, UUID asset, String value, LocalDate on) {
        ApiResponse typed =
                client.post(
                        "/api/assets/" + asset + "/value-entries",
                        "{\"value\":\"%s\",\"date\":\"%s\"}".formatted(value, on));
        assertThat(typed.status()).as(typed.body()).isBetween(200, 201);
    }

    /** As a bank link values it (rule 32a); the connection is never synced. */
    private void linkToABank(UUID asset) {
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM assets WHERE id = ?", UUID.class, asset);
        UUID connection = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO bank_connections (id, household_id, provider, secret, nonce, key_id,"
                        + " status, suspend_reason, confirmed_marker, created_by)"
                        + " VALUES (?, ?, 'SIMPLEFIN', '\\x00'::bytea,"
                        + " decode(repeat('00', 12), 'hex'), 'k1', 'SUSPENDED', 'RESTORED',"
                        + " gen_random_uuid(), ?)",
                connection,
                household,
                userIdOf(OWNER_EMAIL));
        jdbc.update(
                "INSERT INTO bank_investment_links (id, household_id, connection_id, asset_id,"
                        + " provider_account_hash, bank_name, account_name)"
                        + " VALUES (?, ?, ?, ?, repeat('d', 64), 'Riverbank', 'IRA')",
                UUID.randomUUID(),
                household,
                connection,
                asset);
    }

    private static ApiResponse file(ApiClient client, UUID row, UUID asset) {
        return client.put(
                "/api/transactions/" + row + "/investment-move", "{\"assetId\":\"" + asset + "\"}");
    }

    private static String moveBody(String kind, UUID account, String amount, String note) {
        return moveBody(kind, account, amount, note, today());
    }

    private static String moveBody(
            String kind, UUID account, String amount, String note, LocalDate date) {
        return "{\"kind\":\"%s\",\"accountId\":\"%s\",\"amount\":\"%s\",\"date\":\"%s\"%s}"
                .formatted(
                        kind,
                        account,
                        amount,
                        date,
                        note == null ? "" : ",\"note\":\"" + note + "\"");
    }

    private static ApiResponse addMoney(
            ApiClient client, UUID asset, UUID account, String amount, String note) {
        return client.post(
                "/api/assets/" + asset + "/moves", moveBody("CONTRIBUTION", account, amount, note));
    }

    private static ApiResponse addMoney(
            ApiClient client, UUID asset, UUID account, String amount, String note, LocalDate on) {
        ApiResponse added =
                client.post(
                        "/api/assets/" + asset + "/moves",
                        moveBody("CONTRIBUTION", account, amount, note, on));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added;
    }

    private static ApiResponse takeOut(ApiClient client, UUID asset, UUID account, String amount) {
        return client.post(
                "/api/assets/" + asset + "/moves", moveBody("WITHDRAWAL", account, amount, null));
    }

    private static ApiResponse takeOut(
            ApiClient client, UUID asset, UUID account, String amount, LocalDate on) {
        ApiResponse taken =
                client.post(
                        "/api/assets/" + asset + "/moves",
                        moveBody("WITHDRAWAL", account, amount, null, on));
        assertThat(taken.status()).as(taken.body()).isEqualTo(201);
        return taken;
    }

    private UUID createAccountIn(ApiClient client, String name, String currency) {
        ApiResponse created =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CHECKING","currency":"%s","openingBalance":"0.00"}
                        """
                                .formatted(name, currency));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static UUID correctBalance(ApiClient client, UUID account, String stated) {
        ApiResponse corrected =
                client.post(
                        "/api/accounts/" + account + "/balance-corrections",
                        "{\"statedBalance\":\"" + stated + "\"}");
        assertThat(corrected.status()).as(corrected.body()).isEqualTo(201);
        return UUID.fromString(
                JSON.readTree(corrected.body()).get("transaction").get("id").asString());
    }

    private static JsonNode movesOf(ApiClient client, UUID asset, String range) {
        return read(client.get("/api/assets/" + asset + "/moves?range=" + range));
    }

    private static JsonNode summary(ApiClient client) {
        return read(client.get("/api/periods/" + month() + "/summary"));
    }

    private static JsonNode incomeAndSpending(ApiClient client) {
        JsonNode report =
                read(
                        client.get(
                                "/api/reports/income-and-spending?from="
                                        + month()
                                        + "&to="
                                        + month()));
        JsonNode currencies = report.get("currencies");
        if (currencies.isEmpty()) {
            return JSON.readTree(
                    "{\"income\":\"0\",\"spending\":\"0\",\"uncategorisedIn\":\"0\","
                            + "\"uncategorisedOut\":\"0\"}");
        }
        JsonNode months = currencies.get(0).get("months");
        return months.get(months.size() - 1);
    }

    private static BigDecimal money(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? BigDecimal.ZERO : new BigDecimal(value.asString());
    }

    private static BigDecimal bd(String text) {
        return new BigDecimal(text);
    }

    private static long needsACategory(ApiClient client) {
        return read(client.get("/api/transactions?uncategorised=true"))
                .get("totalElements")
                .asLong();
    }

    private static JsonNode read(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static String balance(ApiClient client, UUID account) {
        String text = client.get("/api/accounts/" + account).stringField("balance");
        return new BigDecimal(text).setScale(4).toPlainString();
    }

    private static String value(ApiClient client, UUID asset) {
        String text = client.get("/api/assets/" + asset).stringField("value");
        return new BigDecimal(text).setScale(4).toPlainString();
    }

    private static long version(ApiClient client, UUID transaction) {
        return client.get("/api/transactions/" + transaction).numberField("version");
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private record Theirs(UUID asset, UUID account, UUID row, UUID move) {}

    /** Another household's investment, account and row, by plain SQL: the API is under test. */
    private Theirs seedTheirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        UUID move = UUID.randomUUID();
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
                                    "INSERT INTO assets (id, household_id, name, kind, currency,"
                                            + " valuation) VALUES (?, ?, 'Her ISA', 'INVESTMENT',"
                                            + " 'GBP', 'MANUAL')",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Hers', 'CHECKING',"
                                            + " 'GBP', 0)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount, status) VALUES (?, ?, ?, CURRENT_DATE,"
                                            + " -10, 'CLEARED')",
                                    row,
                                    household,
                                    account);
                            jdbc.update(
                                    "INSERT INTO investment_moves (id, household_id, asset_id,"
                                            + " transaction_id, kind, recorded_transaction,"
                                            + " filed_by, created_by) VALUES (?, ?, ?, ?,"
                                            + " 'CONTRIBUTION', false, 'PERSON', ?)",
                                    move,
                                    household,
                                    asset,
                                    row,
                                    owner);
                        });
        return new Theirs(asset, account, row, move);
    }
}
