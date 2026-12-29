package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
 * A card payment counts toward the month's planned extra (#172, docs/features/debt-plan.md, "A card
 * payment toward a planned extra"): from Pay a card, and from Needs you's question about a card
 * payment that landed any other way, and Stop counting this.
 *
 * <p>Every test asserts the planned extra's progress <b>and</b> the account balances: counting is a
 * planning figure, and the balances must be exactly what the card payment alone made them (rule
 * 13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CardExtraIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static String month() {
        return YearMonth.from(today()).toString();
    }

    private static final String BASE = "/api/debt-plan/planned-extras";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute(
                "CREATE UNIQUE INDEX IF NOT EXISTS uq_households_singleton ON households ((true))");
    }

    /** A card owing $2,000.00 in the debt plan, a checking account and a planned extra on it. */
    private record Card(Household home, UUID card, UUID checking, UUID debt, UUID extra) {}

    private Card cardInThePlan(String planned) {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID card = account(owner, "Visa", "CREDIT_CARD", "-2000.00");
        UUID checking = account(owner, "Checking", "CHECKING", "5000.00");
        ApiResponse added =
                owner.post(
                        "/api/accounts/" + card + "/debt",
                        "{\"minimumPayment\":\"50.00\",\"apr\":\"20.000\"}");
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        UUID debt = UUID.fromString(added.stringField("id"));
        UUID extra = planned(owner, debt, planned);
        return new Card(home, card, checking, debt, extra);
    }

    // ------------------------------------------------------------------------------ Pay a card

    @Test
    void pay_a_card_counts_toward_the_planned_extra_and_moves_only_what_the_payment_moves() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();

        ApiResponse paid =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"1400.00\""
                                .formatted(visa.extra()));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode counted = json(paid).get("payments").get(0).get("plannedExtra");
        assertThat(counted.get("plannedExtraId").asString()).isEqualTo(visa.extra().toString());
        assertThat(counted.get("month").asString()).isEqualTo(month());
        assertThat(counted.get("part").asString()).isEqualTo("1400.0000");

        JsonNode row = row(owner, visa.extra());
        assertThat(row.get("paid").asString()).isEqualTo("1400.0000");
        assertThat(row.get("remaining").asString()).isEqualTo("0.0000");
        assertThat(accountBalance(owner, visa.card()))
                .as("the payment alone moved the card")
                .isEqualByComparingTo("-600.00");
        assertThat(accountBalance(owner, visa.checking())).isEqualByComparingTo("3600.00");

        JsonNode plan = json(owner.get("/api/debt-plan"));
        JsonNode upcoming = plan.get("plannedExtras").get(0);
        assertThat(upcoming.get("paid").asString())
                .as("the plan reads the same progress")
                .isEqualTo("1400.0000");
        assertThat(upcoming.get("counted").asString())
                .as("nothing left of it to count again this month")
                .isEqualTo("0.0000");
        JsonNode payment = card(owner, visa.card()).get("payments").get(0);
        assertThat(payment.get("plannedExtra").get("part").asString()).isEqualTo("1400.0000");
        assertThat(bankQuestions(owner)).as("Pay a card said it: nothing to ask").isEmpty();
    }

    @Test
    void a_part_left_out_is_what_is_left_capped_at_the_payment() {
        Card visa = cardInThePlan("1000.00");
        ApiClient owner = visa.home().owner();

        ApiResponse paid =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\"".formatted(visa.extra()));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(json(paid).get("payments").get(0).get("plannedExtra").get("part").asString())
                .isEqualTo("1000.0000");
        assertThat(row(owner, visa.extra()).get("remaining").asString()).isEqualTo("0.0000");
    }

    @Test
    void a_part_above_the_payment_or_what_is_left_is_refused_and_nothing_is_paid() {
        Card visa = cardInThePlan("1000.00");
        ApiClient owner = visa.home().owner();

        ApiResponse aboveThePayment =
                payACard(
                        owner,
                        visa,
                        "500.00",
                        ",\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"600.00\""
                                .formatted(visa.extra()));
        ApiResponse aboveWhatIsLeft =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"1200.00\""
                                .formatted(visa.extra()));

        assertRefused(aboveThePayment, "part-exceeds-payment");
        assertRefused(aboveWhatIsLeft, "exceeds-planned-extra");
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL"))
                .as("all or nothing: the payment was not recorded either")
                .isZero();
        assertThat(count("card_payment_extras")).isZero();
        assertThat(accountBalance(owner, visa.card())).isEqualByComparingTo("-2000.00");
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
    }

    @Test
    void an_old_client_without_the_new_fields_pays_as_before_and_counts_nothing() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();

        ApiResponse paid = payACard(owner, visa, "1400.00", "");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode payment = json(paid).get("payments").get(0);
        assertThat(payment.get("plannedExtra").isNull()).isTrue();
        assertThat(payment.get("debtPaymentId").isNull()).isTrue();
        assertThat(count("card_payment_extras")).isZero();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
        assertThat(accountBalance(owner, visa.card())).isEqualByComparingTo("-600.00");
    }

    @Test
    void a_sheet_that_left_it_off_is_never_asked_about() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();

        ApiResponse paid = payACard(owner, visa, "1400.00", ",\"countExtra\":false");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(bankQuestions(owner)).isEmpty();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
    }

    @Test
    void contradicting_fields_are_a_400_naming_the_field() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();

        ApiResponse partAlone = payACard(owner, visa, "100.00", ",\"plannedExtraPart\":\"10.00\"");
        ApiResponse offButNamed =
                payACard(
                        owner,
                        visa,
                        "100.00",
                        ",\"countExtra\":false,\"plannedExtraId\":\"%s\"".formatted(visa.extra()));

        assertThat(partAlone.status()).as(partAlone.body()).isEqualTo(400);
        assertThat(partAlone.stringField("field")).isEqualTo("plannedExtraId");
        assertThat(offButNamed.status()).as(offButNamed.body()).isEqualTo(400);
        assertThat(offButNamed.stringField("field")).isEqualTo("countExtra");
    }

    @Test
    void another_households_planned_extra_is_a_404_and_nothing_is_paid() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID theirs = seedTheirPlannedExtra();

        ApiResponse paid =
                payACard(owner, visa, "100.00", ",\"plannedExtraId\":\"%s\"".formatted(theirs));

        assertThat(paid.status()).as(paid.body()).isEqualTo(404);
        assertThat(count("transactions WHERE transfer_group_id IS NOT NULL")).isZero();
    }

    @Test
    void another_debts_planned_extra_is_refused() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID loan = createDebt(owner, "Car loan", "8000.00", "6.000", "100.00", null);
        UUID loanExtra = planned(owner, loan, "300.00");

        ApiResponse paid =
                payACard(owner, visa, "300.00", ",\"plannedExtraId\":\"%s\"".formatted(loanExtra));

        assertRefused(paid, "other-debt");
    }

    @Test
    void a_viewer_cannot_count_a_card_payment() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        JsonNode ask = bankQuestions(owner).get(0);

        ApiResponse yes =
                visa.home()
                        .viewer()
                        .post("/api/card-payments/" + transfer + "/count-extra", answer(true, ask));
        ApiResponse stop =
                visa.home().viewer().delete("/api/card-payments/" + transfer + "/count-extra");

        assertThat(yes.status()).isEqualTo(403);
        assertThat(stop.status()).isEqualTo(403);
        assertThat(bankQuestions(visa.home().viewer())).as("a viewer sees the question").hasSize(1);
        assertThat(count("card_payment_extras")).isZero();
    }

    // ------------------------------------------------------------------------------ Needs you

    @Test
    void a_paired_card_payment_is_asked_about_and_yes_counts_the_extra() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        BigDecimal cardBefore = accountBalance(owner, visa.card());
        BigDecimal checkingBefore = accountBalance(owner, visa.checking());

        JsonNode asks = bankQuestions(owner);
        assertThat(asks).hasSize(1);
        JsonNode ask = asks.get(0);
        assertThat(ask.get("transferGroupId").asString()).isEqualTo(transfer.toString());
        assertThat(ask.get("cardName").asString()).isEqualTo("Visa");
        assertThat(ask.get("amount").asString()).isEqualTo("1400.0000");
        assertThat(ask.get("countExtra").get("month").asString()).isEqualTo(month());
        assertThat(ask.get("countExtra").get("amount").asString())
                .as("the payment less the month's minimum")
                .isEqualTo("1350.0000");

        ApiResponse yes =
                owner.post("/api/card-payments/" + transfer + "/count-extra", answer(true, ask));

        assertThat(yes.status()).as(yes.body()).isEqualTo(204);
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("1350.0000");
        assertThat(accountBalance(owner, visa.card())).isEqualByComparingTo(cardBefore);
        assertThat(accountBalance(owner, visa.checking())).isEqualByComparingTo(checkingBefore);
        assertThat(bankQuestions(owner)).as("answered, so asked no more").isEmpty();
    }

    @Test
    void stop_counting_puts_the_progress_back_and_moves_no_money() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        JsonNode ask = bankQuestions(owner).get(0);
        assertThat(
                        owner.post(
                                        "/api/card-payments/" + transfer + "/count-extra",
                                        answer(true, ask))
                                .status())
                .isEqualTo(204);
        BigDecimal cardBefore = accountBalance(owner, visa.card());

        ApiResponse stop = owner.delete("/api/card-payments/" + transfer + "/count-extra");

        assertThat(stop.status()).as(stop.body()).isEqualTo(204);
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
        assertThat(accountBalance(owner, visa.card())).isEqualByComparingTo(cardBefore);
        assertThat(card(owner, visa.card()).get("payments").get(0).get("plannedExtra").isNull())
                .isTrue();
        assertThat(bankQuestions(owner))
                .as("stopped counting is an answer: not asked again")
                .isEmpty();
        assertThat(owner.delete("/api/card-payments/" + transfer + "/count-extra").status())
                .as("nothing left to stop")
                .isEqualTo(409);
    }

    /**
     * #176 phase 2 follow-up: a payment counted with Pay a card's switch, not through the bank
     * question, stops counting as well.
     */
    @Test
    void stop_counting_a_payment_pay_a_card_counted_puts_the_progress_back() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        ApiResponse paid =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"1400.00\""
                                .formatted(visa.extra()));
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        String transfer = json(paid).get("payments").get(0).get("transferGroupId").asString();
        BigDecimal cardBefore = accountBalance(owner, visa.card());

        ApiResponse stop = owner.delete("/api/card-payments/" + transfer + "/count-extra");

        assertThat(stop.status()).as(stop.body()).isEqualTo(204);
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
        assertThat(accountBalance(owner, visa.card())).isEqualByComparingTo(cardBefore);
        assertThat(bankQuestions(owner)).as("stopped counting is an answer").isEmpty();
    }

    @Test
    void no_is_remembered_and_counts_nothing() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        JsonNode ask = bankQuestions(owner).get(0);

        ApiResponse no =
                owner.post("/api/card-payments/" + transfer + "/count-extra", answer(false, ask));

        assertThat(no.status()).as(no.body()).isEqualTo(204);
        assertThat(bankQuestions(owner)).isEmpty();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
    }

    @Test
    void the_whole_payment_is_extra_once_an_earlier_payment_met_the_minimum() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID first = handPair(owner, visa, "50.00");
        UUID second = handPair(owner, visa, "300.00");

        JsonNode asks = bankQuestions(owner);

        assertThat(asks).as("the first paid only the minimum: nothing to ask").hasSize(1);
        assertThat(asks.get(0).get("transferGroupId").asString()).isEqualTo(second.toString());
        assertThat(asks.get(0).get("countExtra").get("amount").asString()).isEqualTo("300.0000");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void an_offer_that_has_changed_or_gone_is_a_409_and_writes_nothing() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        JsonNode ask = bankQuestions(owner).get(0);
        String wrongAmount =
                "{\"count\":true,\"plannedExtraId\":\"%s\",\"amount\":\"1000.00\"}"
                        .formatted(visa.extra());

        ApiResponse changed =
                owner.post("/api/card-payments/" + transfer + "/count-extra", wrongAmount);
        assertThat(owner.delete(BASE + "/" + visa.extra()).status()).isEqualTo(204);
        ApiResponse gone =
                owner.post("/api/card-payments/" + transfer + "/count-extra", answer(true, ask));

        assertThat(changed.status()).as(changed.body()).isEqualTo(409);
        assertThat(changed.stringField("code")).isEqualTo("conflict");
        assertThat(gone.status()).as(gone.body()).isEqualTo(409);
        assertThat(count("card_payment_extras")).isZero();
    }

    @Test
    void a_card_payment_that_is_nobodys_is_a_404() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();

        ApiResponse yes =
                owner.post(
                        "/api/card-payments/" + UUID.randomUUID() + "/count-extra",
                        "{\"count\":true,\"plannedExtraId\":\"%s\",\"amount\":\"1.00\"}"
                                .formatted(visa.extra()));
        ApiResponse stop = owner.delete("/api/card-payments/" + UUID.randomUUID() + "/count-extra");
        ApiResponse invalid =
                owner.post("/api/card-payments/" + UUID.randomUUID() + "/count-extra", "{}");

        assertThat(yes.status()).isEqualTo(404);
        assertThat(stop.status()).isEqualTo(404);
        assertThat(invalid.status()).isEqualTo(400);
    }

    // ------------------------------------------------------------------------------ undo

    @Test
    void undoing_the_card_payment_removes_what_it_counted() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        ApiResponse paid =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\"".formatted(visa.extra()));
        String transfer = json(paid).get("payments").get(0).get("transferGroupId").asString();

        ApiResponse undone = owner.delete("/api/transfers/" + transfer);

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(count("card_payment_extras")).isZero();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
        assertThat(accountBalance(owner, visa.card())).isEqualByComparingTo("-2000.00");
        assertThat(accountBalance(owner, visa.checking())).isEqualByComparingTo("5000.00");
    }

    @Test
    void splitting_the_card_payment_removes_what_it_counted() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        JsonNode ask = bankQuestions(owner).get(0);
        assertThat(
                        owner.post(
                                        "/api/card-payments/" + transfer + "/count-extra",
                                        answer(true, ask))
                                .status())
                .isEqualTo(204);
        long version = owner.get("/api/transfers/" + transfer).numberField("version");

        ApiResponse split =
                owner.post(
                        "/api/transfers/" + transfer + "/split", "{\"version\":" + version + "}");

        assertThat(split.status()).as(split.body()).isEqualTo(200);
        assertThat(count("card_payment_extras")).isZero();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
    }

    @Test
    void a_counted_card_payment_keeps_its_amount_and_date() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        ApiResponse paid =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\"".formatted(visa.extra()));
        String transfer = json(paid).get("payments").get(0).get("transferGroupId").asString();
        long version = owner.get("/api/transfers/" + transfer).numberField("version");

        ApiResponse edited =
                owner.patch(
                        "/api/transfers/" + transfer,
                        "{\"amount\":\"100.00\",\"version\":" + version + "}");

        assertThat(edited.status()).as(edited.body()).isEqualTo(409);
        assertThat(edited.stringField("code")).isEqualTo("card-payment-has-effects");
    }

    // ------------------------------------------------------------------- a tracked debt

    @Test
    void a_tracked_debt_linked_to_the_card_counts_on_its_debt_payment() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID card = account(owner, "Store card", "CREDIT_CARD", "-900.00");
        UUID checking = account(owner, "Checking", "CHECKING", "5000.00");
        UUID debt = trackedDebt(owner, card, "900.00");
        UUID extra = planned(owner, debt, "400.00");

        ApiResponse paid =
                owner.post(
                        "/api/card-payments",
                        """
                        {"fromAccountId":"%s","date":"%s","cards":[{"accountId":"%s",
                         "amount":"450.00","plannedExtraId":"%s","plannedExtraPart":"400.00"}]}
                        """
                                .formatted(checking, today(), card, extra));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode payment = json(paid).get("payments").get(0);
        assertThat(payment.get("plannedExtra").get("part").asString()).isEqualTo("400.0000");
        JsonNode logged = json(owner.get("/api/debts/" + debt + "/payments")).get("content").get(0);
        assertThat(logged.get("plannedExtraId").asString()).isEqualTo(extra.toString());
        assertThat(logged.get("plannedExtraPart").asString()).isEqualTo("400.0000");
        assertThat(row(owner, extra).get("paid").asString()).isEqualTo("400.0000");
        assertThat(count("card_payment_extras")).as("the debt payment carries it").isZero();
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("-450.00");

        ApiResponse stop =
                owner.delete(
                        "/api/card-payments/"
                                + payment.get("transferGroupId").asString()
                                + "/count-extra");

        assertThat(stop.status()).as(stop.body()).isEqualTo(204);
        assertThat(row(owner, extra).get("paid").asString()).isEqualTo("0.0000");
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("-450.00");
        assertThat(bankQuestions(owner)).isEmpty();
    }

    @Test
    void a_tracked_debt_is_asked_about_and_yes_counts_on_its_debt_payment() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID card = account(owner, "Store card", "CREDIT_CARD", "-900.00");
        UUID checking = account(owner, "Checking", "CHECKING", "5000.00");
        UUID debt = trackedDebt(owner, card, "900.00");
        UUID extra = planned(owner, debt, "400.00");
        UUID transfer = handPair(owner, new Card(home, card, checking, debt, extra), "450.00");

        JsonNode ask = bankQuestions(owner).get(0);
        assertThat(ask.get("countExtra").get("amount").asString())
                .as("the payment less the debt's minimum")
                .isEqualTo("400.0000");
        ApiResponse yes =
                owner.post("/api/card-payments/" + transfer + "/count-extra", answer(true, ask));

        assertThat(yes.status()).as(yes.body()).isEqualTo(204);
        JsonNode logged = json(owner.get("/api/debts/" + debt + "/payments")).get("content").get(0);
        assertThat(logged.get("plannedExtraPart").asString()).isEqualTo("400.0000");
        assertThat(row(owner, extra).get("paid").asString()).isEqualTo("400.0000");
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("-450.00");
    }

    // --------------------------------------------------------------------- another household

    @Test
    void another_households_card_payments_are_404_and_never_listed_or_shown() {
        Card visa = cardInThePlan("1400.00");
        ApiClient us = visa.home().owner();
        UUID ours = handPair(us, visa, "100.00");
        Theirs theirs = seedTheirCardPayments();
        List<Map<String, Object>> before =
                jdbc.queryForList(
                        "SELECT transaction_id, planned_extra_id, part, updated_at"
                                + " FROM card_payment_extras ORDER BY transaction_id");
        String body =
                "{\"count\":true,\"plannedExtraId\":\"%s\",\"amount\":\"100.00\"}"
                        .formatted(theirs.extra());

        ApiResponse yesOnTheirUnanswered =
                us.post("/api/card-payments/" + theirs.unanswered() + "/count-extra", body);
        ApiResponse yesOnTheirCounted =
                us.post("/api/card-payments/" + theirs.counted() + "/count-extra", body);
        ApiResponse stopOnTheirCounted =
                us.delete("/api/card-payments/" + theirs.counted() + "/count-extra");
        ApiResponse stopOnTheirUnanswered =
                us.delete("/api/card-payments/" + theirs.unanswered() + "/count-extra");

        assertThat(yesOnTheirUnanswered.status()).isEqualTo(404);
        assertThat(yesOnTheirCounted.status()).isEqualTo(404);
        assertThat(stopOnTheirCounted.status()).isEqualTo(404);
        assertThat(stopOnTheirUnanswered.status()).isEqualTo(404);
        assertThat(
                        jdbc.queryForList(
                                "SELECT transaction_id, planned_extra_id, part, updated_at"
                                        + " FROM card_payment_extras ORDER BY transaction_id"))
                .as("not a row of theirs changed")
                .isEqualTo(before);
        JsonNode asks = bankQuestions(us);
        assertThat(asks).as("only our own payment is asked about").hasSize(1);
        assertThat(asks.get(0).get("transferGroupId").asString()).isEqualTo(ours.toString());
        for (JsonNode payment : card(us, visa.card()).get("payments")) {
            assertThat(payment.get("plannedExtra").isNull())
                    .as("their count never shows on our card's page")
                    .isTrue();
        }
        assertThat(us.get("/api/accounts/" + theirs.card() + "/card").status()).isEqualTo(404);
    }

    @Test
    void a_session_answer_needs_its_csrf_token() {
        Card visa = cardInThePlan("1400.00");
        UUID transfer = handPair(visa.home().owner(), visa, "1400.00");
        JsonNode ask = bankQuestions(visa.home().owner()).get(0);

        ApiResponse response =
                visa.home()
                        .owner()
                        .withoutCsrfToken()
                        .post("/api/card-payments/" + transfer + "/count-extra", answer(true, ask));

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(count("card_payment_extras")).isZero();
    }

    @Test
    void a_session_stop_counting_needs_its_csrf_token() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        ApiResponse paid =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\"".formatted(visa.extra()));
        String transfer = json(paid).get("payments").get(0).get("transferGroupId").asString();

        ApiResponse response =
                owner.withoutCsrfToken().delete("/api/card-payments/" + transfer + "/count-extra");

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("1400.0000");
    }

    // -------------------------------------------------------------------- the leg's backstop

    @Test
    void a_leg_whose_amount_falls_below_its_part_by_any_path_stops_counting_and_is_asked_again() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        assertThat(
                        owner.post(
                                        "/api/card-payments/" + transfer + "/count-extra",
                                        answer(true, bankQuestions(owner).get(0)))
                                .status())
                .isEqualTo(204);

        jdbc.update(
                "UPDATE transactions SET amount = CASE WHEN amount > 0 THEN 500 ELSE -500 END"
                        + " WHERE transfer_group_id = ?",
                transfer);

        assertThat(count("card_payment_extras"))
                .as("the count is gone, not turned into a No")
                .isZero();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
        assertThat(bankQuestions(owner)).as("nobody said No, so it is asked again").hasSize(1);
    }

    @Test
    void a_leg_moved_out_of_the_planned_extras_month_by_any_path_stops_counting() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        ApiResponse paid =
                payACard(
                        owner,
                        visa,
                        "1400.00",
                        ",\"plannedExtraId\":\"%s\"".formatted(visa.extra()));
        String transfer = json(paid).get("payments").get(0).get("transferGroupId").asString();

        jdbc.update(
                "UPDATE transactions SET date = ? WHERE transfer_group_id = ?::uuid",
                today().minusMonths(1),
                transfer);

        assertThat(count("card_payment_extras")).isZero();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
    }

    // ---------------------------------------------------------------- many payments, one ask

    @Test
    void a_real_question_shows_behind_more_than_fifty_payments_that_could_never_be_asked() {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID other = account(owner, "Store card", "CREDIT_CARD", "-9000.00");
        LocalDate older = today().getDayOfMonth() > 1 ? today().minusDays(1) : today();
        UUID real = handPair(owner, visa, "1400.00", older);
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, other);
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            for (int i = 0; i < 55; i++) {
                                insertPair(household, visa.checking(), other, "10.0000", today());
                            }
                        });

        JsonNode asks = bankQuestions(owner);

        assertThat(asks).hasSize(1);
        assertThat(asks.get(0).get("transferGroupId").asString()).isEqualTo(real.toString());
    }

    // -------------------------------------------------------------------------- concurrency

    @Test
    void two_yeses_toward_one_planned_extra_never_count_more_than_it() throws Exception {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        handPair(owner, visa, "1400.00");
        handPair(owner, visa, "1400.00");
        JsonNode asks = bankQuestions(owner);
        assertThat(asks).hasSize(2);

        List<ApiResponse> answers =
                behindTheCard(
                        visa,
                        () -> yes(owner, asks.get(0)),
                        () -> yes(visa.home().member(), asks.get(1)));

        assertThat(answers).extracting(ApiResponse::status).containsExactlyInAnyOrder(204, 409);
        assertThat(new BigDecimal(row(owner, visa.extra()).get("paid").asString()))
                .isLessThanOrEqualTo(new BigDecimal("1400"));
        assertThat(count("card_payment_extras WHERE planned_extra_id IS NOT NULL")).isEqualTo(1L);
    }

    @Test
    void a_yes_racing_an_undo_leaves_nothing_counted_and_the_money_back() throws Exception {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        UUID transfer = handPair(owner, visa, "1400.00");
        JsonNode ask = bankQuestions(owner).get(0);

        List<ApiResponse> answers =
                behindTheCard(
                        visa,
                        () -> yes(owner, ask),
                        () -> visa.home().member().delete("/api/transfers/" + transfer));

        assertThat(answers.get(1).status()).as(answers.get(1).body()).isEqualTo(204);
        assertThat(answers.get(0).status()).isIn(204, 404);
        assertThat(count("card_payment_extras")).isZero();
        assertThat(row(owner, visa.extra()).get("paid").asString()).isEqualTo("0.0000");
        assertThat(accountBalance(owner, visa.card())).isEqualByComparingTo("-2000.00");
        assertThat(accountBalance(owner, visa.checking())).isEqualByComparingTo("5000.00");
    }

    @Test
    void pay_a_card_counting_racing_a_yes_never_counts_more_than_the_planned_extra()
            throws Exception {
        Card visa = cardInThePlan("1400.00");
        ApiClient owner = visa.home().owner();
        handPair(owner, visa, "1400.00");
        JsonNode ask = bankQuestions(owner).get(0);

        List<ApiResponse> answers =
                behindTheCard(
                        visa,
                        () ->
                                payACard(
                                        owner,
                                        visa,
                                        "1400.00",
                                        ",\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"1400.00\""
                                                .formatted(visa.extra())),
                        () -> yes(visa.home().member(), ask));

        List<Integer> statuses = answers.stream().map(ApiResponse::status).toList();
        assertThat(statuses).isIn(List.of(201, 409), List.of(422, 204));
        assertThat(new BigDecimal(row(owner, visa.extra()).get("paid").asString()))
                .isLessThanOrEqualTo(new BigDecimal("1400"));
    }

    /**
     * Holds the card's row while both requests start, and lets go once both wait on it, so they run
     * one after the other in whatever order the database grants: the answers in the order given.
     */
    private List<ApiResponse> behindTheCard(
            Card card,
            java.util.concurrent.Callable<ApiResponse> first,
            java.util.concurrent.Callable<ApiResponse> second)
            throws Exception {
        List<ApiResponse> answers = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "accounts", card.card());
            Future<ApiResponse> one = pool.submit(first);
            Future<ApiResponse> two = pool.submit(second);
            awaitBackendsBlockedBy(gate, 2);
            gate.rollback();
            answers.add(one.get(60, TimeUnit.SECONDS));
            answers.add(two.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        return answers;
    }

    private static ApiResponse yes(ApiClient client, JsonNode ask) {
        return client.post(
                "/api/card-payments/" + ask.get("transferGroupId").asString() + "/count-extra",
                answer(true, ask));
    }

    /** Two legs of one transfer, written as a pairing would leave them: no settlement. */
    private UUID insertPair(UUID household, UUID from, UUID to, String amount, LocalDate on) {
        UUID group = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                        + " transfer_group_id) VALUES (?, ?, ?, ?, -?::numeric, ?)",
                UUID.randomUUID(),
                household,
                from,
                on,
                amount,
                group);
        jdbc.update(
                "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                        + " transfer_group_id) VALUES (?, ?, ?, ?, ?::numeric, ?)",
                UUID.randomUUID(),
                household,
                to,
                on,
                amount,
                group);
        return group;
    }

    /**
     * A second household's card in its plan, a planned extra on it this month, one card payment
     * counted toward it and one nobody answered, seeded with plain SQL.
     */
    private record Theirs(UUID card, UUID extra, UUID counted, UUID unanswered) {}

    private Theirs seedTheirCardPayments() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID checking = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        UUID debt = UUID.randomUUID();
        UUID extra = UUID.randomUUID();
        UUID[] groups = new UUID[2];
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
                                            + " opening_balance) VALUES (?, ?, 'Theirs', 'CHECKING',"
                                            + " 'GBP', 5000.0000)",
                                    checking,
                                    household);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Their card',"
                                            + " 'CREDIT_CARD', 'GBP', -2000.0000)",
                                    card,
                                    household);
                            jdbc.update(
                                    "INSERT INTO debts (id, household_id, name, kind, type,"
                                            + " currency, apr, minimum_payment, anchor_balance,"
                                            + " anchor_date, balance_source, account_id,"
                                            + " balance_from_account) VALUES (?, ?, 'Their card',"
                                            + " 'CREDIT_CARD', 'CREDIT_CARD', 'GBP', 20.000,"
                                            + " 50.0000, 2000.0000, ?, 'CONFIRMED', ?, true)",
                                    debt,
                                    household,
                                    today(),
                                    card);
                            jdbc.update(
                                    "INSERT INTO debt_planned_extras (id, household_id, debt_id,"
                                            + " month, amount) VALUES (?, ?, ?, ?, 1400.0000)",
                                    extra,
                                    household,
                                    debt,
                                    YearMonth.from(today()).atDay(1));
                            groups[0] = insertPair(household, checking, card, "400.0000", today());
                            groups[1] = insertPair(household, checking, card, "600.0000", today());
                            jdbc.update(
                                    "INSERT INTO card_payment_extras (id, household_id,"
                                            + " transaction_id, debt_id, planned_extra_id, part)"
                                            + " SELECT gen_random_uuid(), ?, t.id, ?, ?, 350.0000"
                                            + " FROM transactions t WHERE t.transfer_group_id = ?"
                                            + " AND t.amount > 0",
                                    household,
                                    debt,
                                    extra,
                                    groups[0]);
                        });
        return new Theirs(card, extra, groups[0], groups[1]);
    }

    // ------------------------------------------------------------------------------ helpers

    private UUID account(ApiClient client, String name, String type, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s"}
                        """
                                .formatted(name, type, opening));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private UUID trackedDebt(ApiClient client, UUID card, String balance) {
        ApiResponse response =
                client.post(
                        "/api/debts",
                        """
                        {"name":"Store card","kind":"CREDIT_CARD","balance":"%s","balanceDate":"%s",
                         "apr":"20.000","minimumPayment":"50.00","accountId":"%s"}
                        """
                                .formatted(balance, today().minusDays(20), card));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private UUID planned(ApiClient client, UUID debt, String amount) {
        ApiResponse created =
                client.post(
                        BASE,
                        "{\"month\":\"%s\",\"amount\":\"%s\",\"debtId\":\"%s\"}"
                                .formatted(month(), amount, debt));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static ApiResponse payACard(ApiClient client, Card card, String amount, String extra) {
        return client.post(
                "/api/card-payments",
                "{\"fromAccountId\":\"%s\",\"date\":\"%s\",\"cards\":[{\"accountId\":\"%s\",\"amount\":\"%s\"%s}]}"
                        .formatted(card.checking(), today(), card.card(), amount, extra));
    }

    /** Two typed rows, paired by hand into a card payment: one that Pay a card did not make. */
    private UUID handPair(ApiClient client, Card card, String amount) {
        return handPair(client, card, amount, today());
    }

    private UUID handPair(ApiClient client, Card card, String amount, LocalDate on) {
        UUID out = createTransaction(client, card.checking(), on.toString(), "-" + amount, null);
        UUID in = createTransaction(client, card.card(), on.toString(), amount, null);
        ApiResponse paired =
                client.post(
                        "/api/transactions/" + out + "/pair",
                        "{\"withTransactionId\":\"%s\",\"version\":0,\"withVersion\":0}"
                                .formatted(in));
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);
        return jdbc.queryForObject(
                "SELECT transfer_group_id FROM transactions WHERE id = ?", UUID.class, in);
    }

    private static String answer(boolean count, JsonNode ask) {
        return "{\"count\":%s,\"plannedExtraId\":\"%s\",\"amount\":\"%s\"}"
                .formatted(
                        count,
                        ask.get("countExtra").get("plannedExtraId").asString(),
                        ask.get("countExtra").get("amount").asString());
    }

    /** Needs you's card questions. */
    private static JsonNode bankQuestions(ApiClient client) {
        ApiResponse inbox = client.get("/api/bill-matches");
        assertThat(inbox.status()).as(inbox.body()).isEqualTo(200);
        return JSON.readTree(inbox.body()).get("cardExtras");
    }

    private JsonNode row(ApiClient client, UUID id) {
        for (JsonNode candidate : json(client.get(BASE)).get("content")) {
            if (candidate.get("id").asString().equals(id.toString())) {
                return candidate;
            }
        }
        throw new AssertionError("no planned extra " + id);
    }

    private static JsonNode card(ApiClient client, UUID card) {
        return json(client.get("/api/accounts/" + card + "/card"));
    }

    private static JsonNode json(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isLessThan(300);
        return JSON.readTree(response.body());
    }

    private static void assertRefused(ApiResponse response, String reason) {
        assertThat(response.status()).as(response.body()).isEqualTo(422);
        assertThat(response.stringField("code")).isEqualTo("planned-extra-link-invalid");
        assertThat(response.body()).contains("\"reason\":\"" + reason + "\"");
    }

    private long count(String tableAndFilter) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndFilter, Long.class);
    }

    /** A second household's planned extra, seeded with plain SQL. */
    private UUID seedTheirPlannedExtra() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID extra = UUID.randomUUID();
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
                                    "INSERT INTO debt_planned_extras (id, household_id, month,"
                                            + " amount) VALUES (?, ?, ?, 100.0000)",
                                    extra,
                                    household,
                                    YearMonth.from(today()).atDay(1));
                        });
        return extra;
    }
}
