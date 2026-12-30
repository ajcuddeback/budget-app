package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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
 * "Match to a bill or debt" and "Count the extra" (#170), over real HTTP.
 *
 * <p>Any money-out row the household has (typed, imported or synced) can be named as a debt
 * payment: the payment links the row and writes nothing, so the account never moves when it is
 * linked or unlinked, and only the debt does (CLAUDE.md rule 13, ADR-0045). A linked row is owned:
 * nothing else may claim it. A debt's bill paid by more than it was due, in a month with a planned
 * extra, asks once whether to count the extra toward it.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "BillMatchInbox#markPaid(UUID, UUID, UUID, LocalDate, Boolean)",
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, boolean, PlannedExtraPart)"
        },
        writers = {
            com.budgetowl.billmatch.service.BillMatchInbox.class,
            com.budgetowl.planlink.service.PlanLinkService.class
        })
class DebtLinkIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static final String THEIR_HOUSEHOLD = "Lovelace";

    /** A day this month, no later than today, that every month has. */
    private static LocalDate due() {
        return today().getDayOfMonth() <= 28 ? today() : today().withDayOfMonth(28);
    }

    private static String month() {
        return YearMonth.from(due()).toString();
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------ match a debt

    @Test
    void a_typed_row_becomes_the_debts_payment_and_no_second_row_is_written() {
        Home h = home(false);
        UUID row = charge(h, due(), "-400.00", "Acme Auto");
        BigDecimal account = balance(h);
        BigDecimal debt = debtBalance(h);
        long rows = count("transactions");

        ApiResponse linked = link(h.client(), h.loan(), row, "400.00", "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(linked.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(linked.body()).contains("\"recordedTransaction\":false");
        assertThat(linked.stringField("paidDate")).isEqualTo(due().toString());
        assertThat(count("transactions")).as("linked, never a second row").isEqualTo(rows);
        assertThat(balance(h)).as("the account moved when the row was typed").isEqualTo(account);
        BigDecimal principal = new BigDecimal(linked.stringField("principal"));
        assertThat(debtBalance(h)).isEqualByComparingTo(debt.subtract(principal));
        JsonNode chip = ledgerRow(h, row).get("debtPayment");
        assertThat(chip.get("debtId").asString()).isEqualTo(h.loan().toString());
        assertThat(chip.get("name").asString()).isEqualTo("Car loan");
        assertThat(chip.get("paymentId").asString()).isEqualTo(linked.stringField("id"));
        assertThat(chip.get("recordedTransaction").asBoolean()).isFalse();
    }

    @Test
    void the_payment_takes_the_rows_date_and_may_be_less_than_the_row_but_never_more() {
        Home h = home(false);
        UUID row = charge(h, due(), "-400.00", "Acme Auto");

        ApiResponse more = link(h.client(), h.loan(), row, "400.01", "");
        assertThat(more.status()).as(more.body()).isEqualTo(400);
        assertThat(more.body()).contains("more-than-the-row");

        ApiResponse less =
                h.client()
                        .post(
                                "/api/debts/" + h.loan() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"350.00\",\"transactionId\":\"%s\"}"
                                        .formatted(due().minusMonths(1), row));
        assertThat(less.status()).as(less.body()).isEqualTo(201);
        assertThat(less.stringField("paidDate")).isEqualTo(due().toString());
    }

    @Test
    void an_imported_row_and_a_synced_row_are_linked_the_same_way() {
        Home h = home(false);
        ApiResponse imported =
                previewThenCommit(
                        h.client(),
                        h.checking(),
                        "CSV",
                        utf8(
                                "Date,Payee,Reference,Amount\n%s,ACME AUTO,R1,-400.00\n"
                                        .formatted(slashed(due()))),
                        CSV_OPTIONS);
        assertThat(imported.status()).as(imported.body()).isIn(200, 201);
        UUID importedRow =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ? AND import_batch_id"
                                + " IS NOT NULL",
                        UUID.class,
                        h.checking());
        UUID synced = charge(h, due(), "-120.00", "ACME AUTO");
        jdbc.update("UPDATE transactions SET external_id = 'sfin1:test:1' WHERE id = ?", synced);
        BigDecimal account = balance(h);

        assertThat(link(h.client(), h.loan(), importedRow, "400.00", "").status()).isEqualTo(201);
        assertThat(link(h.client(), h.loan(), synced, "120.00", "").status()).isEqualTo(201);

        assertThat(balance(h)).isEqualTo(account);
        assertThat(count("debt_payments")).isEqualTo(2);
    }

    @Test
    void counting_toward_the_planned_extra_uses_the_parts_rules_and_deleting_keeps_the_row() {
        Home h = home(false);
        UUID extra = plannedExtra(h, "500.00");
        UUID row = charge(h, due(), "-400.00", "Acme Auto");
        BigDecimal account = balance(h);
        BigDecimal debt = debtBalance(h);

        ApiResponse linked =
                link(
                        h.client(),
                        h.loan(),
                        row,
                        "400.00",
                        ",\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"100.00\""
                                .formatted(extra));

        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(remaining(h, extra)).isEqualByComparingTo("400.00");

        ApiResponse removed =
                h.client()
                        .delete("/api/debts/" + h.loan() + "/payments/" + linked.stringField("id"));

        assertThat(removed.status()).as(removed.body()).isEqualTo(204);
        assertThat(rowsWithId(row)).as("undo removes only what the payment recorded").isEqualTo(1);
        assertThat(balance(h)).isEqualTo(account);
        assertThat(debtBalance(h)).isEqualByComparingTo(debt);
        assertThat(remaining(h, extra)).isEqualByComparingTo("500.00");
        assertThat(ledgerRow(h, row).get("debtPayment").isNull()).isTrue();
    }

    @Test
    void a_row_that_is_not_one_payments_money_is_refused_and_nothing_is_written() {
        Home h = home(false);
        UUID twice = charge(h, due(), "-50.00", "Acme Auto");
        assertThat(link(h.client(), h.loan(), twice, "50.00", "").status()).isEqualTo(201);
        UUID other = debt(h.client(), "Student loan", null);
        UUID moneyIn = charge(h, due(), "50.00", "Refund");
        UUID billed = charge(h, due(), "-50.00", "Gym");
        UUID gym = bill(h.client(), "Gym", "50.00");
        ApiResponse attached = attach(h.client(), billed, gym);
        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        ApiResponse split =
                h.client()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"%s","amount":"-50.00","payeeName":"Mixed",
                                 "splits":[{"amount":"-30.00","categoryId":null},
                                           {"amount":"-20.00","categoryId":null}]}
                                """
                                        .formatted(h.checking(), due()));
        assertThat(split.status()).as(split.body()).isEqualTo(201);
        UUID savings = createAccount(h.client(), "Savings", null);
        ApiResponse transfer =
                h.client()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"50.00\"}"
                                        .formatted(h.checking(), savings, due()));
        assertThat(transfer.status()).as(transfer.body()).isEqualTo(201);
        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ? AND transfer_group_id"
                                + " IS NOT NULL",
                        UUID.class,
                        h.checking());
        long payments = count("debt_payments");
        BigDecimal account = balance(h);

        assertRefused(link(h.client(), other, twice, "50.00", ""), 409, "conflict");
        ApiResponse wrongWay = link(h.client(), other, moneyIn, "50.00", "");
        assertRefused(wrongWay, 422, "plan-link-not-applicable");
        assertThat(wrongWay.body()).contains("WRONG_DIRECTION");
        assertRefused(link(h.client(), other, leg, "50.00", ""), 422, "plan-link-not-applicable");
        assertRefused(
                link(h.client(), other, billed, "50.00", ""), 409, "transaction-already-planned");
        assertRefused(
                link(h.client(), other, UUID.fromString(split.stringField("id")), "50.00", ""),
                409,
                "transaction-split");

        assertThat(count("debt_payments")).isEqualTo(payments);
        assertThat(balance(h)).isEqualTo(account);
    }

    @Test
    void a_linked_row_is_owned_so_nothing_else_may_claim_or_split_it() {
        Home h = home(false);
        UUID row = charge(h, due(), "-65.00", "VOLTA PIONEER");
        assertThat(link(h.client(), h.loan(), row, "65.00", "").status()).isEqualTo(201);
        UUID volta = bill(h.client(), "VOLTA", "65.00");
        long version = ledgerRow(h, row).get("version").asLong();

        assertRefused(attach(h.client(), row, volta), 409, "transaction-already-planned");
        ApiResponse matched =
                h.client()
                        .post(
                                "/api/bills/" + volta + "/statement-names",
                                "{\"matchText\":\"VOLTA PIONEER\",\"matchKind\":\"EXACT\","
                                        + "\"transactionId\":\"%s\"}".formatted(row));
        assertThat(matched.status()).as(matched.body()).isEqualTo(201);
        assertThat(matched.stringField("decided")).as("the matcher leaves it").isEqualTo("NONE");
        assertThat(occurrence(volta).get("status")).isEqualTo("DUE");
        ApiResponse split =
                h.client()
                        .patch(
                                "/api/transactions/" + row,
                                """
                                {"version":%d,"splits":[{"amount":"-40.00","categoryId":null},
                                                        {"amount":"-25.00","categoryId":null}]}
                                """
                                        .formatted(version));
        assertRefused(split, 409, "transaction-split");
        assertThat(split.body()).contains("debt-payment");
        ApiResponse investment =
                h.client()
                        .post(
                                "/api/assets",
                                "{\"name\":\"Robo\",\"kind\":\"INVESTMENT\",\"valuation\":\"MANUAL\","
                                        + "\"currency\":\"GBP\",\"value\":\"1000.00\",\"valueAsOf\":\""
                                        + due().minusDays(30)
                                        + "\"}");
        assertThat(investment.status()).as(investment.body()).isEqualTo(201);
        ApiResponse filed =
                h.client()
                        .put(
                                "/api/transactions/" + row + "/investment-move",
                                "{\"assetId\":\"" + investment.stringField("id") + "\"}");
        assertThat(filed.status()).as(filed.body()).isEqualTo(409);
        assertThat(count("investment_moves")).isZero();
        assertThat(count("debt_payments")).isEqualTo(1);
    }

    @Test
    void an_envelope_or_a_goal_refuses_a_row_a_debt_payment_names() {
        // Security review M1: the owned check holds both ways, so the row never counts twice.
        Home h = home(false);
        UUID row = charge(h, due(), "-65.00", "Acme Auto");
        assertThat(link(h.client(), h.loan(), row, "65.00", "").status()).isEqualTo(201);
        ApiResponse envelope =
                h.client()
                        .post(
                                "/api/envelopes",
                                "{\"name\":\"Car\",\"period\":\"%s\",\"amount\":\"100.00\"}"
                                        .formatted(month()));
        assertThat(envelope.status()).as(envelope.body()).isEqualTo(201);
        ApiResponse goal =
                h.client().post("/api/goals", "{\"name\":\"Fund\",\"targetAmount\":\"6000\"}");
        assertThat(goal.status()).as(goal.body()).isEqualTo(201);

        assertRefused(
                h.client()
                        .post(
                                "/api/envelopes/" + envelope.stringField("id") + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(row)),
                409,
                "transaction-already-planned");
        assertRefused(
                h.client()
                        .post(
                                "/api/goals/" + goal.stringField("id") + "/contributions",
                                "{\"amount\":\"65\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(due(), row)),
                409,
                "transaction-already-planned");
        assertThat(count("envelope_entries")).isZero();
        assertThat(count("goal_contributions")).isZero();
    }

    @Test
    void a_linked_row_keeps_its_amount_sign_and_month_until_the_payment_is_removed() {
        // Security review M2: the payment is that amount in that month.
        Home h = home(false);
        UUID row = charge(h, due(), "-500.00", "Acme Auto");
        ApiResponse linked = link(h.client(), h.loan(), row, "500.00", "");
        assertThat(linked.status()).isEqualTo(201);
        BigDecimal account = balance(h);

        assertRefused(edit(h, row, "\"amount\":\"-50.00\""), 409, "transaction-pays-a-debt");
        assertRefused(edit(h, row, "\"amount\":\"500.00\""), 409, "transaction-pays-a-debt");
        assertRefused(
                edit(h, row, "\"date\":\"%s\"".formatted(due().minusMonths(1))),
                409,
                "transaction-pays-a-debt");
        assertThat(balance(h)).isEqualTo(account);

        ApiResponse renamed = edit(h, row, "\"payeeName\":\"Ally\",\"note\":\"car\"");
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
        ApiResponse sameMonth = edit(h, row, "\"date\":\"%s\"".formatted(due().withDayOfMonth(1)));
        assertThat(sameMonth.status()).as(sameMonth.body()).isEqualTo(200);

        h.client().delete("/api/debts/" + h.loan() + "/payments/" + linked.stringField("id"));
        ApiResponse freed = edit(h, row, "\"amount\":\"-50.00\"");
        assertThat(freed.status()).as(freed.body()).isEqualTo(200);
    }

    @Test
    void a_linked_row_is_never_paired_into_a_transfer_and_linking_moves_its_version() {
        // Delta review: a leg's amount and date follow the transfer, which would reopen M2.
        Home h = home(false);
        UUID row = charge(h, due(), "-50.00", "Acme Auto");
        long before = ledgerRow(h, row).get("version").asLong();
        assertThat(link(h.client(), h.loan(), row, "50.00", "").status()).isEqualTo(201);
        long after = ledgerRow(h, row).get("version").asLong();
        assertThat(after).as("an edit read before the link is stale").isGreaterThan(before);
        ApiResponse stale =
                h.client()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"version\":%d,\"note\":\"x\"}".formatted(before));
        assertRefused(stale, 409, "stale-version");

        UUID savings = createAccount(h.client(), "Savings", null);
        UUID incoming = createTransaction(h.client(), savings, due().toString(), "50.00", null);
        ApiResponse paired =
                h.client()
                        .post(
                                "/api/transactions/" + row + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(
                                                incoming,
                                                after,
                                                ledgerRow(h, incoming).get("version").asLong()));

        assertRefused(paired, 409, "transaction-pays-a-debt");
        assertThat(ledgerRow(h, row).get("transferGroupId").isNull()).isTrue();
        assertThat(ledgerRow(h, incoming).get("transferGroupId").isNull()).isTrue();
    }

    @Test
    void a_correction_is_checked_against_the_row_after_both_changes() {
        // Security review L1: a bigger amount, or the payment moved to a smaller row, is refused.
        Home h = home(false);
        UUID big = charge(h, due(), "-400.00", "Acme Auto");
        UUID small = charge(h, due(), "-100.00", "Acme Auto");
        ApiResponse linked = link(h.client(), h.loan(), big, "300.00", "");
        assertThat(linked.status()).isEqualTo(201);
        String payment = "/api/debts/" + h.loan() + "/payments/" + linked.stringField("id");
        long version = linked.numberField("version");

        ApiResponse bumped =
                h.client()
                        .patch(
                                payment,
                                "{\"version\":%d,\"amount\":\"400.01\"}".formatted(version));
        assertThat(bumped.status()).as(bumped.body()).isEqualTo(400);
        assertThat(bumped.body()).contains("more-than-the-row");
        ApiResponse moved =
                h.client()
                        .patch(
                                payment,
                                "{\"version\":%d,\"transactionId\":\"%s\"}"
                                        .formatted(version, small));
        assertThat(moved.status()).as(moved.body()).isEqualTo(400);
        assertThat(moved.body()).contains("more-than-the-row");

        ApiResponse fits =
                h.client()
                        .patch(
                                payment,
                                "{\"version\":%d,\"amount\":\"100.00\",\"transactionId\":\"%s\"}"
                                        .formatted(version, small));
        assertThat(fits.status()).as(fits.body()).isEqualTo(200);
        assertThat(fits.stringField("transactionId")).isEqualTo(small.toString());
    }

    @Test
    void a_viewer_may_not_link_and_another_households_row_or_debt_is_not_found() {
        Home h = home(false);
        UUID row = charge(h, due(), "-50.00", "Acme Auto");
        Theirs theirs = seedTheirs();

        assertRefused(
                link(h.household().viewer(), h.loan(), row, "50.00", ""), 403, "read-only-role");
        assertRefused(link(h.client(), h.loan(), theirs.row(), "50.00", ""), 404, "not-found");
        assertRefused(link(h.client(), theirs.debt(), row, "50.00", ""), 404, "not-found");
        assertThat(ledgerRow(h, row).get("debtPayment").isNull()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE household_id <> ?",
                                Long.class,
                                householdIdOf()))
                .isZero();
        assertThat(count("debt_payments")).isZero();
    }

    // --------------------------------------------------------------------- count the extra

    @Test
    void more_than_the_bill_in_a_month_with_a_planned_extra_asks_to_count_the_extra() {
        Home h = home(true);
        UUID extra = plannedExtra(h, "500.00");

        UUID row = charge(h, due(), "-450.00", "ACME AUTO");

        JsonNode ask = onlyAsk(h);
        assertThat(ask.get("reason").asString())
                .as("an older client asks its usual question")
                .isEqualTo("OUT_OF_RANGE");
        assertThat(ask.get("transactionId").asString()).isEqualTo(row.toString());
        JsonNode offer = ask.get("countExtra");
        assertThat(offer.get("plannedExtraId").asString()).isEqualTo(extra.toString());
        assertThat(offer.get("month").asString()).isEqualTo(month());
        assertThat(new BigDecimal(offer.get("amount").asString())).isEqualByComparingTo("150.00");
        assertThat(offer.get("debtName").asString()).isEqualTo("Car loan");
    }

    @Test
    void yes_marks_the_bill_paid_records_the_whole_row_and_counts_the_extra() {
        Home h = home(true);
        UUID extra = plannedExtra(h, "500.00");
        UUID row = charge(h, due(), "-450.00", "ACME AUTO");
        JsonNode ask = onlyAsk(h);
        BigDecimal account = balance(h);
        BigDecimal debt = debtBalance(h);
        long rows = count("transactions");

        ApiResponse yes = answer(h.client(), ask, true);

        assertThat(yes.status()).as(yes.body()).isEqualTo(204);
        assertThat(occurrence(h.bill()).get("status")).isEqualTo("PAID");
        assertThat(occurrence(h.bill()).get("transaction_id")).isEqualTo(row);
        Map<String, Object> payment = onlyPayment(h);
        assertThat((BigDecimal) payment.get("amount")).isEqualByComparingTo("450.00");
        assertThat((BigDecimal) payment.get("planned_extra_part")).isEqualByComparingTo("150.00");
        assertThat(payment.get("planned_extra_id")).isEqualTo(extra);
        assertThat(remaining(h, extra)).isEqualByComparingTo("350.00");
        assertThat(count("transactions")).as("nothing is written to the ledger").isEqualTo(rows);
        assertThat(balance(h)).isEqualTo(account);
        assertThat(debtBalance(h))
                .isEqualByComparingTo(debt.subtract((BigDecimal) payment.get("principal")));
        assertThat(inbox(h.client()).get("asks")).isEmpty();
    }

    @Test
    void no_marks_the_bill_paid_and_records_the_payment_without_the_extra() {
        Home h = home(true);
        UUID extra = plannedExtra(h, "500.00");
        charge(h, due(), "-450.00", "ACME AUTO");
        BigDecimal account = balance(h);

        ApiResponse no = answer(h.client(), onlyAsk(h), false);

        assertThat(no.status()).as(no.body()).isEqualTo(204);
        assertThat(occurrence(h.bill()).get("status")).isEqualTo("PAID");
        Map<String, Object> payment = onlyPayment(h);
        assertThat((BigDecimal) payment.get("amount")).isEqualByComparingTo("450.00");
        assertThat(payment.get("planned_extra_id")).isNull();
        assertThat(remaining(h, extra)).isEqualByComparingTo("500.00");
        assertThat(balance(h)).isEqualTo(account);
    }

    @Test
    void the_extra_is_capped_at_what_is_left_of_the_planned_extra() {
        Home h = home(true);
        UUID extra = plannedExtra(h, "100.00");
        charge(h, due(), "-450.00", "ACME AUTO");

        JsonNode ask = onlyAsk(h);
        assertThat(new BigDecimal(ask.at("/countExtra/amount").asString()))
                .isEqualByComparingTo("100.00");
        ApiResponse yes = answer(h.client(), ask, true);
        assertThat(yes.status()).as(yes.body()).isEqualTo(204);

        assertThat(remaining(h, extra)).isEqualByComparingTo("0");
    }

    @Test
    void without_a_planned_extra_the_question_is_the_usual_one() {
        Home h = home(true);
        charge(h, due(), "-450.00", "ACME AUTO");

        assertThat(onlyAsk(h).get("countExtra").isNull()).isTrue();
    }

    @Test
    void la_a_row_the_loan_already_has_asks_the_usual_question_and_mark_paid_logs_nothing() {
        // Round 3 on 6645e877, L-A: the payment typed on the loan claims the date, so nothing of
        // this row would count toward the extra; the offer would only ever come back stale.
        Home h = home(true);
        plannedExtra(h, "500.00");
        ApiResponse typed =
                h.client()
                        .post(
                                "/api/debts/" + h.loan() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"450.00\"}".formatted(due()));
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        BigDecimal owed = debtBalance(h);
        charge(h, due(), "-450.00", "ACME AUTO");

        JsonNode ask = onlyAsk(h);
        assertThat(ask.get("countExtra").isNull()).isTrue();
        // The plain Mark paid, as a client sends it when no extra is offered.
        ApiResponse paid =
                h.client()
                        .post(
                                "/api/bill-matches/" + ask.get("id").asString() + "/mark-paid",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}"
                                        .formatted(
                                                ask.at("/choices/0/billId").asString(),
                                                ask.at("/choices/0/dueDate").asString()));

        assertThat(paid.status()).as(paid.body()).isIn(200, 204);
        assertThat(count("debt_payments")).as("the typed payment, and no other").isEqualTo(1);
        assertThat(debtBalance(h)).isEqualByComparingTo(owed);
        assertThat(inbox(h.client()).get("asks")).isEmpty();
    }

    @Test
    void a_planned_extra_with_nothing_left_asks_the_usual_question() {
        Home h = home(true);
        UUID extra = plannedExtra(h, "50.00");
        UUID earlier = charge(h, due(), "-50.00", "Elsewhere");
        ApiResponse paid =
                link(
                        h.client(),
                        h.loan(),
                        earlier,
                        "50.00",
                        ",\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"50.00\""
                                .formatted(extra));
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);

        charge(h, due(), "-450.00", "ACME AUTO");

        assertThat(onlyAsk(h).get("countExtra").isNull()).isTrue();
    }

    @Test
    void undoing_the_mark_puts_back_the_bill_the_debt_and_the_planned_extra_exactly() {
        Home h = home(true);
        UUID extra = plannedExtra(h, "500.00");
        UUID row = charge(h, due(), "-450.00", "ACME AUTO");
        BigDecimal account = balance(h);
        BigDecimal debt = debtBalance(h);
        assertThat(answer(h.client(), onlyAsk(h), true).status()).isEqualTo(204);

        ApiResponse undone = h.client().delete("/api/transactions/" + row + "/plan-link");

        assertThat(undone.status()).as(undone.body()).isIn(200, 204);
        assertThat(occurrence(h.bill()).get("status")).isEqualTo("DUE");
        assertThat(count("debt_payments")).isZero();
        assertThat(remaining(h, extra)).isEqualByComparingTo("500.00");
        assertThat(debtBalance(h)).isEqualByComparingTo(debt);
        assertThat(balance(h)).isEqualTo(account);
        assertThat(rowsWithId(row)).isEqualTo(1);
    }

    @Test
    void an_answer_to_an_offer_that_has_gone_is_refused_and_changes_nothing() {
        Home h = home(true);
        UUID extra = plannedExtra(h, "500.00");
        charge(h, due(), "-450.00", "ACME AUTO");
        JsonNode ask = onlyAsk(h);
        ApiResponse deleted = h.client().delete("/api/debt-plan/planned-extras/" + extra);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(204);

        assertRefused(answer(h.client(), ask, true), 409, "conflict");

        assertThat(occurrence(h.bill()).get("status")).isEqualTo("DUE");
        assertThat(count("debt_payments")).isZero();
        assertThat(inbox(h.client()).get("asks")).hasSize(1);
    }

    @Test
    void a_viewer_reads_the_offer_and_may_not_answer_and_another_households_item_is_not_found() {
        Home h = home(true);
        plannedExtra(h, "500.00");
        charge(h, due(), "-450.00", "ACME AUTO");
        JsonNode ask = onlyAsk(h);
        assertThat(inbox(h.household().viewer()).at("/asks/0/countExtra/amount").isMissingNode())
                .isFalse();
        Theirs theirs = seedTheirs();

        assertRefused(answer(h.household().viewer(), ask, true), 403, "read-only-role");
        assertRefused(
                h.client()
                        .post(
                                "/api/bill-matches/" + theirs.asked() + "/mark-paid",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"countExtra\":true}"
                                        .formatted(theirs.bill(), due())),
                404,
                "not-found");

        assertThat(count("debt_payments")).isZero();
        assertThat(occurrence(h.bill()).get("status")).isEqualTo("DUE");
        assertThat(occurrence(theirs.bill()).get("status")).isEqualTo("DUE");
    }

    // ----------------------------------------------------------------------------- fixtures

    private record Home(Household household, UUID checking, UUID loan, UUID bill) {
        ApiClient client() {
            return household.owner();
        }
    }

    /** Their loan, bill, row and a question about it. */
    private record Theirs(UUID debt, UUID bill, UUID row, UUID asked) {}

    /**
     * Checking and a car loan; with {@code withBill}, the loan's $300 bill, matched by the
     * statement name "ACME AUTO".
     */
    private Home home(boolean withBill) {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill = withBill ? bill(owner, "Car loan", "300.00") : null;
        UUID loan = debt(owner, "Car loan", bill);
        if (withBill) {
            ApiResponse named =
                    owner.put(
                            "/api/bills/" + bill + "/statement-names",
                            "{\"names\":[{\"matchText\":\"ACME AUTO\",\"matchKind\":\"EXACT\"}]}");
            assertThat(named.status()).as(named.body()).isEqualTo(200);
        }
        return new Home(household, checking, loan, bill);
    }

    private Theirs seedTheirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        Theirs theirs =
                new Theirs(
                        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'ada-elsewhere@example.com', 'Ada')",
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
                                            + " opening_balance) VALUES (?, ?, 'Ada''s checking',"
                                            + " 'CHECKING', 'GBP', 100.0000)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO bills (id, household_id, name, expected_amount,"
                                            + " schedule, day_of_month) VALUES (?, ?, 'Car loan',"
                                            + " 300.0000, 'MONTHLY', ?)",
                                    theirs.bill(),
                                    household,
                                    due().getDayOfMonth());
                            jdbc.update(
                                    """
                                    INSERT INTO debts (id, household_id, name, kind, type, currency,
                                                       apr, minimum_payment, anchor_balance,
                                                       anchor_date, balance_source, bill_id)
                                    VALUES (?, ?, 'Their loan', 'INSTALLMENT', 'CAR_LOAN', 'GBP',
                                            6.000, 300.0000, 10000.0000, CURRENT_DATE - 30,
                                            'CONFIRMED', ?)
                                    """,
                                    theirs.debt(),
                                    household,
                                    theirs.bill());
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount) VALUES (?, ?, ?, ?, -450.0000)",
                                    theirs.row(),
                                    household,
                                    account,
                                    due());
                            jdbc.update(
                                    "INSERT INTO bill_match_outcomes (id, household_id,"
                                            + " transaction_id, kind, reason, bill_id, due_date)"
                                            + " VALUES (?, ?, ?, 'ASKED', 'OUT_OF_RANGE', ?, ?)",
                                    theirs.asked(),
                                    household,
                                    theirs.row(),
                                    theirs.bill(),
                                    due());
                        });
        return theirs;
    }

    private UUID householdIdOf() {
        return jdbc.queryForObject(
                "SELECT id FROM households WHERE name <> ?", UUID.class, THEIR_HOUSEHOLD);
    }

    private UUID debt(ApiClient client, String name, UUID bill) {
        ApiResponse made =
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"INSTALLMENT","type":"CAR_LOAN","balance":"10000.00",
                         "balanceDate":"%s","apr":"6.000","minimumPayment":"300.00","billId":%s}
                        """
                                .formatted(
                                        name,
                                        due().withDayOfMonth(1),
                                        bill == null ? "null" : "\"" + bill + "\""));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount) {
        ApiResponse made =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, due().getDayOfMonth()));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private UUID plannedExtra(Home h, String amount) {
        ApiResponse made =
                h.client()
                        .post(
                                "/api/debt-plan/planned-extras",
                                "{\"month\":\"%s\",\"amount\":\"%s\",\"debtId\":\"%s\"}"
                                        .formatted(month(), amount, h.loan()));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private UUID charge(Home h, LocalDate date, String amount, String payee) {
        ApiResponse made =
                h.client()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\",\"payeeName\":\"%s\"}"
                                        .formatted(h.checking(), date, amount, payee));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private static ApiResponse link(
            ApiClient client, UUID debt, UUID row, String amount, String more) {
        return client.post(
                "/api/debts/" + debt + "/payments",
                "{\"paidDate\":\"%s\",\"amount\":\"%s\",\"transactionId\":\"%s\",\"recordTransaction\":false%s}"
                        .formatted(due(), amount, row, more));
    }

    private ApiResponse edit(Home h, UUID row, String fields) {
        long version = ledgerRow(h, row).get("version").asLong();
        return h.client()
                .patch(
                        "/api/transactions/" + row,
                        "{\"version\":%d,%s}".formatted(version, fields));
    }

    private static ApiResponse attach(ApiClient client, UUID row, UUID bill) {
        return client.post(
                "/api/transactions/" + row + "/plan-link",
                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}".formatted(bill, due()));
    }

    private static ApiResponse answer(ApiClient client, JsonNode ask, boolean count) {
        return client.post(
                "/api/bill-matches/" + ask.get("id").asString() + "/mark-paid",
                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"countExtra\":%s}"
                        .formatted(
                                ask.at("/choices/0/billId").asString(),
                                ask.at("/choices/0/dueDate").asString(),
                                count));
    }

    private static JsonNode inbox(ApiClient client) {
        ApiResponse listed = client.get("/api/bill-matches");
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        return JSON.readTree(listed.body());
    }

    private static JsonNode onlyAsk(Home h) {
        JsonNode asks = inbox(h.client()).get("asks");
        assertThat(asks).hasSize(1);
        return asks.get(0);
    }

    private Map<String, Object> onlyPayment(Home h) {
        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        "SELECT amount, principal, planned_extra_id, planned_extra_part"
                                + " FROM debt_payments WHERE debt_id = ?",
                        h.loan());
        assertThat(rows).hasSize(1);
        return rows.getFirst();
    }

    private Map<String, Object> occurrence(UUID bill) {
        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        "SELECT status, transaction_id FROM bill_occurrences"
                                + " WHERE bill_id = ? AND due_date = ?",
                        bill,
                        due());
        return rows.isEmpty() ? Map.of("status", "DUE") : rows.getFirst();
    }

    private static BigDecimal remaining(Home h, UUID extra) {
        JsonNode page =
                JSON.readTree(
                        h.client().get("/api/debt-plan/planned-extras?month=" + month()).body());
        for (JsonNode row : page.get("content")) {
            if (row.get("id").asString().equals(extra.toString())) {
                return new BigDecimal(row.get("remaining").asString());
            }
        }
        throw new AssertionError("no planned extra " + extra);
    }

    private static JsonNode ledgerRow(Home h, UUID row) {
        return JSON.readTree(h.client().get("/api/transactions/" + row).body());
    }

    private long rowsWithId(UUID row) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM transactions WHERE id = ?", Long.class, row);
    }

    private static BigDecimal balance(Home h) {
        return new BigDecimal(
                h.client().get("/api/accounts/" + h.checking()).stringField("balance"));
    }

    private static BigDecimal debtBalance(Home h) {
        return new BigDecimal(h.client().get("/api/debts/" + h.loan()).stringField("balance"));
    }

    private static void assertRefused(ApiResponse response, int status, String code) {
        assertThat(response.status()).as(response.body()).isEqualTo(status);
        assertThat(response.stringField("code")).as(response.body()).isEqualTo(code);
    }

    private static String slashed(LocalDate date) {
        return "%02d/%02d/%d".formatted(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
    }
}
