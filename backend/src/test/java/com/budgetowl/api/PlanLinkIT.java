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
 * Attaching an existing transaction to the bill or paycheck it paid, detaching it again, and a
 * charge rule doing it as the transaction arrives (#112, ADR-0045).
 *
 * <p>Every case works on the real ledger and asserts the account balance, not only the plan item:
 * attaching links, it never writes a second transaction (CLAUDE.md rule 13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "PlanLinkService#attach",
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, boolean)",
            "PlanLinkService#attachToIncome",
            "PlanLinkService#detach"
        },
        writers = {com.budgetowl.planlink.service.PlanLinkService.class})
class PlanLinkIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    /** The bills' due date: the 15th of this month. */
    private static LocalDate due() {
        return month().atDay(15);
    }

    /**
     * The due date nearest today, as the candidates are ordered (days apart, then the earlier):
     * usually {@link #due()}, but on the 31st the 15th of next month is a day nearer.
     */
    private static LocalDate nearestDue() {
        return java.util.stream.Stream.of(due().minusMonths(1), due(), due().plusMonths(1))
                .min(
                        java.util.Comparator.comparingLong(
                                        (LocalDate each) ->
                                                Math.abs(
                                                        java.time.temporal.ChronoUnit.DAYS.between(
                                                                each, today())))
                                .thenComparing(each -> each))
                .orElseThrow();
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------------ candidates

    @Test
    void candidates_are_the_unpaid_occurrences_nearest_first_with_the_matching_one_suggested() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        bill(household.owner(), "Rent", "1200.00");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        JsonNode found = candidates(household.owner(), spent);

        assertThat(found.get("kind").asString()).isEqualTo("BILL");
        assertThat(found.get("currency").asString()).isEqualTo("GBP");
        assertThat(found.get("truncated").asBoolean()).isFalse();
        assertThat(found.get("income")).isEmpty();
        JsonNode first = found.at("/bills/0");
        assertThat(first.get("billId").asString()).isEqualTo(gym.toString());
        assertThat(first.get("dueDate").asString()).isEqualTo(nearestDue().toString());
        assertThat(first.get("expectedAmount").asString()).isEqualTo("42.0000");
        assertThat(first.get("suggested").asBoolean()).isTrue();
        // The payee "Gym Co" is the bill "Gym" in other words; the amount alone suggests nothing.
        assertThat(first.get("suggestedBy").asString()).isEqualTo("NAME_MATCH");
        // This month and the month either side, for each of the two bills.
        assertThat(found.get("bills")).hasSize(6);
        long suggested = 0;
        for (JsonNode each : found.get("bills")) {
            suggested += each.get("suggested").asBoolean() ? 1 : 0;
        }
        assertThat(suggested).isEqualTo(1);
    }

    @Test
    void two_bills_of_the_same_amount_suggest_nothing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        bill(household.owner(), "Netflix", "15.00");
        bill(household.owner(), "Spotify", "15.00");
        UUID spent = charge(household.owner(), checking, today(), "-15.00", "Somebody");

        JsonNode found = candidates(household.owner(), spent);

        for (JsonNode each : found.get("bills")) {
            assertThat(each.get("suggested").asBoolean()).isFalse();
            assertThat(each.get("suggestedBy").isNull()).isTrue();
        }
    }

    @Test
    void a_charge_rule_for_the_payee_and_account_decides_between_bills_of_one_amount() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        bill(household.owner(), "Netflix", "15.00");
        UUID spotify = bill(household.owner(), "Spotify", "15.00");
        UUID spent = charge(household.owner(), checking, today(), "-15.00", "SPOTIFY AB");
        rule(spotify, "SPOTIFY AB", checking);

        JsonNode first = candidates(household.owner(), spent).at("/bills/0");

        assertThat(first.get("billId").asString()).isEqualTo(spotify.toString());
        assertThat(first.get("suggestedBy").asString()).isEqualTo("RULE_MATCH");
    }

    @Test
    void a_rule_whose_amount_does_not_fit_is_not_a_rule_suggestion() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID netflix = bill(household.owner(), "Netflix", "15.00");
        UUID spent = charge(household.owner(), checking, today(), "-19.99", "NETFLIX");
        rule(netflix, "NETFLIX", checking);

        JsonNode found = candidates(household.owner(), spent);

        for (JsonNode each : found.get("bills")) {
            assertThat(each.get("amountMatches").asBoolean()).isFalse();
            // Never because of the rule: its amount does not fit. The payee is still the bill's
            // name, which is the only reason left.
            assertThat(
                            each.get("suggestedBy").isNull()
                                    || each.get("suggestedBy").asString().equals("NAME_MATCH"))
                    .isTrue();
        }
    }

    @Test
    void a_paid_occurrence_is_not_offered_again() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID first = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        UUID second = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        assertThat(attachBill(household.owner(), first, gym, due(), false).status()).isEqualTo(200);

        JsonNode found = candidates(household.owner(), second);

        for (JsonNode each : found.get("bills")) {
            assertThat(each.get("dueDate").asString()).isNotEqualTo(due().toString());
        }
    }

    @Test
    void money_in_is_offered_the_expected_paychecks_and_the_matching_one_is_suggested() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        UUID deposit = charge(household.owner(), checking, month().atDay(1), "2000.00", "Salary");

        JsonNode found = candidates(household.owner(), deposit);

        assertThat(found.get("kind").asString()).isEqualTo("INCOME");
        assertThat(found.get("bills")).isEmpty();
        JsonNode first = found.at("/income/0");
        assertThat(first.get("incomeSourceId").asString()).isEqualTo(salary.toString());
        assertThat(first.get("payDate").asString()).isEqualTo(month().atDay(1).toString());
        assertThat(first.get("plannedAmount").asString()).isEqualTo("2000.0000");
        assertThat(first.get("amountMatches").asBoolean()).isTrue();
        assertThat(first.get("suggested").asBoolean()).isTrue();
        assertThat(first.get("suggestedBy").asString()).isEqualTo("NAME_MATCH");
    }

    @Test
    void a_deposit_of_the_same_size_from_a_payee_with_another_name_is_not_suggested() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        salary(household.owner(), "2000.00", checking);
        UUID deposit = charge(household.owner(), checking, month().atDay(1), "2000.00", "Employer");

        JsonNode first = candidates(household.owner(), deposit).at("/income/0");

        // The amount fits and is said so, but it is information, not a reason to pre-pick it.
        assertThat(first.get("amountMatches").asBoolean()).isTrue();
        assertThat(first.get("suggested").asBoolean()).isFalse();
    }

    @Test
    void a_transfer_another_currency_and_an_owned_row_are_offered_nothing_and_say_why() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID dollars = account(household.owner(), "Dollars", "USD");
        UUID gym = bill(household.owner(), "Gym", "42.00");

        ApiResponse moved =
                household
                        .owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"10.00\"}"
                                        .formatted(checking, savings, today()));
        assertThat(moved.status()).as(moved.body()).isEqualTo(201);
        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE transfer_group_id IS NOT NULL LIMIT 1",
                        UUID.class);
        UUID abroad = charge(household.owner(), dollars, today(), "-42.00", "Gym Co");
        UUID owned = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        attachBill(household.owner(), owned, gym, due(), false);

        assertThat(candidates(household.owner(), leg).get("reason").asString())
                .isEqualTo("TRANSFER");
        assertThat(candidates(household.owner(), abroad).get("reason").asString())
                .isEqualTo("FOREIGN_CURRENCY");
        JsonNode ownedAnswer = candidates(household.owner(), owned);
        assertThat(ownedAnswer.get("reason").asString()).isEqualTo("ALREADY_PLANNED");
        assertThat(ownedAnswer.get("kind").asString()).isEqualTo("NONE");
        assertThat(ownedAnswer.get("bills")).isEmpty();
    }

    @Test
    void a_viewer_can_read_candidates() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse response =
                household.viewer().get("/api/transactions/" + spent + "/plan-candidates");

        assertThat(response.status()).isEqualTo(200);
    }

    @Test
    void an_irregular_bill_is_offered_on_the_charges_own_date_and_attaching_creates_the_row() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        ApiResponse vet =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                "{\"name\":\"Vet\",\"expectedAmount\":\"120.00\","
                                        + "\"schedule\":{\"kind\":\"IRREGULAR\"}}");
        UUID vetId = UUID.fromString(vet.stringField("id"));
        UUID first = charge(household.owner(), checking, today(), "-120.00", "Vet Ltd");
        UUID second = charge(household.owner(), checking, today(), "-120.00", "Vet Ltd");

        JsonNode offered = candidates(household.owner(), first).at("/bills/0");
        ApiResponse attached = attachBill(household.owner(), first, vetId, today(), false);

        assertThat(offered.get("billId").asString()).isEqualTo(vetId.toString());
        assertThat(offered.get("dueDate").asString()).isEqualTo(today().toString());
        assertThat(offered.get("suggestedBy").asString()).isEqualTo("NAME_MATCH");
        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(occurrence(household.owner(), vetId, today()).get("status").asString())
                .isEqualTo("PAID");
        // The date is taken now, so a second charge that day is not offered the same one.
        assertThat(candidates(household.owner(), second).get("bills")).isEmpty();
    }

    @Test
    void a_retired_bill_and_one_that_has_not_started_are_not_offered() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        household.owner().patch("/api/bills/" + gym, "{\"version\":0,\"active\":false}");
        household
                .owner()
                .post(
                        "/api/bills",
                        "{\"name\":\"Pool\",\"expectedAmount\":\"42.00\",\"startDate\":\"2099-04-05\","
                                + "\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":15}}");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        JsonNode found = candidates(household.owner(), spent);

        assertThat(found.get("kind").asString()).isEqualTo("BILL");
        assertThat(found.get("bills")).isEmpty();
    }

    @Test
    void more_candidates_than_fifty_are_cut_with_the_nearest_first() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        for (int each = 0; each < 18; each++) {
            bill(household.owner(), "Bill " + each, "10.00");
        }
        UUID spent = charge(household.owner(), checking, today(), "-77.00", "Somebody");

        JsonNode found = candidates(household.owner(), spent);

        assertThat(found.get("truncated").asBoolean()).isTrue();
        assertThat(found.get("bills")).hasSize(50);
        assertThat(found.at("/bills/0/dueDate").asString()).isEqualTo(nearestDue().toString());
    }

    @Test
    void a_rule_leaves_alone_a_refund_a_future_dated_charge_and_a_retired_bill() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID pool = bill(household.owner(), "Pool", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Pool Co");
        rule(gym, "Gym Co", checking);
        rule(pool, "Pool Co", checking);
        household.owner().patch("/api/bills/" + pool, "{\"version\":0,\"active\":false}");

        charge(household.owner(), checking, today(), "42.00", "Gym Co");
        charge(household.owner(), checking, today().plusDays(5), "-42.00", "Gym Co");
        charge(household.owner(), checking, today(), "-42.00", "Pool Co");
        createTransaction(household.owner(), checking, today().toString(), "-42.00", null);

        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
        assertThat(count("bill_occurrences")).isZero();
    }

    // ------------------------------------------------------------------------------- attach

    @Test
    void attaching_pays_the_occurrence_writes_no_transaction_and_moves_no_balance() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-41.50", "Gym Co");
        BigDecimal balance = accountBalance(household.owner(), checking);
        BigDecimal unplannedBefore = notInPlan(household.owner());
        long rows = count("transactions");

        ApiResponse attached = attachBill(household.owner(), spent, gym, due(), false);

        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(attached.stringField("kind")).isEqualTo("BILL");
        assertThat(attached.stringField("billName")).isEqualTo("Gym");
        assertThat(attached.stringField("amount")).isEqualTo("41.5000");
        assertThat(attached.stringField("currency")).isEqualTo("GBP");
        assertThat(attached.stringField("statusSource")).isEqualTo("MANUAL");
        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence.get("actualAmount").asString()).isEqualTo("41.5000");
        assertThat(occurrence.get("paidDate").asString()).isEqualTo(today().toString());
        assertThat(occurrence.get("transactionId").asString()).isEqualTo(spent.toString());
        assertThat(occurrence.get("recordedTransaction").asBoolean()).isFalse();
        assertThat(count("transactions")).isEqualTo(rows);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
        assertThat(unplannedBefore.subtract(notInPlan(household.owner())))
                .isEqualByComparingTo("41.50");
    }

    @Test
    void remembering_the_rule_writes_the_charge_rule_for_the_payee_and_account() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse attached = attachBill(household.owner(), spent, gym, due(), true);

        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(attached.body()).contains("\"ruleRemembered\":true");
        JsonNode rules = JSON.readTree(household.owner().get("/api/charge-rules").body());
        assertThat(rules.get("content")).hasSize(1);
        assertThat(rules.at("/content/0/billId").asString()).isEqualTo(gym.toString());
    }

    @Test
    void remembering_a_rule_for_a_transaction_with_no_payee_is_refused_and_attaches_nothing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent =
                createTransaction(household.owner(), checking, today().toString(), "-42.00", null);

        ApiResponse refused = attachBill(household.owner(), spent, gym, due(), true);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void attaching_a_deposit_marks_the_paycheck_received_with_it_and_moves_no_balance() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        UUID deposit = charge(household.owner(), checking, month().atDay(1), "1990.00", "Employer");
        BigDecimal balance = accountBalance(household.owner(), checking);
        long rows = count("transactions");

        ApiResponse attached = attachPaycheck(household.owner(), deposit, salary, month().atDay(1));

        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(attached.stringField("kind")).isEqualTo("INCOME");
        assertThat(attached.stringField("amount")).isEqualTo("1990.0000");
        JsonNode paycheck = paycheck(household.owner(), month().atDay(1));
        assertThat(paycheck.get("received").asBoolean()).isTrue();
        assertThat(paycheck.get("receivedAmount").asString()).isEqualTo("1990.0000");
        assertThat(paycheck.get("transactionId").asString()).isEqualTo(deposit.toString());
        assertThat(paycheck.get("recordedTransaction").asBoolean()).isFalse();
        assertThat(count("transactions")).isEqualTo(rows);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
    }

    @Test
    void the_same_transaction_cannot_be_attached_twice() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID pool = bill(household.owner(), "Pool", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        assertThat(attachBill(household.owner(), spent, gym, due(), false).status()).isEqualTo(200);

        ApiResponse again = attachBill(household.owner(), spent, pool, due(), false);

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("transaction-already-planned");
        assertThat(occurrence(household.owner(), pool, due()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void a_paid_occurrence_takes_no_second_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID first = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        UUID second = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        attachBill(household.owner(), first, gym, due(), false);

        ApiResponse refused = attachBill(household.owner(), second, gym, due(), false);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("conflict");
        assertThat(occurrence(household.owner(), gym, due()).get("transactionId").asString())
                .isEqualTo(first.toString());
    }

    @Test
    void a_transaction_a_payment_recorded_cannot_be_attached_elsewhere() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID pool = bill(household.owner(), "Pool", "42.00");
        household
                .owner()
                .put(
                        "/api/bills/" + gym + "/occurrences/" + due(),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));
        UUID recorded =
                jdbc.queryForObject("SELECT transaction_id FROM bill_occurrences", UUID.class);

        ApiResponse refused = attachBill(household.owner(), recorded, pool, due(), false);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("transaction-already-planned");
    }

    @Test
    void money_in_cannot_pay_a_bill_and_money_out_cannot_be_a_paycheck() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID salary = salary(household.owner(), "2000.00", checking);
        UUID refund = charge(household.owner(), checking, today(), "42.00", "Gym Co");
        UUID spent = charge(household.owner(), checking, today(), "-2000.00", "Elsewhere");

        ApiResponse in = attachBill(household.owner(), refund, gym, due(), false);
        ApiResponse out = attachPaycheck(household.owner(), spent, salary, month().atDay(1));

        assertThat(in.status()).isEqualTo(422);
        assertThat(in.stringField("code")).isEqualTo("plan-link-not-applicable");
        assertThat(out.status()).isEqualTo(422);
    }

    @Test
    void a_transfer_and_another_currency_cannot_be_attached() {
        Household household = seedHousehold();
        UUID dollars = account(household.owner(), "Dollars", "USD");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID abroad = charge(household.owner(), dollars, today(), "-42.00", "Gym Co");

        ApiResponse refused = attachBill(household.owner(), abroad, gym, due(), false);

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.body()).contains("FOREIGN_CURRENCY");
    }

    @Test
    void a_viewer_cannot_attach_or_detach() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse attach = attachBill(household.viewer(), spent, gym, due(), false);
        ApiResponse detach = household.viewer().delete("/api/transactions/" + spent + "/plan-link");

        assertThat(attach.status()).isEqualTo(403);
        assertThat(detach.status()).isEqualTo(403);
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void a_member_can_attach() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse attached = attachBill(household.member(), spent, gym, due(), false);

        assertThat(attached.status()).isEqualTo(200);
    }

    @Test
    void another_households_transaction_and_an_unknown_bill_are_a_404() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        UUID deposit = charge(household.owner(), checking, today(), "10.00", "Employer");
        UUID theirs = seedTheirs();

        assertThat(attachBill(household.owner(), theirs, gym, due(), false).status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get("/api/transactions/" + theirs + "/plan-candidates")
                                .status())
                .isEqualTo(404);
        assertThat(household.owner().delete("/api/transactions/" + theirs + "/plan-link").status())
                .isEqualTo(404);
        assertThat(attachBill(household.owner(), spent, UUID.randomUUID(), due(), false).status())
                .isEqualTo(404);
        assertThat(
                        attachPaycheck(
                                        household.owner(),
                                        deposit,
                                        UUID.randomUUID(),
                                        month().atDay(1))
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get("/api/transactions/" + UUID.randomUUID() + "/plan-candidates")
                                .status())
                .isEqualTo(404);
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void a_body_that_names_no_target_or_two_is_a_400() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        String path = "/api/transactions/" + spent + "/plan-link";

        assertThat(household.owner().post(path, "{}").status()).isEqualTo(400);
        assertThat(household.owner().post(path, "{\"billId\":\"%s\"}".formatted(gym)).status())
                .isEqualTo(400);
        assertThat(
                        household
                                .owner()
                                .post(
                                        path,
                                        "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"payDate\":\"%s\",\"incomeSourceId\":\"%s\"}"
                                                .formatted(gym, due(), due(), UUID.randomUUID()))
                                .status())
                .isEqualTo(400);
        assertThat(
                        household
                                .owner()
                                .post(
                                        path,
                                        "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"householdId\":\"%s\"}"
                                                .formatted(gym, due(), UUID.randomUUID()))
                                .status())
                .as("an unknown property is refused, so a household cannot be smuggled in")
                .isEqualTo(400);
    }

    @Test
    void a_browser_without_a_csrf_token_is_refused_and_a_phone_with_a_token_is_not() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID pool = bill(household.owner(), "Pool", "7.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        UUID other = charge(household.owner(), checking, today(), "-7.00", "Pool Co");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel");

        ApiResponse forged =
                signIn(OWNER_EMAIL, OWNER_SECRET)
                        .withoutCsrfToken()
                        .post(
                                "/api/transactions/" + spent + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}".formatted(gym, due()));
        ApiResponse bearer = attachBill(phone, other, pool, due(), false);

        assertThat(forged.status()).isEqualTo(403);
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
        assertThat(bearer.status()).as(bearer.body()).isEqualTo(200);
        assertThat(phone.get("/api/transactions/" + spent + "/plan-candidates").status())
                .isEqualTo(200);
        assertThat(phone.delete("/api/transactions/" + other + "/plan-link").status())
                .isEqualTo(204);
    }

    // ------------------------------------------------------------------------------- detach

    @Test
    void detaching_returns_the_occurrence_to_due_and_leaves_the_transaction_and_balance() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-41.50", "Gym Co");
        attachBill(household.owner(), spent, gym, due(), false);
        BigDecimal balance = accountBalance(household.owner(), checking);
        long rows = count("transactions");

        ApiResponse detached =
                household.owner().delete("/api/transactions/" + spent + "/plan-link");

        assertThat(detached.status()).isEqualTo(204);
        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("DUE");
        assertThat(occurrence.get("actualAmount").isNull()).isTrue();
        assertThat(occurrence.get("paidDate").isNull()).isTrue();
        assertThat(occurrence.get("transactionId").isNull()).isTrue();
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
        assertThat(count("transactions")).isEqualTo(rows);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(balance);
        assertThat(notInPlan(household.owner())).isEqualByComparingTo("41.50");
        assertThat(
                        household
                                .owner()
                                .get("/api/transactions/" + spent + "/plan-candidates")
                                .stringField("kind"))
                .isEqualTo("BILL");
    }

    @Test
    void detaching_a_deposit_returns_the_paycheck_to_expected_and_keeps_the_deposit() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        UUID deposit = charge(household.owner(), checking, month().atDay(1), "2000.00", "Employer");
        attachPaycheck(household.owner(), deposit, salary, month().atDay(1));
        long rows = count("transactions");

        ApiResponse detached =
                household.owner().delete("/api/transactions/" + deposit + "/plan-link");

        assertThat(detached.status()).isEqualTo(204);
        assertThat(paycheck(household.owner(), month().atDay(1)).get("received").asBoolean())
                .isFalse();
        assertThat(count("transactions")).isEqualTo(rows);
    }

    @Test
    void detaching_what_nothing_is_attached_to_is_a_404() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse detached =
                household.owner().delete("/api/transactions/" + spent + "/plan-link");

        assertThat(detached.status()).isEqualTo(404);
    }

    @Test
    void a_transaction_a_payment_recorded_is_not_detached_it_is_unpaid() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        household
                .owner()
                .put(
                        "/api/bills/" + gym + "/occurrences/" + due(),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));
        UUID recorded =
                jdbc.queryForObject("SELECT transaction_id FROM bill_occurrences", UUID.class);

        ApiResponse refused =
                household.owner().delete("/api/transactions/" + recorded + "/plan-link");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("transaction-recorded-by-bill");
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("PAID");
    }

    // ----------------------------------------------------------------------------- auto-attach

    @Test
    void a_new_charge_a_rule_matches_pays_the_occurrence_as_an_automatic_match() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        BigDecimal balance = accountBalance(household.owner(), checking);
        BigDecimal unplannedBefore = notInPlan(household.owner());

        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("AUTO_MATCHED");
        assertThat(occurrence.get("actualAmount").asString()).isEqualTo("42.0000");
        assertThat(occurrence.get("paidDate").asString()).isEqualTo(today().toString());
        assertThat(occurrence.get("transactionId").asString()).isEqualTo(spent.toString());
        assertThat(occurrence.get("recordedTransaction").asBoolean()).isFalse();
        assertThat(notInPlan(household.owner())).isEqualByComparingTo(unplannedBefore);
        // The charge itself moved the balance once, and the attach did not move it again.
        assertThat(accountBalance(household.owner(), checking))
                .isEqualByComparingTo(balance.subtract(new BigDecimal("42.00")));
    }

    @Test
    void the_automatic_match_can_be_detached_and_the_charge_stays() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse detached =
                household.owner().delete("/api/transactions/" + spent + "/plan-link");

        assertThat(detached.status()).isEqualTo(204);
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
        assertThat(household.owner().get("/api/transactions/" + spent).status()).isEqualTo(200);
    }

    @Test
    void a_charge_outside_the_bills_tolerance_is_left_for_a_person() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);

        charge(household.owner(), checking, today(), "-44.00", "Gym Co");

        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void a_bill_that_varies_matches_within_its_tolerance() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Power","expectedAmount":"80.00","amountVaries":true,
                                 "tolerance":"10.00","schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                                """);
        UUID power = UUID.fromString(created.stringField("id"));
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Power Co");
        rule(power, "Power Co", checking);

        charge(household.owner(), checking, today(), "-88.00", "Power Co");

        assertThat(occurrence(household.owner(), power, due()).get("statusSource").asString())
                .isEqualTo("AUTO_MATCHED");
    }

    @Test
    void a_charge_on_another_account_than_the_rules_is_left_alone() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);

        charge(household.owner(), savings, today(), "-42.00", "Gym Co");

        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void a_paid_occurrence_is_never_attached_again_by_a_rule() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID first = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        attachBill(household.owner(), first, gym, due(), true);

        UUID second = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("transactionId").asString()).isEqualTo(first.toString());
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE transaction_id = ?",
                                Long.class,
                                second))
                .isZero();
    }

    @Test
    void a_skipped_occurrence_is_never_attached_by_a_rule() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        household
                .owner()
                .put("/api/bills/" + gym + "/occurrences/" + due(), "{\"status\":\"SKIPPED\"}");

        charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("SKIPPED");
    }

    @Test
    void a_charge_a_rule_matches_in_an_import_pays_the_occurrence() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        String file =
                "Date,Payee,Reference,Amount\n"
                        + "%s,Gym Co,ref-1,-42.00\n"
                                .formatted(
                                        java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu")
                                                .format(today()));

        ApiResponse committed =
                previewThenCommit(household.owner(), checking, "CSV", utf8(file), CSV_OPTIONS);

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("AUTO_MATCHED");
        UUID imported =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE import_batch_id IS NOT NULL",
                        UUID.class);
        assertThat(occurrence.get("transactionId").asString()).isEqualTo(imported.toString());
        assertThat(notInPlan(household.owner())).isEqualByComparingTo("0.00");
    }

    @Test
    void deleting_an_auto_matched_charge_returns_the_bill_to_due() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse deleted = household.owner().delete("/api/transactions/" + spent);

        assertThat(deleted.status()).isEqualTo(204);
        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("DUE");
        assertThat(occurrence.get("actualAmount").isNull()).isTrue();
        assertThat(occurrence.get("paidDate").isNull()).isTrue();
        assertThat(occurrence.get("transactionId").isNull()).isTrue();
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
    }

    @Test
    void deleting_a_hand_attached_charge_leaves_the_bill_paid_as_it_always_did() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        attachBill(household.owner(), spent, gym, due(), false);

        household.owner().delete("/api/transactions/" + spent);

        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence.get("transactionId").isNull()).isTrue();
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
    }

    @Test
    void undoing_an_import_returns_what_a_rule_matched_to_due_and_keeps_hand_attached() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        String file =
                "Date,Payee,Reference,Amount\n"
                        + "%s,Gym Co,ref-1,-42.00\n"
                                .formatted(
                                        java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu")
                                                .format(today()));
        ApiResponse committed =
                previewThenCommit(household.owner(), checking, "CSV", utf8(file), CSV_OPTIONS);
        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(occurrence(household.owner(), gym, due()).get("statusSource").asString())
                .isEqualTo("AUTO_MATCHED");

        ApiResponse undone =
                household.owner().delete("/api/imports/" + committed.stringField("id"));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("DUE");
        assertThat(occurrence.get("transactionId").isNull()).isTrue();
        assertThat(occurrence.get("actualAmount").isNull()).isTrue();
        assertThat(occurrence.get("statusSource").asString()).isEqualTo("MANUAL");
    }

    @Test
    void undoing_an_import_leaves_an_occurrence_another_charge_has_since_taken() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        String file =
                "Date,Payee,Reference,Amount\n"
                        + "%s,Gym Co,ref-1,-42.00\n"
                                .formatted(
                                        java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu")
                                                .format(today()));
        ApiResponse committed =
                previewThenCommit(household.owner(), checking, "CSV", utf8(file), CSV_OPTIONS);
        UUID imported =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE import_batch_id IS NOT NULL",
                        UUID.class);
        // The import's row is unlinked, and another charge is matched to the occurrence instead.
        assertThat(
                        household
                                .owner()
                                .delete("/api/transactions/" + imported + "/plan-link")
                                .status())
                .isEqualTo(204);
        UUID other = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse undone =
                household.owner().delete("/api/imports/" + committed.stringField("id"));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        JsonNode occurrence = occurrence(household.owner(), gym, due());
        assertThat(occurrence.get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence.get("transactionId").asString()).isEqualTo(other.toString());
    }

    @Test
    void a_transaction_a_bill_owns_cannot_also_go_in_an_envelope_a_debt_payment_or_a_goal() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        attachBill(household.owner(), spent, gym, due(), false);
        ApiResponse envelope =
                household
                        .owner()
                        .post(
                                "/api/envelopes",
                                "{\"name\":\"Fun\",\"period\":\"%s\",\"amount\":\"100.00\"}"
                                        .formatted(month()));
        UUID debt = createDebt(household.owner(), "Visa", "600.00", "22.900", "18.00", null);
        ApiResponse goal =
                household
                        .owner()
                        .post("/api/goals", "{\"name\":\"Fund\",\"targetAmount\":\"6000\"}");

        ApiResponse entry =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + envelope.stringField("id") + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(spent));
        ApiResponse payment =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"42.00\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), spent));
        ApiResponse contribution =
                household
                        .owner()
                        .post(
                                "/api/goals/" + goal.stringField("id") + "/contributions",
                                "{\"amount\":\"42\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), spent));

        for (ApiResponse refused : new ApiResponse[] {entry, payment, contribution}) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("transaction-already-planned");
        }
        assertThat(count("envelope_entries")).isZero();
        assertThat(count("goal_contributions")).isZero();
    }

    // ------------------------------------------------------------------------------ debt bills

    @Test
    void a_candidate_bill_that_pays_a_debt_says_so_and_a_plain_one_does_not() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID visaBill = bill(household.owner(), "Visa", "118.00");
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", visaBill);
        bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-118.00", "Visa");

        JsonNode found = candidates(household.owner(), spent);

        for (JsonNode each : found.get("bills")) {
            boolean visa = each.get("billId").asString().equals(visaBill.toString());
            assertThat(each.get("debtPrompt").asBoolean()).isEqualTo(visa);
            assertThat(each.get("debtId").isNull()).isEqualTo(!visa);
            if (visa) {
                assertThat(each.get("debtId").asString()).isEqualTo(debt.toString());
                assertThat(each.get("debtName").asString()).isEqualTo("Visa");
            }
        }
    }

    @Test
    void recording_the_debt_payment_with_an_attach_does_what_the_check_ins_prompt_does() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID billA = bill(household.owner(), "Visa A", "118.00");
        UUID billB = bill(household.owner(), "Visa B", "118.00");
        UUID debtA = createDebt(household.owner(), "Visa A", "6180.00", "22.900", "118.00", billA);
        UUID debtB = createDebt(household.owner(), "Visa B", "6180.00", "22.900", "118.00", billB);
        UUID spentA = charge(household.owner(), checking, today(), "-118.00", "Visa A");
        // The check-in's own calls: the bill paid, then a payment linked to its occurrence.
        household
                .owner()
                .put(
                        "/api/bills/" + billB + "/occurrences/" + due(),
                        "{\"status\":\"PAID\",\"actualAmount\":\"118.00\"}");
        UUID occurrenceB =
                jdbc.queryForObject(
                        "SELECT id FROM bill_occurrences WHERE bill_id = ?", UUID.class, billB);
        ApiResponse direct =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debtB + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"118.00\",\"billOccurrenceId\":\"%s\"}"
                                        .formatted(today(), occurrenceB));
        assertThat(direct.status()).as(direct.body()).isEqualTo(201);
        BigDecimal accountBefore = accountBalance(household.owner(), checking);
        long rows = count("transactions");

        ApiResponse attached =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + spentA + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(billA, due()));

        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(attached.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(household.owner().get("/api/debts/" + debtA).stringField("balance"))
                .isEqualTo(household.owner().get("/api/debts/" + debtB).stringField("balance"));
        JsonNode paymentsA =
                JSON.readTree(household.owner().get("/api/debts/" + debtA + "/payments").body());
        JsonNode paymentsB =
                JSON.readTree(household.owner().get("/api/debts/" + debtB + "/payments").body());
        assertThat(paymentsA.get("content")).hasSize(1);
        assertThat(paymentsA.at("/content/0/amount").asString())
                .isEqualTo(paymentsB.at("/content/0/amount").asString());
        assertThat(paymentsA.at("/content/0/transactionId").isNull()).isTrue();
        // No money path of its own: no transaction written, the account balance unmoved.
        assertThat(count("transactions")).isEqualTo(rows);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(accountBefore);
    }

    @Test
    void asking_for_a_debt_payment_on_a_bill_that_pays_no_debt_is_refused_and_attaches_nothing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + spent + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(gym, due()));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
        assertThat(count("debt_payments")).isZero();
    }

    // ------------------------------------------------------------------------------ ledger chips

    @Test
    void the_ledger_row_names_the_bill_for_a_hand_attach_and_an_automatic_match() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID pool = bill(household.owner(), "Pool", "9.00");
        UUID byHand = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        attachBill(household.owner(), byHand, gym, due(), false);
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Pool Co");
        rule(pool, "Pool Co", checking);
        UUID byRule = charge(household.owner(), checking, today(), "-9.00", "Pool Co");

        JsonNode hand = JSON.readTree(household.owner().get("/api/transactions/" + byHand).body());
        JsonNode auto = JSON.readTree(household.owner().get("/api/transactions/" + byRule).body());

        assertThat(hand.at("/bill/billId").asString()).isEqualTo(gym.toString());
        assertThat(hand.at("/bill/name").asString()).isEqualTo("Gym");
        assertThat(hand.at("/bill/dueDate").asString()).isEqualTo(due().toString());
        assertThat(auto.at("/bill/billId").asString()).isEqualTo(pool.toString());
        assertThat(hand.get("income").isNull()).isTrue();
    }

    @Test
    void the_ledger_row_names_the_paycheck_a_deposit_counts_as() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        UUID deposit = charge(household.owner(), checking, month().atDay(1), "2000.00", "Employer");
        UUID other = charge(household.owner(), checking, month().atDay(2), "5.00", "Employer");
        attachPaycheck(household.owner(), deposit, salary, month().atDay(1));

        JsonNode row = JSON.readTree(household.owner().get("/api/transactions/" + deposit).body());
        JsonNode plain = JSON.readTree(household.owner().get("/api/transactions/" + other).body());

        assertThat(row.at("/income/incomeSourceId").asString()).isEqualTo(salary.toString());
        assertThat(row.at("/income/name").asString()).isEqualTo("Salary");
        assertThat(row.at("/income/payDate").asString()).isEqualTo(month().atDay(1).toString());
        assertThat(row.get("bill").isNull()).isTrue();
        assertThat(plain.get("income").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ the bill's own picker

    @Test
    void the_pick_list_is_unowned_money_out_within_two_weeks_nearest_first() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID dollars = account(household.owner(), "Dollars", "USD");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID pool = bill(household.owner(), "Pool", "7.00");
        UUID near = charge(household.owner(), checking, due().plusDays(1), "-42.00", "Gym Co");
        UUID early = charge(household.owner(), checking, due().minusDays(5), "-40.00", "Gym Co");
        UUID edge = charge(household.owner(), savings, due().plusDays(14), "-3.00", "Gym Co");
        charge(household.owner(), checking, due().plusDays(15), "-42.00", "Too late");
        charge(household.owner(), checking, due().minusDays(15), "-42.00", "Too early");
        charge(household.owner(), checking, due(), "42.00", "A refund");
        charge(household.owner(), dollars, due(), "-42.00", "Abroad");
        UUID owned = charge(household.owner(), checking, due(), "-7.00", "Pool Co");
        attachBill(household.owner(), owned, pool, due(), false);
        household
                .owner()
                .post(
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"10.00\"}"
                                .formatted(checking, savings, due()));

        JsonNode picks = picks(household.owner(), gym, due(), null);

        assertThat(picks.get("currency").asString()).isEqualTo("GBP");
        assertThat(picks.get("truncated").asBoolean()).isFalse();
        assertThat(picks.get("transactions")).hasSize(3);
        assertThat(picks.at("/transactions/0/id").asString()).isEqualTo(near.toString());
        assertThat(picks.at("/transactions/0/daysFromDue").asInt()).isEqualTo(1);
        assertThat(picks.at("/transactions/0/amount").asString()).isEqualTo("-42.0000");
        assertThat(picks.at("/transactions/0/accountName").asString()).isEqualTo("Checking");
        assertThat(picks.at("/transactions/0/payeeName").asString()).isEqualTo("Gym Co");
        assertThat(picks.at("/transactions/1/id").asString()).isEqualTo(early.toString());
        assertThat(picks.at("/transactions/1/daysFromDue").asInt()).isEqualTo(-5);
        assertThat(picks.at("/transactions/2/id").asString()).isEqualTo(edge.toString());

        JsonNode narrowed = picks(household.owner(), gym, due(), checking);
        assertThat(narrowed.get("transactions")).hasSize(2);
    }

    @Test
    void the_pick_list_is_cut_at_fifty_and_says_so() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        for (int each = 0; each < 52; each++) {
            charge(
                    household.owner(),
                    checking,
                    due().minusDays(each % 10),
                    "-1.00",
                    "Shop " + each);
        }

        JsonNode picks = picks(household.owner(), gym, due(), null);

        assertThat(picks.get("truncated").asBoolean()).isTrue();
        assertThat(picks.get("transactions")).hasSize(50);
        assertThat(picks.at("/transactions/0/daysFromDue").asInt()).isZero();
    }

    @Test
    void the_pick_list_is_for_members_only_and_never_reaches_another_household() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, due(), "-42.00", "Gym Co");
        UUID theirs = seedTheirs();
        UUID theirAccount =
                jdbc.queryForObject(
                        "SELECT account_id FROM transactions WHERE id = ?", UUID.class, theirs);
        String path = "/api/bills/" + gym + "/occurrences/" + due() + "/transaction-candidates";
        // A real bill in the other household, so the 404 is the household check, not a missing id.
        UUID theirBill = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                        + " day_of_month) SELECT ?, household_id, 'Their gym', 42, 'MONTHLY', 15"
                        + " FROM transactions WHERE id = ?",
                theirBill,
                theirs);

        assertThat(household.viewer().get(path).status()).isEqualTo(200);
        assertThat(anonymous().get(path).status()).isEqualTo(401);
        assertThat(household.owner().get(path + "?accountId=" + theirAccount).status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get(
                                        "/api/bills/"
                                                + theirBill
                                                + "/occurrences/"
                                                + due()
                                                + "/transaction-candidates")
                                .status())
                .as("another household's real bill")
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get(
                                        "/api/bills/"
                                                + UUID.randomUUID()
                                                + "/occurrences/"
                                                + due()
                                                + "/transaction-candidates")
                                .status())
                .isEqualTo(404);
        assertThat(household.owner().get(path).body())
                .as("their row is never listed")
                .doesNotContain(theirs.toString());
        assertThat(mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel").get(path).status()).isEqualTo(200);
    }

    // ------------------------------------- the row that looks like the payment (#115, Mark paid)

    @Test
    void the_pick_list_suggests_the_nearest_row_named_like_the_bill_and_never_on_amount_alone() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID stranger = charge(household.owner(), checking, due(), "-42.00", "Somebody");
        UUID farther = charge(household.owner(), checking, due().plusDays(6), "-42.00", "Gym Co");
        UUID nearer = charge(household.owner(), checking, due().minusDays(2), "-39.00", "GYM CO");

        JsonNode rows = picks(household.owner(), gym, due(), null).get("transactions");

        assertThat(rows).hasSize(3);
        assertThat(suggestedIn(rows)).isEqualTo(nearer.toString());
        assertThat(rowOf(rows, nearer).get("suggestedBy").asString()).isEqualTo("NAME_MATCH");
        // The same amount, another payee: no reason at all.
        assertThat(rowOf(rows, stranger).get("suggestedBy").isNull()).isTrue();
        assertThat(rowOf(rows, farther).get("suggestedBy").isNull()).isTrue();
    }

    @Test
    void a_charge_rule_row_whose_amount_fits_is_suggested_over_a_nearer_name_match() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID ruled = charge(household.owner(), checking, due().plusDays(5), "-42.00", "ACME FIT");
        UUID misfit = charge(household.owner(), checking, due(), "-40.00", "ACME FIT");
        charge(household.owner(), checking, due().plusDays(1), "-42.00", "Gym Co");
        // Written after the charges, so no auto-attach has claimed one of them.
        rule(gym, "ACME FIT", checking);

        JsonNode rows = picks(household.owner(), gym, due(), null).get("transactions");

        assertThat(suggestedIn(rows)).isEqualTo(ruled.toString());
        assertThat(rowOf(rows, ruled).get("suggestedBy").asString()).isEqualTo("RULE_MATCH");
        assertThat(rowOf(rows, misfit).get("suggestedBy").isNull()).isTrue();
    }

    @Test
    void a_payee_named_like_two_bills_suggests_neither() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        bill(household.owner(), "The Gym", "42.00");
        charge(household.owner(), checking, due(), "-42.00", "Gym");

        JsonNode rows = picks(household.owner(), gym, due(), null).get("transactions");

        assertThat(rows).hasSize(1);
        assertThat(suggestedIn(rows)).isNull();
    }

    @Test
    void two_active_bills_named_like_the_payee_suggest_neither_on_the_form_or_either_picker() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        // Bill names are unique in a household, so "the same name" is two names a payee matches.
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID other = bill(household.owner(), "The Gym", "30.00");
        UUID spent = charge(household.owner(), checking, due(), "-42.00", "Gym");

        assertThat(suggestedIn(picks(household.owner(), gym, due(), null).get("transactions")))
                .isNull();
        assertThat(suggestedIn(picks(household.owner(), other, due(), null).get("transactions")))
                .isNull();
        for (JsonNode each : candidates(household.owner(), spent).get("bills")) {
            assertThat(each.get("suggestedBy").isNull()).isTrue();
        }
    }

    @Test
    void a_bill_that_has_ended_does_not_share_its_name_with_the_new_one() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        // Bill names are unique in a household, so the new one is named "The Gym": the payee
        // "Gym" is named like both, and only the ended one's end date keeps this a suggestion.
        endedBill(household.owner(), "Gym", "35.00");
        UUID gym = bill(household.owner(), "The Gym", "42.00");
        UUID spent = charge(household.owner(), checking, due(), "-42.00", "Gym");

        JsonNode rows = picks(household.owner(), gym, due(), null).get("transactions");
        assertThat(suggestedIn(rows)).isEqualTo(spent.toString());
        assertThat(rowOf(rows, spent).get("suggestedBy").asString()).isEqualTo("NAME_MATCH");

        JsonNode first = candidates(household.owner(), spent).at("/bills/0");
        assertThat(first.get("billId").asString()).isEqualTo(gym.toString());
        assertThat(first.get("suggestedBy").asString()).isEqualTo("NAME_MATCH");
    }

    @Test
    void marking_paid_with_the_suggested_row_links_it_and_moves_no_more_money() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, due().minusDays(1), "-42.00", "Gym Co");
        BigDecimal before = accountBalance(household.owner(), checking);
        long rowsBefore = count("transactions");
        String suggested =
                suggestedIn(picks(household.owner(), gym, due(), null).get("transactions"));

        ApiResponse paid =
                household
                        .owner()
                        .put(
                                "/api/bills/" + gym + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"transactionId\":\"%s\",\"requireTransaction\":true}"
                                        .formatted(suggested));

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        JsonNode settled = occurrence(household.owner(), gym, due());
        assertThat(settled.get("status").asString()).isEqualTo("PAID");
        assertThat(settled.get("transactionId").asString()).isEqualTo(suggested);
        assertThat(settled.get("paidDate").asString())
                .as("the date the money left, not the tap's")
                .isEqualTo(due().minusDays(1).toString());
        assertThat(count("transactions")).isEqualTo(rowsBefore);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(before);
        // Linked, so it is no longer offered for the next one.
        assertThat(picks(household.owner(), gym, due(), null).get("transactions")).isEmpty();
    }

    @Test
    void the_deposit_list_is_unowned_money_in_near_the_pay_date_with_the_named_one_suggested() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID dollars = account(household.owner(), "Travel", "USD");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDate = month().atDay(1);
        UUID other = charge(household.owner(), checking, payDate, "2000.00", "Somebody");
        UUID named = charge(household.owner(), checking, payDate.plusDays(2), "1990.00", "Salary");
        UUID spending = charge(household.owner(), checking, payDate, "-2000.00", "Salary");
        UUID foreign = charge(household.owner(), dollars, payDate, "2000.00", "Salary");
        UUID tooFar =
                charge(household.owner(), checking, payDate.plusDays(15), "2000.00", "Salary");

        JsonNode found = deposits(household.owner(), salary, payDate, null);
        JsonNode rows = found.get("transactions");

        assertThat(found.get("currency").asString()).isEqualTo("GBP");
        assertThat(found.get("debtPrompt").asBoolean()).isFalse();
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).get("id").asString()).isEqualTo(other.toString());
        assertThat(suggestedIn(rows)).isEqualTo(named.toString());
        assertThat(rowOf(rows, named).get("suggestedBy").asString()).isEqualTo("NAME_MATCH");
        assertThat(found.toString())
                .doesNotContain(spending.toString())
                .doesNotContain(foreign.toString())
                .doesNotContain(tooFar.toString());
        assertThat(deposits(household.owner(), salary, payDate, dollars).get("transactions"))
                .isEmpty();
    }

    @Test
    void receiving_with_the_suggested_deposit_links_it_and_moves_no_more_money() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDate = month().atDay(1);
        charge(household.owner(), checking, payDate, "2000.00", "Salary");
        BigDecimal before = accountBalance(household.owner(), checking);
        long rowsBefore = count("transactions");
        String suggested =
                suggestedIn(deposits(household.owner(), salary, payDate, null).get("transactions"));

        ApiResponse received =
                household
                        .owner()
                        .put(
                                "/api/income/" + salary + "/paychecks/" + payDate,
                                "{\"transactionId\":\"%s\",\"requireDeposit\":true}"
                                        .formatted(suggested));

        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(paycheck(household.owner(), payDate).get("received").asBoolean()).isTrue();
        assertThat(count("transactions")).isEqualTo(rowsBefore);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo(before);
        assertThat(deposits(household.owner(), salary, payDate, null).get("transactions"))
                .as("a deposit the paycheck owns is not offered again")
                .isEmpty();
    }

    @Test
    void the_deposit_list_is_for_members_only_and_never_reaches_another_household() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        LocalDate payDate = month().atDay(1);
        UUID theirs = seedTheirs();
        jdbc.update(
                "UPDATE transactions SET amount = 2000.00, date = ? WHERE id = ?", payDate, theirs);
        UUID theirAccount =
                jdbc.queryForObject(
                        "SELECT account_id FROM transactions WHERE id = ?", UUID.class, theirs);
        String path = "/api/income/" + salary + "/paychecks/" + payDate + "/deposit-candidates";
        UUID theirSource = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                        + " day_of_month) SELECT ?, household_id, 'Their salary', 2000,"
                        + " 'MONTHLY', 1 FROM transactions WHERE id = ?",
                theirSource,
                theirs);

        assertThat(household.viewer().get(path).status()).isEqualTo(200);
        assertThat(anonymous().get(path).status()).isEqualTo(401);
        assertThat(household.owner().get(path + "?accountId=" + theirAccount).status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get(
                                        "/api/income/"
                                                + UUID.randomUUID()
                                                + "/paychecks/"
                                                + payDate
                                                + "/deposit-candidates")
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .get(
                                        "/api/income/"
                                                + salary
                                                + "/paychecks/1899-06-01/deposit-candidates")
                                .status())
                .isEqualTo(400);
        assertThat(
                        household
                                .owner()
                                .get(
                                        "/api/income/"
                                                + theirSource
                                                + "/paychecks/"
                                                + payDate
                                                + "/deposit-candidates")
                                .status())
                .as("their real source is as unknown as a made-up one")
                .isEqualTo(404);
        assertThat(household.owner().get(path).body())
                .as("their row is never listed")
                .doesNotContain(theirs.toString());
        assertThat(mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel").get(path).status()).isEqualTo(200);
    }

    // ------------------------------------------------------------------------ audit follow-ups

    @Test
    void a_new_transaction_filed_in_an_envelope_is_not_claimed_by_a_charge_rule_first() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        ApiResponse envelope =
                household
                        .owner()
                        .post(
                                "/api/envelopes",
                                "{\"name\":\"Fun\",\"period\":\"%s\",\"amount\":\"100.00\"}"
                                        .formatted(month()));

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                ("{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-42.00\","
                                                + "\"payeeName\":\"Gym Co\",\"envelopeId\":\"%s\"}")
                                        .formatted(checking, today(), envelope.stringField("id")));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(count("envelope_entries")).isEqualTo(1);
        assertThat(occurrence(household.owner(), gym, due()).get("status").asString())
                .isEqualTo("DUE");
    }

    @Test
    void detaching_takes_back_the_debt_payment_the_attach_recorded_and_it_can_be_redone() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID visaBill = bill(household.owner(), "Visa", "118.00");
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", visaBill);
        UUID spent = charge(household.owner(), checking, today(), "-118.00", "Visa");
        String original = household.owner().get("/api/debts/" + debt).stringField("balance");
        String body =
                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                        .formatted(visaBill, due());
        String path = "/api/transactions/" + spent + "/plan-link";

        assertThat(household.owner().post(path, body).status()).isEqualTo(200);
        String paid = household.owner().get("/api/debts/" + debt).stringField("balance");
        assertThat(household.owner().delete(path).status()).isEqualTo(204);
        String after = household.owner().get("/api/debts/" + debt).stringField("balance");
        ApiResponse again = household.owner().post(path, body);

        assertThat(paid).isNotEqualTo(original);
        assertThat(after).isEqualTo(original);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo(paid);
    }

    @Test
    void a_failure_in_the_automatic_match_never_fails_the_create_or_the_import() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        charge(household.owner(), checking, today().minusMonths(3), "-10.00", "Gym Co");
        rule(gym, "Gym Co", checking);
        jdbc.execute(
                "CREATE OR REPLACE FUNCTION plan_link_it_boom() RETURNS trigger AS $$ BEGIN"
                        + " RAISE EXCEPTION 'boom'; END $$ LANGUAGE plpgsql");
        jdbc.execute(
                "CREATE TRIGGER plan_link_it_boom BEFORE INSERT OR UPDATE ON bill_occurrences"
                        + " FOR EACH ROW EXECUTE FUNCTION plan_link_it_boom()");
        try {
            String file =
                    "Date,Payee,Reference,Amount\n"
                            + "%s,Gym Co,ref-1,-42.00\n"
                                    .formatted(
                                            java.time.format.DateTimeFormatter.ofPattern(
                                                            "dd/MM/uuuu")
                                                    .format(today()));
            ApiResponse committed =
                    previewThenCommit(household.owner(), checking, "CSV", utf8(file), CSV_OPTIONS);

            UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
            assertThat(household.owner().get("/api/transactions/" + spent).status()).isEqualTo(200);
            assertThat(committed.status()).as(committed.body()).isEqualTo(201);
            assertThat(count("bill_occurrences")).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER plan_link_it_boom ON bill_occurrences");
            jdbc.execute("DROP FUNCTION plan_link_it_boom()");
        }
    }

    @Test
    void a_date_nobody_lives_in_is_a_400_for_attach_and_the_picker() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID spent = charge(household.owner(), checking, today(), "-42.00", "Gym Co");

        ApiResponse attach =
                attachBill(household.owner(), spent, gym, LocalDate.parse("1899-06-15"), false);
        ApiResponse picker =
                household
                        .owner()
                        .get(
                                "/api/bills/"
                                        + gym
                                        + "/occurrences/1899-06-15/transaction-candidates");

        assertThat(attach.status()).as(attach.body()).isEqualTo(400);
        assertThat(picker.status()).as(picker.body()).isEqualTo(400);
    }

    @Test
    void the_paycheck_put_will_not_take_a_deposit_something_already_owns_but_keeps_its_own() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID salary = salary(household.owner(), "2000.00", checking);
        UUID gym = bill(household.owner(), "Gym", "42.00");
        UUID owned = charge(household.owner(), checking, month().atDay(1), "2000.00", "Employer");
        UUID ownedByBill = charge(household.owner(), checking, today(), "-42.00", "Gym Co");
        attachBill(household.owner(), ownedByBill, gym, due(), false);
        // A deposit that is a bill's by link (forced: a bill is money out, so the row is
        // sign-flipped).
        jdbc.update("UPDATE transactions SET amount = 2000.00 WHERE id = ?", ownedByBill);
        String put = "/api/income/" + salary + "/paychecks/" + month().atDay(1);

        ApiResponse refused =
                household.owner().put(put, "{\"transactionId\":\"%s\"}".formatted(ownedByBill));
        ApiResponse first =
                household.owner().put(put, "{\"transactionId\":\"%s\"}".formatted(owned));
        ApiResponse restated =
                household.owner().put(put, "{\"transactionId\":\"%s\"}".formatted(owned));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("transaction-already-planned");
        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(restated.status()).as(restated.body()).isEqualTo(200);
    }

    @Test
    void detaching_removes_only_the_payment_the_attach_itself_logged() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID billA = bill(household.owner(), "Visa A", "118.00");
        UUID billB = bill(household.owner(), "Visa B", "118.00");
        UUID billC = bill(household.owner(), "Visa C", "118.00");
        UUID debtA = createDebt(household.owner(), "Visa A", "6180.00", "22.900", "118.00", billA);
        UUID debtB = createDebt(household.owner(), "Visa B", "6180.00", "22.900", "118.00", billB);
        UUID debtC = createDebt(household.owner(), "Visa C", "6180.00", "22.900", "118.00", billC);
        UUID billD = bill(household.owner(), "Visa D", "118.00");
        UUID debtD = createDebt(household.owner(), "Visa D", "6180.00", "22.900", "118.00", billD);
        UUID spentD = charge(household.owner(), checking, today(), "-118.00", "Visa D");
        assertThat(attachBill(household.owner(), spentD, billD, due(), false).status())
                .isEqualTo(200);
        // Sent to the API against D's occurrence: decided to be the occurrence's own (#113).
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/debts/" + debtD + "/payments",
                                        "{\"paidDate\":\"%s\",\"amount\":\"118.00\",\"billOccurrenceId\":\"%s\"}"
                                                .formatted(
                                                        today(),
                                                        jdbc.queryForObject(
                                                                "SELECT id FROM bill_occurrences WHERE bill_id = ?",
                                                                UUID.class,
                                                                billD)))
                                .status())
                .isEqualTo(201);
        UUID spentA = charge(household.owner(), checking, today(), "-118.00", "Visa A");
        UUID spentB = charge(household.owner(), checking, today(), "-118.00", "Visa B");
        UUID spentC = charge(household.owner(), checking, today(), "-118.00", "Visa C");
        String withDebtPayment =
                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}";
        // B and C attach and log the attach's payment; A attaches without one.
        assertThat(attachBill(household.owner(), spentA, billA, due(), false).status())
                .isEqualTo(200);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/transactions/" + spentB + "/plan-link",
                                        withDebtPayment.formatted(billB, due()))
                                .status())
                .isEqualTo(200);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/transactions/" + spentC + "/plan-link",
                                        withDebtPayment.formatted(billC, due()))
                                .status())
                .isEqualTo(200);
        // A person logs a payment by hand on A's debt, as the payment sheet does.
        ApiResponse byHand =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debtA + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"118.00\"}".formatted(today()));
        assertThat(byHand.status()).as(byHand.body()).isEqualTo(201);
        // B's payment is made to look like one that records a transaction as well.
        UUID otherCharge = charge(household.owner(), checking, today(), "-5.00", "Other");
        jdbc.update(
                "UPDATE debt_payments SET transaction_id = ?, recorded_transaction = true"
                        + " WHERE debt_id = ?",
                otherCharge,
                debtB);
        String balanceA = household.owner().get("/api/debts/" + debtA).stringField("balance");
        String balanceC = household.owner().get("/api/debts/" + debtC).stringField("balance");
        String originalC = "6180.0000";

        assertThat(household.owner().delete("/api/transactions/" + spentA + "/plan-link").status())
                .isEqualTo(204);
        assertThat(household.owner().delete("/api/transactions/" + spentB + "/plan-link").status())
                .isEqualTo(204);
        assertThat(household.owner().delete("/api/transactions/" + spentC + "/plan-link").status())
                .isEqualTo(204);

        assertThat(household.owner().delete("/api/transactions/" + spentD + "/plan-link").status())
                .isEqualTo(204);
        assertThat(paymentCount(debtD)).isZero();

        // A's hand-logged payment survives, as does B's that records a transaction.
        assertThat(paymentCount(debtA)).isEqualTo(1);
        assertThat(household.owner().get("/api/debts/" + debtA).stringField("balance"))
                .isEqualTo(balanceA);
        assertThat(paymentCount(debtB)).isEqualTo(1);
        // C's was the attach's own: gone, and the balance is back to where the debt began.
        assertThat(paymentCount(debtC)).isZero();
        assertThat(household.owner().get("/api/debts/" + debtC).stringField("balance"))
                .isNotEqualTo(balanceC)
                .isEqualTo(originalC);
    }

    @Test
    void another_occurrences_attach_payment_survives_a_detach() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID visaBill = bill(household.owner(), "Visa", "118.00");
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", visaBill);
        LocalDate next = due().plusMonths(1);
        UUID thisMonth = charge(household.owner(), checking, today(), "-118.00", "Visa");
        UUID nextMonth = charge(household.owner(), checking, next, "-118.00", "Visa");
        String body = "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}";
        household
                .owner()
                .post(
                        "/api/transactions/" + thisMonth + "/plan-link",
                        body.formatted(visaBill, due()));
        household
                .owner()
                .post(
                        "/api/transactions/" + nextMonth + "/plan-link",
                        body.formatted(visaBill, next));
        assertThat(paymentCount(debt)).isEqualTo(2);

        household.owner().delete("/api/transactions/" + thisMonth + "/plan-link");

        assertThat(paymentCount(debt)).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT o.due_date FROM debt_payments p JOIN bill_occurrences o"
                                        + " ON o.id = p.bill_occurrence_id WHERE p.debt_id = ?",
                                LocalDate.class,
                                debt))
                .isEqualTo(next);
    }

    @Test
    void detaching_a_charge_that_filled_a_ticked_bill_takes_back_the_ticks_payment() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID visaBill = bill(household.owner(), "Visa", "118.00");
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", visaBill);
        String original = household.owner().get("/api/debts/" + debt).stringField("balance");
        assertThat(
                        household
                                .owner()
                                .put(
                                        "/api/bills/" + visaBill + "/occurrences/" + due(),
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(200);
        UUID occurrence =
                jdbc.queryForObject(
                        "SELECT id FROM bill_occurrences WHERE bill_id = ?", UUID.class, visaBill);
        // The payment a check-in's bare Mark paid logs: it answers the occurrence, names no charge.
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/debts/" + debt + "/payments",
                                        "{\"paidDate\":\"%s\",\"amount\":\"118.00\",\"billOccurrenceId\":\"%s\"}"
                                                .formatted(today(), occurrence))
                                .status())
                .isEqualTo(201);
        UUID spent = charge(household.owner(), checking, today(), "-118.00", "Visa");
        assertThat(attachBill(household.owner(), spent, visaBill, due(), false).status())
                .isEqualTo(200);

        assertThat(household.owner().delete("/api/transactions/" + spent + "/plan-link").status())
                .isEqualTo(204);

        assertThat(paymentCount(debt)).isZero();
        assertThat(household.owner().get("/api/debts/" + debt).stringField("balance"))
                .isEqualTo(original);
    }

    @Test
    void deleting_the_charge_a_payment_names_leaves_the_payment_and_unnames_it() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID visaBill = bill(household.owner(), "Visa", "118.00");
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", visaBill);
        UUID spent = charge(household.owner(), checking, today(), "-118.00", "Visa");
        household
                .owner()
                .post(
                        "/api/transactions/" + spent + "/plan-link",
                        "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                .formatted(visaBill, due()));

        assertThat(household.owner().delete("/api/transactions/" + spent).status()).isEqualTo(204);

        assertThat(paymentCount(debt)).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT plan_link_transaction_id FROM debt_payments"
                                        + " WHERE debt_id = ?",
                                UUID.class,
                                debt))
                .isNull();
    }

    // ------------------------------------------------------------------------------ helpers

    private ApiResponse attachBill(
            ApiClient client, UUID transaction, UUID bill, LocalDate dueDate, boolean remember) {
        return client.post(
                "/api/transactions/" + transaction + "/plan-link",
                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"rememberRule\":%s}"
                        .formatted(bill, dueDate, remember));
    }

    private ApiResponse attachPaycheck(
            ApiClient client, UUID transaction, UUID source, LocalDate payDate) {
        return client.post(
                "/api/transactions/" + transaction + "/plan-link",
                "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}".formatted(source, payDate));
    }

    private long paymentCount(UUID debt) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE debt_id = ?", Long.class, debt);
    }

    private JsonNode picks(ApiClient client, UUID bill, LocalDate due, UUID account) {
        ApiResponse response =
                client.get(
                        "/api/bills/"
                                + bill
                                + "/occurrences/"
                                + due
                                + "/transaction-candidates"
                                + (account == null ? "" : "?accountId=" + account));
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private JsonNode deposits(ApiClient client, UUID source, LocalDate payDate, UUID account) {
        ApiResponse response =
                client.get(
                        "/api/income/"
                                + source
                                + "/paychecks/"
                                + payDate
                                + "/deposit-candidates"
                                + (account == null ? "" : "?accountId=" + account));
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    /** The one row marked {@code suggestedBy}, or null when none is; fails on two. */
    private static String suggestedIn(JsonNode rows) {
        String found = null;
        for (JsonNode each : rows) {
            if (!each.get("suggestedBy").isNull()) {
                assertThat(found).as("at most one suggestion").isNull();
                found = each.get("id").asString();
            }
        }
        return found;
    }

    private static JsonNode rowOf(JsonNode rows, UUID id) {
        for (JsonNode each : rows) {
            if (id.toString().equals(each.get("id").asString())) {
                return each;
            }
        }
        throw new AssertionError("no row " + id + " in " + rows);
    }

    private JsonNode candidates(ApiClient client, UUID transaction) {
        ApiResponse response = client.get("/api/transactions/" + transaction + "/plan-candidates");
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
        ApiResponse summary = client.get("/api/periods/" + month() + "/summary");
        assertThat(summary.status()).as(summary.body()).isEqualTo(200);
        return new BigDecimal(summary.stringField("notInPlan"));
    }

    private UUID bill(ApiClient client, String name, String amount) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """
                                .formatted(name, amount));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /** A bill whose end date went by long ago: it reads as ended, though not retired. */
    private UUID endedBill(ApiClient client, String name, String amount) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s","endDate":"2000-03-31",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """
                                .formatted(name, amount));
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

    /** A second household with a transaction in it, which this household must never reach. */
    private UUID seedTheirs() {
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
                                            + " amount) VALUES (?, ?, ?, ?, -42.00)",
                                    transaction,
                                    household,
                                    account,
                                    today());
                        });
        return transaction;
    }
}
