package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Linking a transaction to the bill or paycheck it pays as it is saved, the form's narrowed
 * choices, marking paid always recording or linking, paid-with-no-transaction occurrences, and the
 * "Already recorded?" check (#115, ADR-0045).
 *
 * <p>Every case asserts the account balance, not only the plan item: linking never writes a second
 * transaction (CLAUDE.md rule 13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"PlanLinkedTransactions#create", "PlanLinkedTransactions#update"},
        writers = {com.budgetowl.planlink.service.PlanLinkedTransactions.class})
class PlanLinkAtSaveIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    /**
     * The charges' date and the main bill's due date: today's day of the month, held to the 28th so
     * it exists in every month and is never in the future.
     */
    private static LocalDate pay() {
        return month().atDay(Math.min(today().getDayOfMonth(), 28));
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------ link at create

    @Test
    void a_transaction_created_with_a_bill_link_is_recorded_and_attached_in_one_save() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse created =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-42.00",
                        "Gym Co",
                        link(gym, pay(), false));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        JsonNode body = JSON.readTree(created.body());
        assertThat(body.at("/planLink/kind").asString()).isEqualTo("BILL");
        assertThat(body.at("/planLink/billId").asString()).isEqualTo(gym.toString());
        assertThat(body.at("/planLink/dueDate").asString()).isEqualTo(pay().toString());
        assertThat(body.at("/bill/billId").asString()).isEqualTo(gym.toString());
        JsonNode paid = occurrence(household.owner(), gym, pay());
        assertThat(paid.get("status").asString()).isEqualTo("PAID");
        assertThat(paid.get("transactionId").asString()).isEqualTo(body.get("id").asString());
        assertThat(paid.get("recordedTransaction").asBoolean()).isFalse();
        // Recorded once: one transaction, the balance down by the charge exactly once.
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(before.subtract(new BigDecimal("42.00")));
        assertThat(notInPlan(household.owner())).isEqualByComparingTo("0");
    }

    @Test
    void a_deposit_created_with_a_paycheck_link_is_received_in_the_same_save() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse created =
                create(
                        household.owner(),
                        checking,
                        month().atDay(1),
                        "2000.00",
                        "Employer",
                        "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}"
                                .formatted(salary, month().atDay(1)));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(JSON.readTree(created.body()).at("/planLink/kind").asString())
                .isEqualTo("INCOME");
        assertThat(JSON.readTree(created.body()).at("/income/incomeSourceId").asString())
                .isEqualTo(salary.toString());
        assertThat(paycheck(household.owner(), month().atDay(1)).get("received").asBoolean())
                .isTrue();
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(before.add(new BigDecimal("2000.00")));
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void a_refused_link_rolls_the_new_transaction_back() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID salary = salary(household.owner(), "2000.00", checking);
        UUID first =
                UUID.fromString(
                        create(
                                        household.owner(),
                                        checking,
                                        pay(),
                                        "-42.00",
                                        "Gym Co",
                                        link(gym, pay(), false))
                                .stringField("id"));
        long rows = count("transactions");
        BigDecimal balance = accountBalance(household.owner(), checking);

        // The occurrence is paid already: the attach is refused, and the save with it.
        ApiResponse paidAlready =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-42.00",
                        "Gym Co",
                        link(gym, pay(), false));
        // Money out cannot be a paycheck.
        ApiResponse wrongWay =
                create(
                        household.owner(),
                        checking,
                        month().atDay(1),
                        "-5.00",
                        "Nobody",
                        "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}"
                                .formatted(salary, month().atDay(1)));
        // A bill that is not there.
        ApiResponse noBill =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-1.00",
                        "Nobody",
                        link(UUID.randomUUID(), pay(), false));

        assertThat(paidAlready.status()).as(paidAlready.body()).isEqualTo(409);
        assertThat(wrongWay.status()).as(wrongWay.body()).isEqualTo(422);
        assertThat(wrongWay.stringField("code")).isEqualTo("plan-link-not-applicable");
        assertThat(noBill.status()).isEqualTo(404);
        assertThat(count("transactions")).as("nothing was left behind").isEqualTo(rows);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
        assertThat(occurrence(household.owner(), gym, pay()).get("transactionId").asString())
                .isEqualTo(first.toString());
        assertThat(count("payees WHERE name = 'Nobody'"))
                .as("the payee the refused save would have made is gone too")
                .isZero();
    }

    @Test
    void a_charge_rule_does_not_claim_the_row_the_same_request_links_elsewhere() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID alpha = bill(household.owner(), "Alpha", "42.00", pay().getDayOfMonth());
        UUID beta = bill(household.owner(), "Beta", "42.00", pay().getDayOfMonth());
        charge(household.owner(), checking, pay().minusDays(20), "-1.00", "Gym Co");
        rule(alpha, "Gym Co", checking);

        ApiResponse linked =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-42.00",
                        "Gym Co",
                        link(beta, pay(), false));

        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(occurrence(household.owner(), beta, pay()).get("status").asString())
                .isEqualTo("PAID");
        assertThat(occurrence(household.owner(), alpha, pay()).get("status").asString())
                .as("the rule did not also take the row")
                .isEqualTo("DUE");
        // The rule is live: the same charge without a link is matched by it.
        charge(household.owner(), checking, pay(), "-42.00", "Gym Co");
        assertThat(occurrence(household.owner(), alpha, pay()).get("statusSource").asString())
                .isEqualTo("AUTO_MATCHED");
    }

    @Test
    void a_link_and_an_envelope_together_are_refused_because_a_transaction_has_one_owner() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());

        ApiResponse both =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"%s","amount":"-42.00",
                                 "envelopeId":"%s","planLink":%s}
                                """
                                        .formatted(
                                                checking,
                                                pay(),
                                                UUID.randomUUID(),
                                                link(gym, pay(), false)));

        assertThat(both.status()).as(both.body()).isEqualTo(400);
        assertThat(count("transactions")).isZero();
    }

    @Test
    void a_malformed_link_is_a_400_and_a_household_cannot_be_named() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());

        ApiResponse half =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-42.00",
                        "Gym Co",
                        "{\"billId\":\"%s\"}".formatted(gym));
        ApiResponse empty = create(household.owner(), checking, pay(), "-42.00", "Gym Co", "{}");
        ApiResponse smuggled =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-42.00",
                        "Gym Co",
                        "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"householdId\":\"%s\"}"
                                .formatted(gym, pay(), UUID.randomUUID()));

        assertThat(half.status()).isEqualTo(400);
        assertThat(empty.status()).isEqualTo(400);
        assertThat(smuggled.status()).isEqualTo(400);
        assertThat(count("transactions")).isZero();
    }

    @Test
    void a_viewer_cannot_create_with_a_link_and_a_member_can() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());

        ApiResponse viewer =
                create(
                        household.viewer(),
                        checking,
                        pay(),
                        "-42.00",
                        "Gym Co",
                        link(gym, pay(), false));
        ApiResponse member =
                create(
                        household.member(),
                        checking,
                        pay(),
                        "-42.00",
                        "Gym Co",
                        link(gym, pay(), false));

        assertThat(viewer.status()).isEqualTo(403);
        assertThat(member.status()).as(member.body()).isEqualTo(201);
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void the_link_works_under_a_bearer_token_and_a_browser_without_csrf_is_refused() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel");

        ApiResponse forged =
                signIn(OWNER_EMAIL, OWNER_SECRET)
                        .withoutCsrfToken()
                        .post(
                                "/api/transactions",
                                body(checking, pay(), "-42.00", "Gym Co", link(gym, pay(), false)));
        ApiResponse bearer =
                create(phone, checking, pay(), "-42.00", "Gym Co", link(gym, pay(), false));

        assertThat(forged.status()).isEqualTo(403);
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(bearer.status()).as(bearer.body()).isEqualTo(201);
        assertThat(occurrence(household.owner(), gym, pay()).get("status").asString())
                .isEqualTo("PAID");
    }

    @Test
    void a_retry_with_the_same_key_links_once_and_moves_the_balance_once() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        BigDecimal before = accountBalance(household.owner(), checking);

        Retry.twice(
                household.owner(),
                "POST",
                "/api/transactions",
                body(checking, pay(), "-42.00", "Gym Co", link(gym, pay(), false)));

        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(before.subtract(new BigDecimal("42.00")));
    }

    @Test
    void editing_a_transaction_with_a_link_amends_and_attaches_and_a_refusal_undoes_the_edit() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID pool = bill(household.owner(), "Pool", "9.00", pay().getDayOfMonth());
        UUID spent = charge(household.owner(), checking, pay(), "-40.00", "Somebody");
        long version = household.owner().get("/api/transactions/" + spent).numberField("version");

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + spent,
                                "{\"version\":%d,\"amount\":\"-42.00\",\"planLink\":%s}"
                                        .formatted(version, link(gym, pay(), false)));

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(JSON.readTree(edited.body()).at("/planLink/billId").asString())
                .isEqualTo(gym.toString());
        assertThat(occurrence(household.owner(), gym, pay()).get("actualAmount").asString())
                .isEqualTo("42.0000");
        long next = household.owner().get("/api/transactions/" + spent).numberField("version");

        // Owned now: a second link is refused, and the amount in the same request is not applied.
        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + spent,
                                "{\"version\":%d,\"amount\":\"-9.00\",\"planLink\":%s}"
                                        .formatted(next, link(pool, pay(), false)));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(household.owner().get("/api/transactions/" + spent).stringField("amount"))
                .isEqualTo("-42.0000");
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(new BigDecimal("58.00"));
    }

    // ----------------------------------------------------------------------- the form's picker

    @Test
    void the_form_offers_unpaid_occurrences_within_a_week_nearest_first() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        LocalDate near = pay().getDayOfMonth() >= 7 ? pay().minusDays(6) : pay().plusDays(6);
        LocalDate far = pay().getDayOfMonth() >= 10 ? pay().minusDays(9) : pay().plusDays(9);
        UUID atDate = bill(household.owner(), "Water", "30.00", pay().getDayOfMonth());
        UUID nearBill = bill(household.owner(), "Power", "60.00", near.getDayOfMonth());
        UUID farBill = bill(household.owner(), "Phone", "20.00", far.getDayOfMonth());

        JsonNode found = formCandidates(household.owner(), "OUT", pay(), "-30.00", checking, null);

        assertThat(found.get("kind").asString()).isEqualTo("BILL");
        assertThat(found.get("transactionId").isNull()).isTrue();
        long previous = -1;
        boolean sawNear = false;
        boolean sawAtDate = false;
        for (JsonNode each : found.get("bills")) {
            LocalDate due = LocalDate.parse(each.get("dueDate").asString());
            long gap = Math.abs(java.time.temporal.ChronoUnit.DAYS.between(due, pay()));
            assertThat(gap).as("within about a week").isLessThanOrEqualTo(7);
            assertThat(gap).as("nearest first").isGreaterThanOrEqualTo(previous);
            previous = gap;
            sawNear |=
                    each.get("billId").asString().equals(nearBill.toString()) && due.equals(near);
            sawAtDate |=
                    each.get("billId").asString().equals(atDate.toString()) && due.equals(pay());
            if (each.get("billId").asString().equals(farBill.toString())) {
                assertThat(due).isNotEqualTo(far);
            }
        }
        assertThat(sawAtDate).isTrue();
        assertThat(sawNear).isTrue();
    }

    @Test
    void the_form_suggests_only_for_a_charge_rule_or_a_matching_name_never_the_amount() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID spotify = bill(household.owner(), "Spotify", "15.00", pay().getDayOfMonth());
        UUID netflix = bill(household.owner(), "Netflix", "15.00", pay().getDayOfMonth());
        bill(household.owner(), "Electric", "65.00", pay().getDayOfMonth());
        charge(household.owner(), checking, pay().minusDays(20), "-1.00", "MUSIC STREAM");
        rule(spotify, "MUSIC STREAM", checking);

        JsonNode byRule =
                formCandidates(household.owner(), "OUT", pay(), "-15.00", checking, "MUSIC STREAM");
        JsonNode byName =
                formCandidates(household.owner(), "OUT", pay(), "-15.00", checking, "NETFLIX.COM");
        // The owner's case: $65 to "ENT" is the Electric bill's amount and nothing else.
        JsonNode byAmount =
                formCandidates(household.owner(), "OUT", pay(), "-65.00", checking, "ENT");
        JsonNode noPayee =
                formCandidates(household.owner(), "OUT", pay(), "-15.00", checking, null);

        assertThat(suggested(byRule, pay())).isEqualTo(spotify.toString());
        assertThat(suggestedBy(byRule)).isEqualTo("RULE_MATCH");
        assertThat(suggested(byName, pay())).isEqualTo(netflix.toString());
        assertThat(suggestedBy(byName)).isEqualTo("NAME_MATCH");
        assertThat(suggested(byAmount, pay())).isNull();
        assertThat(suggested(noPayee, pay())).isNull();
        // The amount is information: the Electric bill fits, and says so, without being chosen.
        for (JsonNode each : byAmount.get("bills")) {
            if (each.get("billName").asString().equals("Electric")
                    && each.get("dueDate").asString().equals(pay().toString())) {
                assertThat(each.get("amountMatches").asBoolean()).isTrue();
                assertThat(each.get("suggested").asBoolean()).isFalse();
            }
        }
    }

    @Test
    void two_bills_with_the_payees_name_suggest_nothing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        bill(household.owner(), "Verizon Phone", "40.00", pay().getDayOfMonth());
        bill(household.owner(), "Verizon Internet", "60.00", pay().getDayOfMonth());

        JsonNode found =
                formCandidates(household.owner(), "OUT", pay(), "-40.00", checking, "Verizon");

        assertThat(suggested(found, pay())).isNull();
    }

    /**
     * The form and the Mark paid picker ask one question (#115): a name another active bill shares
     * is no reason, even when that bill has nothing due near the date.
     */
    @Test
    void a_bill_named_alike_outside_the_window_still_stops_the_suggestion_everywhere() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID later = bill(household.owner(), "The Gym", "42.00", pay().getDayOfMonth());
        jdbc.update("UPDATE bills SET start_date = ? WHERE id = ?", today().plusYears(2), later);
        assertThat(create(household.owner(), checking, pay(), "-42.00", "Gym", "null").status())
                .isEqualTo(201);

        JsonNode form = formCandidates(household.owner(), "OUT", pay(), "-42.00", checking, "Gym");
        ApiResponse picker =
                household
                        .owner()
                        .get(
                                "/api/bills/"
                                        + gym
                                        + "/occurrences/"
                                        + pay()
                                        + "/transaction-candidates");

        assertThat(form.get("bills").toString())
                .as("nothing of it near the date")
                .doesNotContain(later.toString());
        assertThat(suggested(form, pay())).isNull();
        assertThat(picker.status()).as(picker.body()).isEqualTo(200);
        assertThat(picker.body()).contains("\"suggestedBy\":null").doesNotContain("NAME_MATCH");
    }

    @Test
    void the_form_offers_paycheck_for_money_in_and_suggests_only_by_name() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDay = month().atDay(1);

        JsonNode named =
                formCandidates(household.owner(), "IN", payDay, "2000.00", checking, "Salary");
        JsonNode other =
                formCandidates(household.owner(), "IN", payDay, "2000.00", checking, "Employer");

        assertThat(named.get("kind").asString()).isEqualTo("INCOME");
        assertThat(named.at("/income/0/incomeSourceId").asString()).isEqualTo(salary.toString());
        assertThat(named.at("/income/0/suggestedBy").asString()).isEqualTo("NAME_MATCH");
        assertThat(other.at("/income/0/amountMatches").asBoolean()).isTrue();
        assertThat(other.at("/income/0/suggested").asBoolean()).isFalse();
    }

    @Test
    void the_form_is_open_to_a_viewer_and_refuses_what_is_not_the_households() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID theirAccount = seedTheirAccount();
        UUID dollars = account(household.owner(), "Dollars", "USD");
        bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());

        ApiResponse viewer =
                household.viewer().get(formPath("OUT", pay(), "-42.00", checking, "Gym Co"));
        ApiResponse theirs =
                household.owner().get(formPath("OUT", pay(), "-42.00", theirAccount, "Gym Co"));
        ApiResponse foreign =
                household.owner().get(formPath("OUT", pay(), "-42.00", dollars, "Gym Co"));
        ApiResponse badAmount =
                household.owner().get(formPath("OUT", pay(), "forty", checking, "Gym Co"));
        ApiResponse noDirection = household.owner().get("/api/plan-candidates?date=" + pay());
        ApiResponse badDirection =
                household.owner().get("/api/plan-candidates?date=" + pay() + "&direction=SIDEWAYS");
        ApiResponse nobody = anonymous().get(formPath("OUT", pay(), "-42.00", checking, "Gym Co"));
        ApiResponse phone =
                mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel")
                        .get(formPath("OUT", pay(), "-42.00", checking, "Gym Co"));

        assertThat(viewer.status()).isEqualTo(200);
        assertThat(theirs.status()).isEqualTo(404);
        assertThat(foreign.status()).isEqualTo(200);
        assertThat(JSON.readTree(foreign.body()).get("kind").asString()).isEqualTo("NONE");
        assertThat(JSON.readTree(foreign.body()).get("reason").asString())
                .isEqualTo("FOREIGN_CURRENCY");
        assertThat(badAmount.status()).isEqualTo(400);
        assertThat(noDirection.status()).isEqualTo(400);
        assertThat(badDirection.status()).isEqualTo(400);
        assertThat(nobody.status()).isEqualTo(401);
        assertThat(phone.status()).isEqualTo(200);
    }

    @Test
    void asking_the_form_creates_no_payee_and_no_row() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());

        formCandidates(household.owner(), "OUT", pay(), "-42.00", checking, "Brand New Payee");

        assertThat(count("payees WHERE name = 'Brand New Payee'")).isZero();
        assertThat(count("transactions")).isZero();
    }

    // ---------------------------------------------------------- paid, with no transaction

    @Test
    void an_occurrence_paid_with_no_transaction_says_so_and_a_recorded_one_does_not() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID pool = bill(household.owner(), "Pool", "9.00", pay().getDayOfMonth());

        ApiResponse bare = markPaid(household.owner(), gym, pay(), "{\"status\":\"PAID\"}");
        ApiResponse recorded =
                markPaid(
                        household.owner(),
                        pool,
                        pay(),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));

        assertThat(bare.status()).as(bare.body()).isEqualTo(200);
        assertThat(JSON.readTree(bare.body()).get("paidWithoutTransaction").asBoolean()).isTrue();
        assertThat(JSON.readTree(recorded.body()).get("paidWithoutTransaction").asBoolean())
                .isFalse();
        assertThat(
                        occurrence(household.owner(), gym, pay())
                                .get("paidWithoutTransaction")
                                .asBoolean())
                .isTrue();
        assertThat(
                        occurrence(
                                        household.owner(),
                                        bill(household.owner(), "Other", "1.00", 1),
                                        month().atDay(1))
                                .get("paidWithoutTransaction")
                                .asBoolean())
                .as("an unpaid occurrence is not paid without a transaction")
                .isFalse();
    }

    @Test
    void a_transaction_fills_a_paid_occurrence_keeps_it_paid_and_counts_the_bill_once() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        markPaid(household.owner(), gym, pay(), "{\"status\":\"PAID\"}");
        BigDecimal committedBefore = committed(household.owner());
        BigDecimal balanceBefore = accountBalance(household.owner(), checking);

        ApiResponse created =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-45.00",
                        "Gym Co",
                        link(gym, pay(), false));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        JsonNode filled = occurrence(household.owner(), gym, pay());
        assertThat(filled.get("status").asString()).isEqualTo("PAID");
        assertThat(filled.get("statusSource").asString()).isEqualTo("MANUAL");
        assertThat(filled.get("transactionId").asString())
                .isEqualTo(JSON.readTree(created.body()).get("id").asString());
        assertThat(filled.get("actualAmount").asString()).isEqualTo("45.0000");
        assertThat(filled.get("paidWithoutTransaction").asBoolean()).isFalse();
        assertThat(filled.get("recordedTransaction").asBoolean()).isFalse();
        assertThat(count("bill_occurrences")).as("no second occurrence").isEqualTo(1);
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(balanceBefore.subtract(new BigDecimal("45.00")));
        // Counted once: the bill moved from 42 to the 45 actually paid, and the charge is not also
        // counted as spending nothing owns.
        assertThat(committed(household.owner()))
                .isEqualByComparingTo(committedBefore.add(new BigDecimal("3.00")));
        assertThat(notInPlan(household.owner())).isEqualByComparingTo("0");
    }

    @Test
    void the_hand_attach_also_fills_a_paid_occurrence_and_both_offer_it() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        markPaid(household.owner(), gym, pay(), "{\"status\":\"PAID\"}");
        UUID spent = charge(household.owner(), checking, pay(), "-42.00", "Somebody Else");

        JsonNode offeredToTransaction =
                JSON.readTree(
                        household
                                .owner()
                                .get("/api/transactions/" + spent + "/plan-candidates")
                                .body());
        JsonNode offeredToForm =
                formCandidates(
                        household.owner(), "OUT", pay(), "-42.00", checking, "Somebody Else");
        ApiResponse attached =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + spent + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}".formatted(gym, pay()));

        assertThat(
                        forBill(offeredToTransaction, gym, pay())
                                .get("paidWithoutTransaction")
                                .asBoolean())
                .isTrue();
        assertThat(forBill(offeredToForm, gym, pay()).get("paidWithoutTransaction").asBoolean())
                .isTrue();
        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(occurrence(household.owner(), gym, pay()).get("transactionId").asString())
                .isEqualTo(spent.toString());
        assertThat(count("bill_occurrences")).isEqualTo(1);
    }

    @Test
    void a_charge_rule_fills_a_paid_occurrence_as_the_charge_arrives_and_leaves_the_status_alone() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        charge(household.owner(), checking, pay().minusDays(20), "-1.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        markPaid(household.owner(), gym, pay(), "{\"status\":\"PAID\"}");

        UUID spent = charge(household.owner(), checking, pay(), "-42.00", "Gym Co");

        JsonNode filled = occurrence(household.owner(), gym, pay());
        assertThat(filled.get("transactionId").asString()).isEqualTo(spent.toString());
        assertThat(filled.get("status").asString()).isEqualTo("PAID");
        assertThat(filled.get("statusSource").asString())
                .as("a person's 'paid' is not re-labelled as inferred")
                .isEqualTo("MANUAL");
        assertThat(count("bill_occurrences")).isEqualTo(1);

        // And deleting the transaction leaves it paid, as it was.
        assertThat(household.owner().delete("/api/transactions/" + spent).status()).isEqualTo(204);
        JsonNode after = occurrence(household.owner(), gym, pay());
        assertThat(after.get("status").asString()).isEqualTo("PAID");
        assertThat(after.get("paidWithoutTransaction").asBoolean()).isTrue();
    }

    @Test
    void a_charge_that_does_not_fit_a_paid_occurrence_is_left_alone_by_the_rule() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        charge(household.owner(), checking, pay().minusDays(20), "-1.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        markPaid(household.owner(), gym, pay(), "{\"status\":\"PAID\"}");

        charge(household.owner(), checking, pay(), "-99.00", "Gym Co");

        assertThat(occurrence(household.owner(), gym, pay()).get("transactionId").isNull())
                .isTrue();
    }

    @Test
    void a_paid_occurrence_that_already_has_a_transaction_is_off_limits() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID first =
                UUID.fromString(
                        create(
                                        household.owner(),
                                        checking,
                                        pay(),
                                        "-42.00",
                                        "Gym Co",
                                        link(gym, pay(), false))
                                .stringField("id"));
        UUID second = charge(household.owner(), checking, pay(), "-42.00", "Gym Co");

        JsonNode offered =
                formCandidates(household.owner(), "OUT", pay(), "-42.00", checking, "Gym Co");
        ApiResponse again =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + second + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}".formatted(gym, pay()));
        ApiResponse viaPut =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(second));

        for (JsonNode each : offered.get("bills")) {
            assertThat(each.get("dueDate").asString()).isNotEqualTo(pay().toString());
        }
        assertThat(again.status()).isEqualTo(409);
        assertThat(viaPut.status()).isEqualTo(409);
        assertThat(occurrence(household.owner(), gym, pay()).get("transactionId").asString())
                .isEqualTo(first.toString());
    }

    @Test
    void detaching_a_filled_occurrence_returns_it_to_due_as_every_unlink_does() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        markPaid(household.owner(), gym, pay(), "{\"status\":\"PAID\"}");
        UUID spent =
                UUID.fromString(
                        create(
                                        household.owner(),
                                        checking,
                                        pay(),
                                        "-42.00",
                                        "Gym Co",
                                        link(gym, pay(), false))
                                .stringField("id"));
        BigDecimal balance = accountBalance(household.owner(), checking);

        ApiResponse detached =
                household.owner().delete("/api/transactions/" + spent + "/plan-link");

        assertThat(detached.status()).isEqualTo(204);
        assertThat(occurrence(household.owner(), gym, pay()).get("status").asString())
                .isEqualTo("DUE");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
        assertThat(count("transactions")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void filling_a_paid_occurrence_records_one_debt_payment_only_where_it_has_none(
            boolean tickLoggedOne) {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID visaBill = bill(household.owner(), "Visa", "118.00", pay().getDayOfMonth());
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", visaBill);
        markPaid(household.owner(), visaBill, pay(), "{\"status\":\"PAID\"}");
        if (tickLoggedOne) {
            UUID occurrence = jdbc.queryForObject("SELECT id FROM bill_occurrences", UUID.class);
            assertThat(
                            household
                                    .owner()
                                    .post(
                                            "/api/debts/" + debt + "/payments",
                                            "{\"paidDate\":\"%s\",\"amount\":\"118.00\",\"billOccurrenceId\":\"%s\"}"
                                                    .formatted(today(), occurrence))
                                    .status())
                    .isEqualTo(201);
        }

        ApiResponse filled =
                create(
                        household.owner(),
                        checking,
                        pay(),
                        "-118.00",
                        "Visa",
                        "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                .formatted(visaBill, pay()));

        assertThat(filled.status()).as(filled.body()).isEqualTo(201);
        assertThat(count("debt_payments")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ mark paid, record or link

    @Test
    void a_client_that_opts_in_cannot_mark_a_bill_paid_with_nothing_behind_it() {
        Household household = seedHousehold();
        createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());

        ApiResponse refused =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"requireTransaction\":true}");

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("bill-paid-needs-transaction");
        assertThat(count("bill_occurrences")).isZero();
        assertThat(occurrence(household.owner(), gym, pay()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void a_client_from_before_the_rule_keeps_its_bare_tick() {
        Household household = seedHousehold();
        createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());

        ApiResponse bare =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"today\":\"%s\"}".formatted(today()));
        ApiResponse explicitFalse =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"requireTransaction\":false}");

        assertThat(bare.status()).as(bare.body()).isEqualTo(200);
        assertThat(explicitFalse.status()).isEqualTo(200);
        assertThat(occurrence(household.owner(), gym, pay()).get("status").asString())
                .isEqualTo("PAID");
    }

    @Test
    void marking_paid_from_an_account_records_the_payment_and_moves_the_balance_once() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse paid =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"requireTransaction\":true,\"paidFromAccountId\":\"%s\"}"
                                .formatted(checking));

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(JSON.readTree(paid.body()).get("recordedTransaction").asBoolean()).isTrue();
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(before.subtract(new BigDecimal("42.00")));
        // Re-stating a payment that already has its transaction is fine for an opted-in client.
        ApiResponse restated =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"requireTransaction\":true,\"actualAmount\":\"40.00\"}");
        assertThat(restated.status()).as(restated.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(before.subtract(new BigDecimal("40.00")));
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void marking_paid_with_a_transaction_links_it_and_moves_no_balance() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID spent = charge(household.owner(), checking, pay(), "-45.00", "Somebody");
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse linked =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"requireTransaction\":true,\"transactionId\":\"%s\"}"
                                .formatted(spent));

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        JsonNode view = JSON.readTree(linked.body());
        assertThat(view.get("status").asString()).isEqualTo("PAID");
        assertThat(view.get("transactionId").asString()).isEqualTo(spent.toString());
        assertThat(view.get("actualAmount").asString()).isEqualTo("45.0000");
        assertThat(view.get("recordedTransaction").asBoolean()).isFalse();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(before);
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(notInPlan(household.owner())).isEqualByComparingTo("0");
    }

    @Test
    void a_transaction_link_follows_the_attach_rules_and_is_sent_alone() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID pool = bill(household.owner(), "Pool", "9.00", pay().getDayOfMonth());
        UUID deposit = charge(household.owner(), checking, pay(), "10.00", "Refund");
        UUID spent = charge(household.owner(), checking, pay(), "-9.00", "Pool Co");
        household
                .owner()
                .post(
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"5.00\"}"
                                .formatted(checking, savings, pay()));
        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE transfer_group_id IS NOT NULL"
                                + " AND amount < 0 LIMIT 1",
                        UUID.class);

        ApiResponse moneyIn =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(deposit));
        ApiResponse transfer =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(leg));
        ApiResponse unknown =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}"
                                .formatted(UUID.randomUUID()));
        ApiResponse withAccount =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\",\"paidFromAccountId\":\"%s\"}"
                                .formatted(spent, checking));
        ApiResponse withAmount =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\",\"actualAmount\":\"1.00\"}"
                                .formatted(spent));
        ApiResponse notPaid =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"SKIPPED\",\"transactionId\":\"%s\"}".formatted(spent));
        // Owned by another bill, then not linkable to this one.
        assertThat(
                        markPaid(
                                        household.owner(),
                                        pool,
                                        pay(),
                                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}"
                                                .formatted(spent))
                                .status())
                .isEqualTo(200);
        ApiResponse owned =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(spent));

        assertThat(moneyIn.status()).isEqualTo(422);
        assertThat(moneyIn.stringField("code")).isEqualTo("plan-link-not-applicable");
        assertThat(transfer.status()).isEqualTo(422);
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(withAccount.status()).isEqualTo(400);
        assertThat(withAmount.status()).isEqualTo(400);
        assertThat(notPaid.status()).isEqualTo(400);
        assertThat(owned.status()).isEqualTo(409);
        assertThat(owned.stringField("code")).isEqualTo("transaction-already-planned");
        assertThat(occurrence(household.owner(), gym, pay()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void a_viewer_cannot_link_and_another_households_transaction_is_a_404() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID spent = charge(household.owner(), checking, pay(), "-42.00", "Gym Co");
        UUID theirs = seedTheirTransaction();

        ApiResponse viewer =
                markPaid(
                        household.viewer(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(spent));
        ApiResponse foreign =
                markPaid(
                        household.owner(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(theirs));
        ApiResponse member =
                markPaid(
                        household.member(),
                        gym,
                        pay(),
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(spent));

        assertThat(viewer.status()).isEqualTo(403);
        assertThat(foreign.status()).isEqualTo(404);
        assertThat(member.status()).as(member.body()).isEqualTo(200);
    }

    @Test
    void the_paycheck_receipt_refuses_a_bare_tick_only_for_a_client_that_opts_in() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDay = month().atDay(1);
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse refused =
                receive(household.owner(), salary, payDay, "{\"requireDeposit\":true}");
        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("paycheck-needs-deposit");
        assertThat(paycheck(household.owner(), payDay).get("received").asBoolean()).isFalse();

        ApiResponse recorded =
                receive(
                        household.owner(),
                        salary,
                        payDay,
                        "{\"requireDeposit\":true,\"recordDeposit\":true}");
        assertThat(recorded.status()).as(recorded.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(before.add(new BigDecimal("2000.00")));
        // Re-stating a paycheck that has its deposit is fine for an opted-in client.
        assertThat(receive(household.owner(), salary, payDay, "{\"requireDeposit\":true}").status())
                .isEqualTo(200);
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void the_paycheck_receipt_links_a_deposit_and_an_older_client_keeps_its_bare_tick() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDay = month().atDay(1);
        UUID deposit = charge(household.owner(), checking, payDay, "2000.00", "Employer");
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse linked =
                receive(
                        household.owner(),
                        salary,
                        payDay,
                        "{\"requireDeposit\":true,\"transactionId\":\"%s\"}".formatted(deposit));
        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(before);
        assertThat(count("transactions")).isEqualTo(1);

        household.owner().delete("/api/income/" + salary + "/paychecks/" + payDay);
        ApiResponse bare = receive(household.owner(), salary, payDay, "{}");
        assertThat(bare.status()).as(bare.body()).isEqualTo(200);
    }

    @Test
    void a_deposit_fills_a_paycheck_received_without_one_and_counts_it_once() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDay = month().atDay(1);
        // An older app's bare tick: received, with nothing behind it.
        assertThat(receive(household.owner(), salary, payDay, "{}").status()).isEqualTo(200);
        assertThat(paycheck(household.owner(), payDay).get("receivedWithoutDeposit").asBoolean())
                .isTrue();
        BigDecimal incomeBefore = summaryField(household.owner(), "income");
        UUID deposit = charge(household.owner(), checking, payDay, "2010.00", "Somebody Else");
        BigDecimal balanceBefore = accountBalance(household.owner(), checking);

        // #116: both pickers offer it, flagged, at the amount it was received at.
        JsonNode offeredToTransaction =
                JSON.readTree(
                        household
                                .owner()
                                .get("/api/transactions/" + deposit + "/plan-candidates")
                                .body());
        JsonNode offeredToForm =
                formCandidates(household.owner(), "IN", payDay, "2010.00", checking, null);
        for (JsonNode offered : List.of(offeredToTransaction, offeredToForm)) {
            JsonNode paycheck = offered.at("/income/0");
            assertThat(paycheck.get("incomeSourceId").asString()).isEqualTo(salary.toString());
            assertThat(paycheck.get("receivedWithoutDeposit").asBoolean()).isTrue();
            assertThat(paycheck.get("plannedAmount").asString()).isEqualTo("2000.0000");
            assertThat(paycheck.get("amountMatches").asBoolean()).isFalse();
        }

        ApiResponse attached =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + deposit + "/plan-link",
                                "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}"
                                        .formatted(salary, payDay));

        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        JsonNode filled = paycheck(household.owner(), payDay);
        assertThat(filled.get("received").asBoolean()).isTrue();
        assertThat(filled.get("receivedWithoutDeposit").asBoolean()).isFalse();
        assertThat(filled.get("transactionId").asString()).isEqualTo(deposit.toString());
        assertThat(filled.get("receivedAmount").asString()).isEqualTo("2010.0000");
        assertThat(filled.get("recordedTransaction").asBoolean()).isFalse();
        assertThat(count("income_receipts")).as("no second receipt").isEqualTo(1);
        assertThat(count("transactions")).as("no second deposit").isEqualTo(1);
        // Linking moves no money: the deposit was already in the account.
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balanceBefore);
        // Counted once, at what arrived: 2000 became 2010, not 4010.
        assertThat(summaryField(household.owner(), "income"))
                .isEqualByComparingTo(incomeBefore.add(new BigDecimal("10.00")));

        // Unlinking puts it back as it was: received, no deposit, at 2000 (ADR-0045, V83).
        ApiResponse unlinked =
                household.owner().delete("/api/transactions/" + deposit + "/plan-link");
        assertThat(unlinked.status()).as(unlinked.body()).isIn(200, 204);
        JsonNode putBack = paycheck(household.owner(), payDay);
        assertThat(putBack.get("received").asBoolean()).isTrue();
        assertThat(putBack.get("receivedWithoutDeposit").asBoolean()).isTrue();
        assertThat(putBack.get("receivedAmount").asString()).isEqualTo("2000.0000");
        assertThat(count("income_receipts")).isEqualTo(1);
        assertThat(count("transactions")).as("the deposit stays").isEqualTo(1);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balanceBefore);
        assertThat(summaryField(household.owner(), "income")).isEqualByComparingTo(incomeBefore);
        // And it can be filled again.
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/transactions/" + deposit + "/plan-link",
                                        "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}"
                                                .formatted(salary, payDay))
                                .status())
                .isEqualTo(200);

        // A paycheck that already has its deposit is still not offered or attachable.
        UUID another = charge(household.owner(), checking, payDay, "2000.00", "Somebody Else");
        JsonNode again =
                JSON.readTree(
                        household
                                .owner()
                                .get("/api/transactions/" + another + "/plan-candidates")
                                .body());
        for (JsonNode offered : again.get("income")) {
            assertThat(offered.get("payDate").asString()).isNotEqualTo(payDay.toString());
        }
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/transactions/" + another + "/plan-link",
                                        "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}"
                                                .formatted(salary, payDay))
                                .status())
                .isEqualTo(409);
    }

    // --------------------------------------------------------------------------- duplicate check

    @Test
    void the_duplicate_check_finds_the_same_account_amount_and_payee_within_three_days() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID same = charge(household.owner(), checking, pay().minusDays(3), "-65.00", "ENT");
        charge(household.owner(), checking, pay().minusDays(4), "-65.00", "ENT");
        charge(household.owner(), checking, pay(), "-65.00", "VOLTA");
        charge(household.owner(), checking, pay(), "-64.99", "ENT");
        charge(household.owner(), checking, pay(), "65.00", "ENT");
        charge(household.owner(), savings, pay(), "-65.00", "ENT");

        JsonNode found = duplicates(household.owner(), checking, "-65.00", pay(), "ent", null);

        assertThat(found.get("windowDays").asInt()).isEqualTo(3);
        assertThat(found.get("truncated").asBoolean()).isFalse();
        assertThat(found.get("duplicates")).hasSize(1);
        JsonNode one = found.at("/duplicates/0");
        assertThat(one.get("id").asString()).isEqualTo(same.toString());
        assertThat(one.get("amount").asString()).isEqualTo("-65.0000");
        assertThat(one.get("currency").asString()).isEqualTo("GBP");
        assertThat(one.get("payeeName").asString()).isEqualTo("ENT");
        assertThat(one.get("daysApart").asInt()).isEqualTo(-3);
        assertThat(one.get("accountName").asString()).isEqualTo("Checking");
    }

    @Test
    void two_rows_with_no_payee_match_and_a_payee_never_recorded_matches_nothing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID bare =
                createTransaction(
                        household.owner(), checking, pay().minusDays(1).toString(), "-12.00", null);
        charge(household.owner(), checking, pay(), "-12.00", "Cafe");

        JsonNode payeeless = duplicates(household.owner(), checking, "-12.00", pay(), null, null);
        JsonNode blank = duplicates(household.owner(), checking, "-12.00", pay(), "  ", null);
        JsonNode stranger =
                duplicates(household.owner(), checking, "-12.00", pay(), "Never Seen", null);
        JsonNode edit = duplicates(household.owner(), checking, "-12.00", pay(), null, bare);

        assertThat(payeeless.get("duplicates")).hasSize(1);
        assertThat(payeeless.at("/duplicates/0/id").asString()).isEqualTo(bare.toString());
        assertThat(payeeless.at("/duplicates/0/payeeName").isNull()).isTrue();
        assertThat(blank.get("duplicates")).hasSize(1);
        assertThat(stranger.get("duplicates")).isEmpty();
        assertThat(edit.get("duplicates"))
                .as("the row being edited is not its own duplicate")
                .isEmpty();
        assertThat(count("payees WHERE name = 'Never Seen'")).isZero();
    }

    @Test
    void the_duplicate_check_is_capped_and_says_so_and_lists_the_nearest_first() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        for (int index = 0; index < 12; index++) {
            charge(
                    household.owner(),
                    checking,
                    pay().minusDays(index % 4 == 3 ? 3 : index % 3),
                    "-5.00",
                    "Cafe");
        }

        JsonNode found = duplicates(household.owner(), checking, "-5.00", pay(), "Cafe", null);

        assertThat(found.get("duplicates")).hasSize(10);
        assertThat(found.get("truncated").asBoolean()).isTrue();
        assertThat(found.at("/duplicates/0/daysApart").asInt()).isZero();
    }

    @Test
    void the_duplicate_check_is_household_scoped_open_to_a_viewer_and_validated() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID theirAccount = seedTheirAccount();
        charge(household.owner(), checking, pay(), "-65.00", "ENT");

        ApiResponse viewer =
                household.viewer().get(duplicatesPath(checking, "-65.00", pay(), "ENT", null));
        ApiResponse theirs =
                household.owner().get(duplicatesPath(theirAccount, "-42.00", today(), null, null));
        ApiResponse badAmount =
                household.owner().get(duplicatesPath(checking, "lots", pay(), "ENT", null));
        ApiResponse zero =
                household.owner().get(duplicatesPath(checking, "0.00", pay(), "ENT", null));
        ApiResponse missing = household.owner().get("/api/transactions/duplicates?date=" + pay());
        ApiResponse nobody =
                anonymous().get(duplicatesPath(checking, "-65.00", pay(), "ENT", null));
        ApiResponse phone =
                mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel")
                        .get(duplicatesPath(checking, "-65.00", pay(), "ENT", null));

        assertThat(viewer.status()).isEqualTo(200);
        assertThat(theirs.status())
                .as("their account is not found, so neither is their row")
                .isEqualTo(404);
        assertThat(badAmount.status()).isEqualTo(400);
        assertThat(zero.status()).isEqualTo(400);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(nobody.status()).isEqualTo(401);
        assertThat(phone.status()).isEqualTo(200);
        assertThat(JSON.readTree(phone.body()).get("duplicates")).hasSize(1);
    }

    // ---------------------------------------------------------------------- review follow-ups

    @Test
    void the_paycheck_put_refuses_a_transfer_leg_and_a_foreign_currency_deposit() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID dollars = account(household.owner(), "Dollars", "USD");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDay = month().atDay(1);
        household
                .owner()
                .post(
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"5.00\"}"
                                .formatted(checking, savings, payDay));
        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE transfer_group_id IS NOT NULL"
                                + " AND amount > 0 LIMIT 1",
                        UUID.class);
        UUID abroad = charge(household.owner(), dollars, payDay, "2000.00", "Employer");
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse transfer =
                receive(
                        household.owner(),
                        salary,
                        payDay,
                        "{\"transactionId\":\"%s\"}".formatted(leg));
        ApiResponse foreign =
                receive(
                        household.owner(),
                        salary,
                        payDay,
                        "{\"transactionId\":\"%s\"}".formatted(abroad));

        assertThat(transfer.status()).as(transfer.body()).isEqualTo(422);
        assertThat(transfer.stringField("code")).isEqualTo("plan-link-not-applicable");
        assertThat(foreign.status()).as(foreign.body()).isEqualTo(422);
        assertThat(foreign.stringField("code")).isEqualTo("plan-link-not-applicable");
        assertThat(paycheck(household.owner(), payDay).get("received").asBoolean()).isFalse();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(before);
    }

    @Test
    void
            the_duplicate_check_keeps_the_nearest_when_more_than_a_page_match_and_excludes_in_the_query() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        // Twelve at three days after (the newest, so a newest-first page would be all of them) and
        // one on the day itself.
        for (int index = 0; index < 12; index++) {
            charge(household.owner(), checking, pay().plusDays(3), "-5.00", "Cafe");
        }
        UUID nearest = charge(household.owner(), checking, pay(), "-5.00", "Cafe");

        JsonNode found = duplicates(household.owner(), checking, "-5.00", pay(), "Cafe", null);
        JsonNode without = duplicates(household.owner(), checking, "-5.00", pay(), "Cafe", nearest);

        assertThat(found.get("duplicates")).hasSize(10);
        assertThat(found.get("truncated").asBoolean()).isTrue();
        assertThat(found.at("/duplicates/0/id").asString()).isEqualTo(nearest.toString());
        assertThat(without.get("duplicates")).hasSize(10);
        assertThat(without.get("truncated").asBoolean()).isTrue();
        assertThat(without.at("/duplicates/0/daysApart").asInt()).isEqualTo(3);
    }

    @Test
    void putting_the_transaction_an_occurrence_already_holds_is_a_200_not_a_409() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID spent = charge(household.owner(), checking, pay(), "-42.00", "Somebody");
        String body = "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(spent);
        assertThat(markPaid(household.owner(), gym, pay(), body).status()).isEqualTo(200);
        BigDecimal before = accountBalance(household.owner(), checking);

        ApiResponse again = markPaid(household.owner(), gym, pay(), body);

        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(JSON.readTree(again.body()).get("transactionId").asString())
                .isEqualTo(spent.toString());
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(before);
        assertThat(count("transactions")).isEqualTo(1);
        // A different transaction for the same occurrence is still a conflict.
        UUID other = charge(household.owner(), checking, pay(), "-42.00", "Somebody");
        assertThat(
                        markPaid(
                                        household.owner(),
                                        gym,
                                        pay(),
                                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}"
                                                .formatted(other))
                                .status())
                .isEqualTo(409);
    }

    @Test
    void a_viewer_and_a_browser_without_csrf_cannot_patch_with_a_link_or_put_a_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00", pay().getDayOfMonth());
        UUID spent = charge(household.owner(), checking, pay(), "-42.00", "Somebody");
        long version = household.owner().get("/api/transactions/" + spent).numberField("version");
        String patch =
                "{\"version\":%d,\"planLink\":%s}".formatted(version, link(gym, pay(), false));
        String put = "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(spent);

        ApiResponse viewer = household.viewer().patch("/api/transactions/" + spent, patch);
        ApiResponse forgedPatch =
                signIn(OWNER_EMAIL, OWNER_SECRET)
                        .withoutCsrfToken()
                        .patch("/api/transactions/" + spent, patch);
        ApiResponse forgedPut =
                signIn(OWNER_EMAIL, OWNER_SECRET)
                        .withoutCsrfToken()
                        .put("/api/bills/" + gym + "/occurrences/" + pay(), put);
        ApiResponse viaPhone =
                mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel")
                        .patch("/api/transactions/" + spent, patch);

        assertThat(viewer.status()).isEqualTo(403);
        assertThat(forgedPatch.status()).isEqualTo(403);
        assertThat(forgedPut.status()).isEqualTo(403);
        assertThat(viaPhone.status()).as(viaPhone.body()).isEqualTo(200);
    }

    @Test
    void another_households_bill_or_source_in_a_link_is_a_404_and_leaves_nothing_behind() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        seedTheirTransaction();
        UUID theirHousehold =
                jdbc.queryForObject("SELECT id FROM households WHERE name = 'Hopper'", UUID.class);
        UUID theirBill = UUID.randomUUID();
        UUID theirSource = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule, anchor_date)"
                        + " VALUES (?, ?, 'Theirs', 42, 'ONE_TIME', ?)",
                theirBill,
                theirHousehold,
                java.sql.Date.valueOf(pay()));
        jdbc.update(
                "INSERT INTO income_sources (id, household_id, name, amount, schedule, anchor_date)"
                        + " VALUES (?, ?, 'Theirs', 500, 'ONE_TIME', ?)",
                theirSource,
                theirHousehold,
                java.sql.Date.valueOf(pay()));
        UUID mine = charge(household.owner(), checking, pay(), "-42.00", "Somebody");
        UUID deposit = charge(household.owner(), checking, pay(), "7.00", "Somebody");
        long depositVersion =
                household.owner().get("/api/transactions/" + deposit).numberField("version");
        long rows = count("transactions");
        long payees = count("payees");
        long version = household.owner().get("/api/transactions/" + mine).numberField("version");
        String theirBillLink = link(theirBill, pay(), false);
        String theirSourceLink =
                "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}".formatted(theirSource, pay());

        ApiResponse postBill =
                create(household.owner(), checking, pay(), "-1.00", "Fresh Payee", theirBillLink);
        ApiResponse postSource =
                create(household.owner(), checking, pay(), "1.00", "Fresh Payee", theirSourceLink);
        ApiResponse patchBill =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + mine,
                                "{\"version\":%d,\"planLink\":%s}"
                                        .formatted(version, theirBillLink));
        ApiResponse patchSource =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + deposit,
                                "{\"version\":%d,\"planLink\":%s}"
                                        .formatted(depositVersion, theirSourceLink));

        assertThat(postBill.status()).as(postBill.body()).isEqualTo(404);
        assertThat(postSource.status()).as(postSource.body()).isEqualTo(404);
        assertThat(patchBill.status()).as(patchBill.body()).isEqualTo(404);
        assertThat(patchSource.status()).as(patchSource.body()).isEqualTo(404);
        assertThat(count("transactions")).isEqualTo(rows);
        assertThat(count("payees")).as("no payee left behind").isEqualTo(payees);
        assertThat(count("bill_occurrences")).isZero();
        assertThat(count("income_receipts")).isZero();
    }

    // ------------------------------------------------------------------------------- helpers

    private ApiResponse create(
            ApiClient client,
            UUID account,
            LocalDate date,
            String amount,
            String payee,
            String planLink) {
        return client.post("/api/transactions", body(account, date, amount, payee, planLink));
    }

    private static String body(
            UUID account, LocalDate date, String amount, String payee, String planLink) {
        return """
                {"accountId":"%s","date":"%s","amount":"%s","payeeName":"%s","planLink":%s}
                """
                .formatted(account, date, amount, payee, planLink);
    }

    private static String link(UUID bill, LocalDate due, boolean remember) {
        return "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"rememberRule\":%s}"
                .formatted(bill, due, remember);
    }

    private ApiResponse markPaid(ApiClient client, UUID bill, LocalDate due, String body) {
        return client.put("/api/bills/" + bill + "/occurrences/" + due, body);
    }

    private ApiResponse receive(ApiClient client, UUID source, LocalDate payDate, String body) {
        return client.put("/api/income/" + source + "/paychecks/" + payDate, body);
    }

    private static String formPath(
            String direction, LocalDate date, String amount, UUID account, String payee) {
        return "/api/plan-candidates?direction=%s&date=%s&amount=%s&accountId=%s%s"
                .formatted(
                        direction,
                        date,
                        amount,
                        account,
                        payee == null ? "" : "&payeeName=" + payee.replace(" ", "%20"));
    }

    private JsonNode formCandidates(
            ApiClient client,
            String direction,
            LocalDate date,
            String amount,
            UUID account,
            String payee) {
        ApiResponse response = client.get(formPath(direction, date, amount, account, payee));
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static String suggested(JsonNode candidates, LocalDate due) {
        for (JsonNode each : candidates.get("bills")) {
            if (each.get("suggested").asBoolean()
                    && each.get("dueDate").asString().equals(due.toString())) {
                return each.get("billId").asString();
            }
        }
        return null;
    }

    private static String suggestedBy(JsonNode candidates) {
        for (JsonNode each : candidates.get("bills")) {
            if (each.get("suggested").asBoolean()) {
                return each.get("suggestedBy").asString();
            }
        }
        return null;
    }

    private static JsonNode forBill(JsonNode candidates, UUID bill, LocalDate due) {
        for (JsonNode each : candidates.get("bills")) {
            if (each.get("billId").asString().equals(bill.toString())
                    && each.get("dueDate").asString().equals(due.toString())) {
                return each;
            }
        }
        throw new AssertionError("bill " + bill + " is not offered on " + due);
    }

    private static String duplicatesPath(
            UUID account, String amount, LocalDate date, String payee, UUID exclude) {
        return "/api/transactions/duplicates?accountId=%s&amount=%s&date=%s%s%s"
                .formatted(
                        account,
                        amount,
                        date,
                        payee == null ? "" : "&payeeName=" + payee.replace(" ", "%20"),
                        exclude == null ? "" : "&excludeId=" + exclude);
    }

    private JsonNode duplicates(
            ApiClient client,
            UUID account,
            String amount,
            LocalDate date,
            String payee,
            UUID exclude) {
        ApiResponse response = client.get(duplicatesPath(account, amount, date, payee, exclude));
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private JsonNode occurrence(ApiClient client, UUID bill, LocalDate dueDate) {
        ApiResponse page = client.get("/api/bills/" + bill + "?period=" + YearMonth.from(dueDate));
        assertThat(page.status()).as(page.body()).isEqualTo(200);
        for (JsonNode each : JSON.readTree(page.body()).get("occurrences")) {
            if (dueDate.toString().equals(each.get("dueDate").asString())) {
                return each;
            }
        }
        throw new AssertionError("no occurrence on " + dueDate + " in " + page.body());
    }

    private JsonNode paycheck(ApiClient client, LocalDate payDate) {
        ApiResponse page = client.get("/api/income?period=" + YearMonth.from(payDate));
        for (JsonNode source : JSON.readTree(page.body()).get("content")) {
            for (JsonNode each : source.get("paychecks")) {
                if (payDate.toString().equals(each.get("payDate").asString())) {
                    return each;
                }
            }
        }
        throw new AssertionError("no paycheck on " + payDate + " in " + page.body());
    }

    private BigDecimal notInPlan(ApiClient client) {
        return summaryField(client, "notInPlan");
    }

    private BigDecimal committed(ApiClient client) {
        return summaryField(client, "committed");
    }

    private BigDecimal summaryField(ApiClient client, String field) {
        ApiResponse summary = client.get("/api/periods/" + month() + "/summary");
        assertThat(summary.status()).as(summary.body()).isEqualTo(200);
        return new BigDecimal(summary.stringField(field));
    }

    private UUID bill(ApiClient client, String name, String amount, int dayOfMonth) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, dayOfMonth));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID salary(ApiClient client, String amount, UUID account) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        """
                        {"name":"Salary","amount":"%s","accountId":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                        """
                                .formatted(amount, account));
        if (response.status() != 201) {
            throw new AssertionError("could not create an income source: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID account(ApiClient client, String name, String currency) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CHECKING","currency":"%s","openingBalance":"0.0000"}
                        """
                                .formatted(name, currency));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /** A transaction with a payee, through the same endpoint a person uses (and so auto-attach). */
    private UUID charge(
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

    /** A charge rule written straight in, for what the check-in's completion would have written. */
    private void rule(UUID bill, String payee, UUID account) {
        jdbc.update(
                """
                INSERT INTO charge_rules (id, household_id, bill_id, payee_id, account_id)
                SELECT gen_random_uuid(), b.household_id, b.id, p.id, CAST(? AS uuid)
                  FROM bills b, payees p
                 WHERE b.id = ? AND p.name = ? AND p.household_id = b.household_id
                """,
                account,
                bill,
                payee);
        assertThat(count("charge_rules")).isPositive();
    }

    /** A second household's account, which this household must never reach. */
    private UUID seedTheirAccount() {
        seedTheirTransaction();
        return jdbc.queryForObject("SELECT id FROM accounts WHERE name = 'Hers'", UUID.class);
    }

    private UUID seedTheirTransaction() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID transaction = UUID.randomUUID();
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere-" + owner + "@example.com");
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
                                            + " amount) VALUES (?, ?, ?, ?, -42.00)",
                                    transaction,
                                    household,
                                    account,
                                    today());
                        });
        return transaction;
    }
}
