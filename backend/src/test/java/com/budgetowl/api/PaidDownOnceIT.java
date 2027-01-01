package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A debt is paid down once for one payment, however the payment reached it (#176 phase 1's security
 * review): the bank's row marking the bill, a person logging it on the debt's page, or both at the
 * same moment; and undoing one never takes back the other's.
 *
 * <p><b>The household's day is fixed at Saturday 26 December 2026, noon UTC</b>, the day these
 * cases were written. They lean on the day of the month: a pull on the 2nd must be in the past, and
 * a planned extra for the 19th's month must not be, so at real time four of them failed from the
 * 1st to the 18th of every month (found on 1 January 2027). Members are invited at real time, then
 * {@link #household} stops the clock, as {@code DebtPaymentAnswersBillIT} does.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
@CoversMoneyWrites(
        value = {
            "DebtPaymentService#on(Deleting)",
            "DebtPaymentService#unclaimBillDate",
            "PlanLinkService#attachToBillPayingWhenCertain",
            "PossibleClaimQuestions#leave"
        },
        writers = {
            com.budgetowl.debt.service.DebtPaymentService.class,
            com.budgetowl.planlink.service.PlanLinkService.class,
            com.budgetowl.planlink.service.PossibleClaimQuestions.class
        })
class PaidDownOnceIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** After the 19th, before the 29th, and neither the 1st nor the 2nd. */
    private static final Instant SATURDAY_26_DECEMBER = Instant.parse("2026-12-26T12:00:00Z");

    @Autowired private ReportTestBase.MovableClock clock;

    // The clock is shared with every class that imports ReportClock: each test seeds at real time,
    // because an invitation's expiry may not come before the database's own now().
    @BeforeEach
    @AfterEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    /** A household seeded at real time, then the household's day is {@link #today}. */
    private Household household() {
        Household seeded = seedHousehold();
        clock.moveTo(SATURDAY_26_DECEMBER);
        return seeded;
    }

    private static LocalDate today() {
        return LocalDate.ofInstant(SATURDAY_26_DECEMBER, ZoneOffset.UTC);
    }

    private static LocalDate due() {
        return today().getDayOfMonth() <= 28 ? today() : today().withDayOfMonth(28);
    }

    private record Loan(ApiClient owner, UUID checking, UUID bill, UUID debt) {}

    /** A car loan paid by its bill, the bill named on the bank statement "ALLY AUTO". */
    private Loan loan(boolean named) {
        ApiClient owner = household().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Car loan","expectedAmount":"300.00",
                                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                                        """
                                                .formatted(due().getDayOfMonth()))
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"10000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"300.00","billId":"%s"}
                                        """
                                                .formatted(due().withDayOfMonth(1), bill))
                                .stringField("id"));
        if (named) {
            ApiResponse names =
                    owner.put(
                            "/api/bills/" + bill + "/statement-names",
                            "{\"names\":[{\"matchText\":\"ALLY AUTO\"}]}");
            assertThat(names.status()).as(names.body()).isEqualTo(200);
        }
        return new Loan(owner, checking, bill, debt);
    }

    private static UUID charge(Loan loan, String payee) {
        ApiResponse created =
                loan.owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-300.00\","
                                                .formatted(loan.checking(), due())
                                        + "\"payeeName\":\""
                                        + payee
                                        + "\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static ApiResponse logByHand(Loan loan, String extra) {
        return loan.owner()
                .post(
                        "/api/debts/" + loan.debt() + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"300.00\"%s}".formatted(due(), extra));
    }

    private long payments(Loan loan) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE debt_id = ?", Long.class, loan.debt());
    }

    private String billStatus(Loan loan) {
        return jdbc
                .queryForList(
                        "SELECT status FROM bill_occurrences WHERE bill_id = ? AND due_date = ?",
                        String.class,
                        loan.bill(),
                        due())
                .stream()
                .findFirst()
                .orElse("DUE");
    }

    private static BigDecimal balance(Loan loan) {
        return new BigDecimal(loan.owner().get("/api/debts/" + loan.debt()).stringField("balance"));
    }

    // ------------------------------------------------------------------------------- M1

    @Test
    void a_hand_payment_in_a_month_the_bank_already_paid_says_so_and_needs_confirming() {
        Loan loan = loan(true);
        charge(loan, "ALLY AUTO PMT");
        assertThat(payments(loan)).as("the bank's row paid the loan down").isEqualTo(1);

        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"300.00\",\"paidDate\":\"%s\"}".formatted(due()));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        JsonNode paid = JSON.readTree(preview.body()).get("paidByItsBill");
        assertThat(new BigDecimal(paid.get("amount").asString())).isEqualByComparingTo("300");
        assertThat(paid.get("paidDate").asString()).isEqualTo(due().toString());

        ApiResponse alone = logByHand(loan, "");
        assertThat(alone.status()).as(alone.body()).isEqualTo(409);
        assertThat(alone.stringField("code")).isEqualTo("debt-already-paid-this-month");
        assertThat(alone.body()).contains("\"paidDate\":\"" + due() + "\"");

        ApiResponse takenOut =
                logByHand(
                        loan,
                        ",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true"
                                .formatted(loan.checking()));
        assertThat(takenOut.status()).isEqualTo(409);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("checking debited once, by the bank")
                .isEqualByComparingTo("-200.00");
        assertThat(payments(loan)).isEqualTo(1);

        ApiResponse confirmed = logByHand(loan, ",\"confirmSecondPayment\":true");
        assertThat(confirmed.status()).as(confirmed.body()).isEqualTo(201);
        assertThat(payments(loan)).as("the person said it is another payment").isEqualTo(2);
    }

    @Test
    void a_month_with_no_payment_from_its_bill_needs_no_confirming() {
        Loan loan = loan(true);

        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"300.00\",\"paidDate\":\"%s\"}".formatted(due()));
        assertThat(JSON.readTree(preview.body()).get("paidByItsBill").isNull()).isTrue();
        assertThat(logByHand(loan, "").status()).isEqualTo(201);
    }

    // ------------------------------------------------------------------------------- F1

    /** The 1st of this month: a mortgage due then, which the lender pulls a few days before. */
    private static LocalDate first() {
        return today().withDayOfMonth(1);
    }

    /** The same loan, due on the 1st, its bill and debt starting two months back. */
    private Loan dueOnTheFirst() {
        return dueOnTheFirst(first());
    }

    /** A loan due on the 1st, its bill and debt starting two months before {@code first}. */
    private Loan dueOnTheFirst(LocalDate first) {
        ApiClient owner = household().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Mortgage","expectedAmount":"300.00",
                                         "startDate":"%s",
                                         "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                                        """
                                                .formatted(first.minusMonths(2)))
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Mortgage","kind":"INSTALLMENT","type":"MORTGAGE",
                                         "balance":"10000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"300.00","billId":"%s"}
                                        """
                                                .formatted(first.minusMonths(2), bill))
                                .stringField("id"));
        ApiResponse names =
                owner.put(
                        "/api/bills/" + bill + "/statement-names",
                        "{\"names\":[{\"matchText\":\"ALLY AUTO\"}]}");
        assertThat(names.status()).as(names.body()).isEqualTo(200);
        return new Loan(owner, checking, bill, debt);
    }

    private static void pulled(Loan loan, LocalDate on) {
        ApiResponse created =
                loan.owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-300.00\",\"payeeName\":\"ALLY AUTO PMT\"}"
                                        .formatted(loan.checking(), on));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
    }

    private String statusOn(Loan loan, LocalDate dueDate) {
        return jdbc
                .queryForList(
                        "SELECT status FROM bill_occurrences WHERE bill_id = ? AND due_date = ?",
                        String.class,
                        loan.bill(),
                        dueDate)
                .stream()
                .findFirst()
                .orElse("DUE");
    }

    @Test
    void the_lenders_pull_last_month_for_the_1st_still_stops_this_months_hand_payment() {
        Loan loan = dueOnTheFirst();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        pulled(loan, first().minusDays(3));
        assertThat(statusOn(loan, first())).as("the pull answers the 1st").isEqualTo("PAID");
        assertThat(payments(loan)).as("and pays the loan down").isEqualTo(1);
        BigDecimal paidDown = balance(loan);

        ApiResponse again =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true}"
                                        .formatted(first(), loan.checking()));

        assertThat(again.status()).as(again.body()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("debt-already-paid-this-month");
        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).as("paid down once").isEqualByComparingTo(paidDown);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("checking debited once, by the lender")
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));
    }

    @Test
    void a_hand_payment_last_month_stops_the_lenders_pull_paying_the_1st_down_again() {
        Loan loan = dueOnTheFirst();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        ApiResponse byHand =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\"}"
                                        .formatted(first().minusDays(4)));
        assertThat(byHand.status()).as(byHand.body()).isEqualTo(201);
        BigDecimal paidDown = balance(loan);

        pulled(loan, first().minusDays(3));

        assertThat(statusOn(loan, first())).as("the bill is still marked").isEqualTo("PAID");
        assertThat(payments(loan)).as("but the loan is not paid down twice").isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));
    }

    // ------------------------------------------------------- follow-up 1: keyed on the occurrence

    private static ApiResponse byHand(Loan loan, LocalDate on, String extra) {
        return loan.owner()
                .post(
                        "/api/debts/" + loan.debt() + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"300.00\"%s}".formatted(on, extra));
    }

    @Test
    void a_hand_payment_the_day_before_the_1st_stops_a_pull_the_day_after_paying_it_down_again() {
        Loan loan = dueOnTheFirst();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        ApiResponse logged = byHand(loan, first().minusDays(1), "");
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        BigDecimal paidDown = balance(loan);

        pulled(loan, first().plusDays(1));

        assertThat(statusOn(loan, first())).as("the pull answers the 1st").isEqualTo("PAID");
        assertThat(payments(loan)).as("the hand payment already paid the 1st").isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));
    }

    @Test
    void across_a_year_the_pull_in_december_for_january_the_1st_is_paid_down_once() {
        LocalDate newYear = LocalDate.of(today().getYear(), 1, 1);
        Loan loan = dueOnTheFirst(newYear);
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        pulled(loan, newYear.minusDays(3));
        assertThat(statusOn(loan, newYear)).isEqualTo("PAID");
        assertThat(payments(loan)).isEqualTo(1);
        BigDecimal paidDown = balance(loan);

        ApiResponse again = byHand(loan, newYear, "");

        assertThat(again.status()).as(again.body()).isEqualTo(409);
        assertThat(again.body()).contains("\"dueDate\":\"" + newYear + "\"");
        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));
    }

    @Test
    void a_planned_extra_paid_that_month_never_stands_in_for_the_regular_payment() {
        Loan loan = dueOnTheFirst();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        ApiResponse planned =
                loan.owner()
                        .post(
                                "/api/debt-plan/planned-extras",
                                "{\"debtId\":\"%s\",\"month\":\"%s\",\"amount\":\"300.00\"}"
                                        .formatted(
                                                loan.debt(), first().toString().substring(0, 7)));
        assertThat(planned.status()).as(planned.body()).isEqualTo(201);
        ApiResponse extra =
                byHand(
                        loan,
                        first(),
                        ",\"plannedExtraId\":\"%s\"".formatted(planned.stringField("id")));
        assertThat(extra.status()).as(extra.body()).isEqualTo(201);
        BigDecimal afterTheExtra = balance(loan);

        pulled(loan, first().plusDays(1));

        assertThat(statusOn(loan, first())).isEqualTo("PAID");
        assertThat(payments(loan))
                .as("the regular payment is paid down as well as the extra")
                .isEqualTo(2);
        assertThat(balance(loan)).isLessThan(afterTheExtra);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("the extra moved no money; the pull did")
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));
    }

    @Test
    void a_hand_payment_before_the_1st_is_said_on_the_1sts_bill_and_the_box_starts_unticked() {
        Loan loan = dueOnTheFirst();
        assertThat(byHand(loan, first().minusDays(2), "").status()).isEqualTo(201);
        ApiResponse typed =
                loan.owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-300.00\",\"payeeName\":\"ONLINE TRANSFER\"}"
                                        .formatted(loan.checking(), first().minusDays(1)));
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);

        JsonNode offered =
                JSON.readTree(
                        loan.owner()
                                .get(
                                        "/api/transactions/"
                                                + typed.stringField("id")
                                                + "/plan-candidates")
                                .body());
        JsonNode first = null;
        for (JsonNode each : offered.get("bills")) {
            if (first().toString().equals(each.get("dueDate").asString())) {
                first = each;
            }
        }
        assertThat(first).as(offered.toString()).isNotNull();
        assertThat(first.at("/existingPayment/date").asString())
                .as("the payment two days before pays the 1st, though it is dated last month")
                .isEqualTo(first().minusDays(2).toString());
        JsonNode picker =
                JSON.readTree(
                        loan.owner()
                                .get(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "/occurrences/"
                                                + first()
                                                + "/transaction-candidates")
                                .body());
        assertThat(picker.at("/existingPayment/date").asString())
                .isEqualTo(first().minusDays(2).toString());
        JsonNode bill =
                JSON.readTree(
                        loan.owner()
                                .get(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "?period="
                                                + first().toString().substring(0, 7))
                                .body());
        assertThat(bill.at("/existingPayment/date").asString())
                .isEqualTo(first().minusDays(2).toString());
    }

    // ------------------------------------------------------ the possible-claim tier (early
    // payment)

    /** The 19th of this month once it has passed, else last month's. */
    private static LocalDate nineteenth() {
        return today().getDayOfMonth() >= 19
                ? today().withDayOfMonth(19)
                : today().minusMonths(1).withDayOfMonth(19);
    }

    private Household home;

    /** A loan due on the 19th, named on the statement "ALLY AUTO". */
    private Loan dueOnTheNineteenth() {
        home = household();
        UUID checking = createAccount(home.owner(), "Checking", null);
        return loanOnThe19th(home.owner(), checking, "Mortgage", "ALLY AUTO");
    }

    private static Loan loanOnThe19th(
            ApiClient owner, UUID checking, String name, String statementName) {
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"%s","expectedAmount":"300.00",
                                         "startDate":"%s",
                                         "schedule":{"kind":"MONTHLY","dayOfMonth":19}}
                                        """
                                                .formatted(name, nineteenth().minusMonths(2)))
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"%s","kind":"INSTALLMENT","type":"MORTGAGE",
                                         "balance":"10000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"300.00","billId":"%s"}
                                        """
                                                .formatted(name, nineteenth().minusMonths(2), bill))
                                .stringField("id"));
        ApiResponse names =
                owner.put(
                        "/api/bills/" + bill + "/statement-names",
                        "{\"names\":[{\"matchText\":\"%s\"}]}".formatted(statementName));
        assertThat(names.status()).as(names.body()).isEqualTo(200);
        return new Loan(owner, checking, bill, debt);
    }

    private static JsonNode claimAsks(Loan loan) {
        return JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("claimAsks");
    }

    @Test
    void paid_on_the_3rd_then_the_bank_on_the_19th_asks_and_yes_pays_the_loan_down_once() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        assertThat(byHand(loan, nineteenth().withDayOfMonth(3), "").status()).isEqualTo(201);
        BigDecimal paidDown = balance(loan);

        pulled(loan, nineteenth());

        assertThat(statusOn(loan, nineteenth())).as("the bill is marked").isEqualTo("PAID");
        assertThat(payments(loan)).as("but the loan is not paid down a second time").isEqualTo(1);
        JsonNode asks = claimAsks(loan);
        assertThat(asks).hasSize(1);
        assertThat(NeedsYouCounts.assertSummaryMatchesReads(loan.owner()).get("claimAsks").asLong())
                .isEqualTo(1);
        JsonNode ask = asks.get(0);
        assertThat(ask.get("dueDate").asString()).isEqualTo(nineteenth().toString());
        assertThat(ask.get("paymentDate").asString())
                .isEqualTo(nineteenth().withDayOfMonth(3).toString());

        String yes = "/api/bill-matches/claims/" + ask.get("occurrenceId").asString() + "/yes";
        String body = "{\"paymentId\":\"%s\"}".formatted(ask.get("paymentId").asString());
        assertThat(loan.owner().post(yes, body).status()).isEqualTo(204);
        assertThat(loan.owner().post(yes, body).status())
                .as("the same answer again")
                .isEqualTo(204);

        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(claimAsks(loan)).isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));

        // Undo takes back only the claim: the question is asked again.
        ApiResponse undone =
                loan.owner()
                        .delete(
                                "/api/debts/"
                                        + loan.debt()
                                        + "/payments/"
                                        + ask.get("paymentId").asString()
                                        + "/claim");
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(claimAsks(loan)).hasSize(1);
        assertThat(payments(loan)).isEqualTo(1);
    }

    @Test
    void paid_on_the_3rd_then_the_bank_on_the_19th_and_no_logs_the_banks_payment_too() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        assertThat(byHand(loan, nineteenth().withDayOfMonth(3), "").status()).isEqualTo(201);
        BigDecimal paidDown = balance(loan);
        pulled(loan, nineteenth());
        JsonNode ask = claimAsks(loan).get(0);
        String no = "/api/bill-matches/claims/" + ask.get("occurrenceId").asString() + "/no";

        assertThat(home.viewer().post(no, "{}").status()).isEqualTo(403);
        ApiResponse answered = loan.owner().post(no, "{}");
        assertThat(answered.status()).as(answered.body()).isEqualTo(200);
        ApiResponse again = loan.owner().post(no, "{}");
        assertThat(again.stringField("paymentId"))
                .as("the same answer again records nothing more")
                .isEqualTo(answered.stringField("paymentId"));

        assertThat(payments(loan)).as("this was another payment").isEqualTo(2);
        assertThat(balance(loan)).isLessThan(paidDown);
        assertThat(claimAsks(loan)).isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("the payment by hand moved no money; the bank's row did")
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));

        ApiResponse undone =
                loan.owner()
                        .delete(
                                "/api/debts/"
                                        + loan.debt()
                                        + "/payments/"
                                        + answered.stringField("paymentId"));
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(statusOn(loan, nineteenth()))
                .as("the bank's row still paid the bill")
                .isEqualTo("PAID");
    }

    @Test
    void an_early_payment_is_said_on_mark_paid_and_a_late_one_is_asked_about_by_m1() {
        Loan loan = dueOnTheNineteenth();
        assertThat(byHand(loan, nineteenth().withDayOfMonth(3), "").status()).isEqualTo(201);
        JsonNode bill =
                JSON.readTree(
                        loan.owner()
                                .get(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "?period="
                                                + nineteenth().toString().substring(0, 7))
                                .body());
        assertThat(bill.at("/existingPayment/date").asString())
                .as("Mark paid says so, and the box starts unticked")
                .isEqualTo(nineteenth().withDayOfMonth(3).toString());

        Loan other = loanOnThe19th(loan.owner(), loan.checking(), "Car loan", "FORD CREDIT");
        ApiResponse ford =
                other.owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-300.00\",\"payeeName\":\"FORD CREDIT PMT\"}"
                                        .formatted(other.checking(), nineteenth()));
        assertThat(ford.status()).as(ford.body()).isEqualTo(201);
        assertThat(payments(other)).as("nothing by hand: the bank pays it down").isEqualTo(1);
        ApiResponse late = byHand(other, nineteenth().withDayOfMonth(3), "");
        assertThat(late.status()).as(late.body()).isEqualTo(409);
        assertThat(late.body()).contains("\"dueDate\":\"" + nineteenth() + "\"");
    }

    @Test
    void yes_on_the_log_form_claims_the_date_so_the_bank_pays_nothing_down_twice() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"300.00\",\"paidDate\":\"%s\"}"
                                        .formatted(nineteenth().withDayOfMonth(3)));
        assertThat(JSON.readTree(preview.body()).get("possibleDueDate").asString())
                .as("Is this the 19th's payment?")
                .isEqualTo(nineteenth().toString());
        ApiResponse logged =
                byHand(
                        loan,
                        nineteenth().withDayOfMonth(3),
                        ",\"billDueDate\":\"%s\"".formatted(nineteenth()));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        BigDecimal paidDown = balance(loan);

        pulled(loan, nineteenth());

        assertThat(statusOn(loan, nineteenth())).isEqualTo("PAID");
        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(claimAsks(loan)).as("the person already said").isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));
    }

    // ------------------------------------------------------------------------------- M2

    @Test
    void the_bank_marking_the_bill_while_a_person_logs_the_payment_pays_the_loan_down_once()
            throws Exception {
        Loan loan = loan(true);
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM debts WHERE id = ?", UUID.class, loan.debt());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "debts", loan.debt());
            // The mark decides the debt is to be paid down, then waits for the debt's lock.
            Future<UUID> marking = pool.submit(() -> charge(loan, "ALLY AUTO PMT"));
            awaitABackendBlockedBy(gate);
            // Meanwhile the person's payment on the debt commits: the one the mark must now see.
            try (PreparedStatement logged =
                    gate.prepareStatement(
                            """
                            INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,
                                                       interest, principal, balance_after,
                                                       provenance)
                            VALUES (?, ?, ?, ?, 300, 0, 300, 9700, 'USER_LOGGED')
                            """)) {
                logged.setObject(1, UUID.randomUUID());
                logged.setObject(2, household);
                logged.setObject(3, loan.debt());
                logged.setObject(4, due());
                logged.executeUpdate();
            }
            gate.commit();
            marking.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(payments(loan)).as("the person's payment, and no second").isEqualTo(1);
        assertThat(billStatus(loan)).as("the bill is still marked by the row").isEqualTo("PAID");
    }

    // ------------------------------------------------------------------------------- M3, L3

    private UUID bankRow(Loan loan) {
        UUID id =
                createTransaction(loan.owner(), loan.checking(), due().toString(), "-300.00", null);
        jdbc.update("UPDATE transactions SET external_id = ? WHERE id = ?", "sfin1:" + id, id);
        return id;
    }

    private static String token(Loan loan) {
        ApiResponse asked =
                loan.owner()
                        .post(
                                "/api/bank-candidates",
                                "{\"legs\":[{\"accountId\":\"%s\",\"amount\":\"-300.00\",\"date\":\"%s\"}]}"
                                        .formatted(loan.checking(), due()));
        assertThat(asked.status()).as(asked.body()).isEqualTo(200);
        return JSON.readTree(asked.body())
                .get("legs")
                .get(0)
                .get("candidates")
                .get(0)
                .get("token")
                .asString();
    }

    private static ApiResponse logWithTheBanksRow(Loan loan) {
        return loan.owner()
                .post(
                        "/api/debts/" + loan.debt() + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"paidFromAccountId\":\"%s\",\"bankMatchToken\":\"%s\"}"
                                .formatted(due(), loan.checking(), token(loan)));
    }

    private static void unpay(Loan loan) {
        ApiResponse unpaid =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/" + due(),
                                "{\"status\":\"DUE\"}");
        assertThat(unpaid.status()).as(unpaid.body()).isEqualTo(200);
    }

    @Test
    void un_paying_the_bill_never_deletes_the_payment_a_person_logged_with_the_banks_row() {
        Loan loan = loan(false);
        bankRow(loan);
        ApiResponse logged = logWithTheBanksRow(loan);
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(billStatus(loan)).as("the payment answered its bill").isEqualTo("PAID");

        unpay(loan);

        assertThat(payments(loan)).as("the person's payment stands").isEqualTo(1);
        assertThat(billStatus(loan)).isEqualTo("DUE");

        // L3: logging the month's next payment does not trip over the date it still names.
        ApiResponse next =
                logByHand(
                        loan,
                        ",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true"
                                .formatted(loan.checking()));
        assertThat(next.status()).as(next.body()).isEqualTo(201);
        assertThat(payments(loan)).isEqualTo(2);
    }

    @Test
    void deleting_a_payment_logged_with_the_banks_row_returns_its_bill_to_due() {
        Loan loan = loan(false);
        UUID row = bankRow(loan);
        ApiResponse logged = logWithTheBanksRow(loan);
        assertThat(billStatus(loan)).isEqualTo("PAID");

        ApiResponse deleted =
                loan.owner()
                        .delete(
                                "/api/debts/"
                                        + loan.debt()
                                        + "/payments/"
                                        + logged.stringField("id"));

        assertThat(deleted.status()).isEqualTo(204);
        assertThat(billStatus(loan)).as("what the payment did, undone").isEqualTo("DUE");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id = ?", Long.class, row))
                .as("the bank's row stays")
                .isEqualTo(1);
    }

    // ------------------------------------------------------------------------------- L2

    @Test
    void deleting_the_row_that_marked_the_bill_takes_back_the_payment_it_logged() {
        Loan loan = loan(true);
        BigDecimal before = balance(loan);
        UUID row = charge(loan, "ALLY AUTO PMT");
        assertThat(payments(loan)).isEqualTo(1);

        assertThat(loan.owner().delete("/api/transactions/" + row).status()).isEqualTo(204);

        assertThat(billStatus(loan)).isEqualTo("DUE");
        assertThat(payments(loan)).as("nothing paid the loan down any more").isZero();
        assertThat(balance(loan)).isEqualByComparingTo(before);
    }

    // ------------------------------------------------------------------------------- L7

    @Test
    void a_bill_date_that_is_not_due_is_a_400_and_one_in_another_month_is_let_go() {
        Loan loan = loan(false);
        LocalDate notADueDate = due().withDayOfMonth(due().getDayOfMonth() == 1 ? 2 : 1);

        ApiResponse refused =
                logByHand(
                        loan,
                        ",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true,\"billDueDate\":\"%s\""
                                .formatted(loan.checking(), notADueDate));
        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"billDueDate\"");

        LocalDate lastMonth = due().minusMonths(1);
        ApiResponse moved =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true,\"billDueDate\":\"%s\"}"
                                        .formatted(lastMonth, loan.checking(), due()));
        assertThat(moved.status())
                .as("the chosen date is in another month than the payment: ignored")
                .isEqualTo(201);
    }

    // ------------------------------------------------------------------------------- M4

    @Test
    void a_row_a_debt_payment_follows_cannot_be_moved_into_the_future() {
        Loan loan = loan(false);
        ApiResponse logged =
                logByHand(
                        loan,
                        ",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true"
                                .formatted(loan.checking()));
        UUID row = UUID.fromString(logged.stringField("transactionId"));
        long version = loan.owner().get("/api/transactions/" + row).numberField("version");

        ApiResponse moved =
                loan.owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"date\":\"%s\",\"version\":%d}"
                                        .formatted(today().plusYears(1), version));

        assertThat(moved.status()).as(moved.body()).isEqualTo(400);
        assertThat(moved.body()).contains("\"reason\":\"plan-row-future\"");
    }

    @Test
    void a_row_a_bill_follows_cannot_be_moved_into_the_future() {
        Loan loan = loan(false);
        ApiResponse paid =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/" + due(),
                                "{\"status\":\"PAID\",\"actualAmount\":\"300.00\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(loan.checking()));
        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        UUID row =
                jdbc.queryForObject(
                        "SELECT transaction_id FROM bill_occurrences WHERE bill_id = ?",
                        UUID.class,
                        loan.bill());
        long version = loan.owner().get("/api/transactions/" + row).numberField("version");

        ApiResponse moved =
                loan.owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"date\":\"%s\",\"version\":%d}"
                                        .formatted(today().plusYears(1), version));

        assertThat(moved.status()).as(moved.body()).isEqualTo(400);
        assertThat(moved.body()).contains("\"reason\":\"plan-row-future\"");
    }

    @Test
    void a_payment_dated_in_the_future_before_the_review_does_not_estimate_the_loan_away() {
        Loan loan = loan(false);
        assertThat(logByHand(loan, "").status()).isEqualTo(201);
        // What an edit could write before the review: a payment dated far ahead.
        jdbc.update(
                "UPDATE debt_payments SET paid_date = DATE '9999-01-01' WHERE debt_id = ?",
                loan.debt());

        assertThat(balance(loan))
                .as("the minimums up to 9999 are not assumed")
                .isGreaterThan(new BigDecimal("8000"));
    }

    // ------------------------------------------------------- the review of 84ae9df9

    /** Last month's 19th: a payment eight days after it is never in the future. */
    private static LocalDate last19Th() {
        return nineteenth().minusMonths(1);
    }

    private static ApiResponse pull(Loan loan, LocalDate on) {
        return loan.owner()
                .post(
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-300.00\",\"payeeName\":\"ALLY AUTO PMT\"}"
                                .formatted(loan.checking(), on));
    }

    @Test
    void h1_a_hand_payment_eight_days_late_then_the_bank_row_that_day_pays_down_once() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        LocalDate late = last19Th().plusDays(8);
        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"300.00\",\"paidDate\":\"%s\"}".formatted(late));
        assertThat(JSON.readTree(preview.body()).get("possibleDueDate").isNull())
                .as("a late payment claims its own date; next month's is not asked about")
                .isTrue();
        assertThat(byHand(loan, late, "").status()).isEqualTo(201);
        BigDecimal paidDown = balance(loan);

        assertThat(pull(loan, late).status()).isEqualTo(201);

        assertThat(statusOn(loan, last19Th()))
                .as("the row marks the date it pays")
                .isEqualTo("PAID");
        assertThat(payments(loan)).as("the hand payment was that date's").isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(claimAsks(loan)).as("nothing to ask: the date is claimed").isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .isEqualByComparingTo(opening.subtract(new BigDecimal("300")));
    }

    @Test
    void h1_the_bank_row_ten_days_late_first_then_a_hand_payment_that_day_is_a_409() {
        Loan loan = dueOnTheNineteenth();
        LocalDate late = last19Th().plusDays(10);
        assertThat(pull(loan, late).status()).isEqualTo(201);
        assertThat(payments(loan)).as("the bank's row paid the loan down").isEqualTo(1);
        BigDecimal paidDown = balance(loan);

        ApiResponse again = byHand(loan, late, "");
        assertThat(again.status()).as(again.body()).isEqualTo(409);
        assertThat(again.body()).contains("\"dueDate\":\"" + last19Th() + "\"");
        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);

        ApiResponse confirmed = byHand(loan, late, ",\"confirmSecondPayment\":true");
        assertThat(confirmed.status())
                .as("another payment, once the person says so")
                .isEqualTo(201);
        assertThat(payments(loan)).isEqualTo(2);
    }

    @Test
    void h1_a_hand_payment_six_days_late_after_the_bank_row_that_day_is_a_409() {
        Loan loan = dueOnTheNineteenth();
        LocalDate late = last19Th().plusDays(6);
        assertThat(pull(loan, late).status()).isEqualTo(201);
        assertThat(payments(loan)).isEqualTo(1);
        ApiResponse again = byHand(loan, late, "");
        assertThat(again.status()).as(again.body()).isEqualTo(409);
        assertThat(payments(loan)).isEqualTo(1);
    }

    @Test
    void h1_a_hand_payment_ten_days_late_then_the_bank_row_that_day_pays_down_once() {
        Loan loan = dueOnTheNineteenth();
        LocalDate late = last19Th().plusDays(10);
        assertThat(byHand(loan, late, "").status()).isEqualTo(201);
        BigDecimal paidDown = balance(loan);
        assertThat(pull(loan, late).status()).isEqualTo(201);
        assertThat(statusOn(loan, last19Th())).isEqualTo("PAID");
        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isEqualByComparingTo(paidDown);
        assertThat(claimAsks(loan)).isEmpty();
    }

    @Test
    void h2_a_planned_extra_that_takes_the_money_out_marks_no_bill_and_the_pull_pays_down_too() {
        // A planned extra is for this month or a later one; the pull on the 2nd is in the past
        // whenever the existing planned-extra test's is.
        LocalDate first = first();
        Loan loan = dueOnTheFirst(first);
        BigDecimal opening = accountBalance(loan.owner(), loan.checking());
        ApiResponse planned =
                loan.owner()
                        .post(
                                "/api/debt-plan/planned-extras",
                                "{\"debtId\":\"%s\",\"month\":\"%s\",\"amount\":\"300.00\"}"
                                        .formatted(loan.debt(), first.toString().substring(0, 7)));
        assertThat(planned.status()).as(planned.body()).isEqualTo(201);
        ApiResponse extra =
                byHand(
                        loan,
                        first,
                        (",\"plannedExtraId\":\"%s\",\"recordTransaction\":true,"
                                        + "\"paidFromAccountId\":\"%s\"")
                                .formatted(planned.stringField("id"), loan.checking()));
        assertThat(extra.status()).as(extra.body()).isEqualTo(201);
        assertThat(statusOn(loan, first)).as("an extra marks no bill date").isEqualTo("DUE");
        BigDecimal afterTheExtra = balance(loan);

        pulled(loan, first.plusDays(1));

        assertThat(statusOn(loan, first)).isEqualTo("PAID");
        assertThat(payments(loan)).as("the regular payment, on top of the extra").isEqualTo(2);
        assertThat(balance(loan)).isLessThan(afterTheExtra);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("the extra took 300 out, the pull another 300: each once")
                .isEqualByComparingTo(opening.subtract(new BigDecimal("600")));
    }

    @Test
    void m1_a_weekly_bills_first_date_in_the_payments_month_is_accepted() {
        ApiClient owner = household().owner();
        LocalDate lastMonth = today().minusMonths(1);
        LocalDate firstMonday =
                lastMonth
                        .withDayOfMonth(1)
                        .with(
                                java.time.temporal.TemporalAdjusters.nextOrSame(
                                        java.time.DayOfWeek.MONDAY));
        LocalDate paid = lastMonth.withDayOfMonth(26);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Truck loan","expectedAmount":"75.00",
                                         "startDate":"%s",
                                         "schedule":{"kind":"WEEKLY","dayOfWeek":"MONDAY"}}
                                        """
                                                .formatted(
                                                        lastMonth.withDayOfMonth(1).minusMonths(1)))
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Truck loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"5000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"75.00","billId":"%s"}
                                        """
                                                .formatted(
                                                        lastMonth.withDayOfMonth(1).minusMonths(1),
                                                        bill))
                                .stringField("id"));
        JsonNode preview =
                JSON.readTree(
                        owner.post(
                                        "/api/debts/" + debt + "/payments/preview",
                                        "{\"amount\":\"75.00\",\"paidDate\":\"%s\"}"
                                                .formatted(paid))
                                .body());
        assertThat(preview.get("billDatesDue").toString())
                .as("the preview offers the month's first Monday")
                .contains(firstMonday.toString());

        ApiResponse logged =
                owner.post(
                        "/api/debts/" + debt + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"75.00\",\"billDueDate\":\"%s\"}"
                                .formatted(paid, firstMonday));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT claimed_due_date FROM debt_payments WHERE id = ?",
                                LocalDate.class,
                                UUID.fromString(logged.stringField("id"))))
                .isEqualTo(firstMonday);
    }

    /** Paid by hand on the 3rd; the bank's row on the 19th is held back and asked about. */
    private JsonNode heldOnTheNineteenth(Loan loan, LocalDate due) {
        assertThat(byHand(loan, due.withDayOfMonth(3), "").status()).isEqualTo(201);
        assertThat(pull(loan, due).status()).isEqualTo(201);
        assertThat(payments(loan)).isEqualTo(1);
        JsonNode asks = claimAsks(loan);
        assertThat(asks).hasSize(1);
        return asks.get(0);
    }

    @Test
    void m2_yes_then_deleting_the_hand_payment_records_the_banks_payment_on_the_debt() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        BigDecimal checking = accountBalance(loan.owner(), loan.checking());
        JsonNode ask = heldOnTheNineteenth(loan, nineteenth());
        String yes = "/api/bill-matches/claims/" + ask.get("occurrenceId").asString() + "/yes";
        assertThat(
                        loan.owner()
                                .post(
                                        yes,
                                        "{\"paymentId\":\"%s\"}"
                                                .formatted(ask.get("paymentId").asString()))
                                .status())
                .isEqualTo(204);

        ApiResponse deleted =
                loan.owner()
                        .delete(
                                "/api/debts/"
                                        + loan.debt()
                                        + "/payments/"
                                        + ask.get("paymentId").asString());
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(204);

        assertThat(statusOn(loan, nineteenth())).isEqualTo("PAID");
        assertThat(payments(loan)).as("the bank's row is the payment now").isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ? AND"
                                        + " bill_occurrence_id = ?",
                                Long.class,
                                loan.debt(),
                                UUID.fromString(ask.get("occurrenceId").asString())))
                .isEqualTo(1);
        assertThat(balance(loan)).as("paid down once, by the bank's row").isLessThan(opening);
        assertThat(claimAsks(loan)).isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("only the bank's row took money out")
                .isEqualByComparingTo(checking.subtract(new BigDecimal("300")));
    }

    @Test
    void m2_deleting_the_hand_payment_before_answering_records_the_banks_payment() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        JsonNode ask = heldOnTheNineteenth(loan, nineteenth());
        ApiResponse deleted =
                loan.owner()
                        .delete(
                                "/api/debts/"
                                        + loan.debt()
                                        + "/payments/"
                                        + ask.get("paymentId").asString());
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(204);
        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isLessThan(opening);
        assertThat(claimAsks(loan)).isEmpty();

        // Undo of that is the payment's own delete; the bank's row still paid the bill.
        UUID recorded =
                jdbc.queryForObject(
                        "SELECT id FROM debt_payments WHERE debt_id = ?", UUID.class, loan.debt());
        assertThat(
                        loan.owner()
                                .delete("/api/debts/" + loan.debt() + "/payments/" + recorded)
                                .status())
                .isEqualTo(204);
        assertThat(payments(loan)).isZero();
        assertThat(balance(loan)).isEqualByComparingTo(opening);
        assertThat(statusOn(loan, nineteenth())).isEqualTo("PAID");
    }

    @Test
    void m3_a_question_months_old_is_still_asked() {
        LocalDate due = nineteenth().minusMonths(3);
        home = household();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID bill =
                UUID.fromString(
                        home.owner()
                                .post(
                                        "/api/bills",
                                        """
                                        {"name":"Mortgage","expectedAmount":"300.00",
                                         "startDate":"%s",
                                         "schedule":{"kind":"MONTHLY","dayOfMonth":19}}
                                        """
                                                .formatted(due.minusMonths(2)))
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        home.owner()
                                .post(
                                        "/api/debts",
                                        """
                                        {"name":"Mortgage","kind":"INSTALLMENT","type":"MORTGAGE",
                                         "balance":"10000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"300.00","billId":"%s"}
                                        """
                                                .formatted(due.minusMonths(2), bill))
                                .stringField("id"));
        assertThat(
                        home.owner()
                                .put(
                                        "/api/bills/" + bill + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"ALLY AUTO\"}]}")
                                .status())
                .isEqualTo(200);
        Loan loan = new Loan(home.owner(), checking, bill, debt);
        JsonNode ask = heldOnTheNineteenth(loan, due);
        assertThat(ask.get("dueDate").asString()).isEqualTo(due.toString());
    }

    @Test
    void l1_a_yes_that_waits_behind_a_no_is_a_409_and_claims_nothing() throws Exception {
        Loan loan = dueOnTheNineteenth();
        JsonNode ask = heldOnTheNineteenth(loan, nineteenth());
        UUID occurrence = UUID.fromString(ask.get("occurrenceId").asString());
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM debts WHERE id = ?", UUID.class, loan.debt());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        ApiResponse answered;
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "debts", loan.debt());
            Future<ApiResponse> yes =
                    pool.submit(
                            () ->
                                    loan.owner()
                                            .post(
                                                    "/api/bill-matches/claims/"
                                                            + occurrence
                                                            + "/yes",
                                                    "{\"paymentId\":\"%s\"}"
                                                            .formatted(
                                                                    ask.get("paymentId")
                                                                            .asString())));
            awaitABackendBlockedBy(gate);
            // Meanwhile No logs the bank's payment for that date and commits.
            try (PreparedStatement logged =
                    gate.prepareStatement(
                            """
                            INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,
                                                       interest, principal, balance_after,
                                                       provenance, bill_occurrence_id)
                            VALUES (?, ?, ?, ?, 300, 0, 300, 9400, 'USER_LOGGED', ?)
                            """)) {
                logged.setObject(1, UUID.randomUUID());
                logged.setObject(2, household);
                logged.setObject(3, loan.debt());
                logged.setObject(4, nineteenth());
                logged.setObject(5, occurrence);
                logged.executeUpdate();
            }
            gate.commit();
            answered = yes.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(answered.status()).as(answered.body()).isEqualTo(409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ? AND"
                                        + " claimed_due_date IS NOT NULL",
                                Long.class,
                                loan.debt()))
                .as("the hand payment claims nothing on top of No's payment")
                .isZero();
    }

    @Test
    void no_its_extra_on_the_log_form_lets_the_bank_row_pay_the_next_date_down_and_asks_nothing() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        BigDecimal checking = accountBalance(loan.owner(), loan.checking());
        LocalDate third = nineteenth().withDayOfMonth(3);
        assertThat(
                        byHand(
                                        loan,
                                        third,
                                        ",\"extraPayment\":true,\"billDueDate\":\"%s\""
                                                .formatted(nineteenth()))
                                .status())
                .as("an extra pays no bill date")
                .isEqualTo(400);
        ApiResponse extra = byHand(loan, third, ",\"extraPayment\":true");
        assertThat(extra.status()).as(extra.body()).isEqualTo(201);
        BigDecimal afterTheExtra = balance(loan);
        assertThat(afterTheExtra).isLessThan(opening);

        assertThat(pull(loan, nineteenth()).status()).isEqualTo(201);

        assertThat(statusOn(loan, nineteenth())).isEqualTo("PAID");
        assertThat(payments(loan))
                .as("the extra, and the regular payment the bank made")
                .isEqualTo(2);
        assertThat(balance(loan)).isLessThan(afterTheExtra);
        assertThat(claimAsks(loan)).as("the person already said it was extra").isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("the extra moved no money of checking's; the bank's row did")
                .isEqualByComparingTo(checking.subtract(new BigDecimal("300")));
    }

    // ----------------------------------- the review of 993b8a2f: a held date is never silent

    private static JsonNode heldAsks(Loan loan) {
        return JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("heldAsks");
    }

    private boolean held(UUID occurrence) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT debt_payment_held FROM bill_occurrences WHERE id = ?",
                        Boolean.class,
                        occurrence));
    }

    private long paymentsFor(UUID occurrence) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE bill_occurrence_id = ?",
                Long.class,
                occurrence);
    }

    private static ApiResponse deletePayment(Loan loan, String paymentId) {
        return loan.owner().delete("/api/debts/" + loan.debt() + "/payments/" + paymentId);
    }

    private ApiResponse correct(Loan loan, String paymentId, String fields) {
        String path = "/api/debts/" + loan.debt() + "/payments/" + paymentId;
        long version =
                jdbc.queryForObject(
                        "SELECT version FROM debt_payments WHERE id = ?::uuid",
                        Long.class,
                        paymentId);
        return loan.owner().patch(path, "{%s,\"version\":%d}".formatted(fields, version));
    }

    @Test
    void n1_a_bank_payment_deleted_once_never_comes_back() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        JsonNode ask = heldOnTheNineteenth(loan, nineteenth());
        UUID occurrence = UUID.fromString(ask.get("occurrenceId").asString());

        assertThat(deletePayment(loan, ask.get("paymentId").asString()).status()).isEqualTo(204);
        assertThat(payments(loan)).as("the bank's payment is recorded").isEqualTo(1);
        assertThat(held(occurrence)).as("and the hold is spent").isFalse();
        UUID recorded =
                jdbc.queryForObject(
                        "SELECT id FROM debt_payments WHERE debt_id = ?", UUID.class, loan.debt());

        // Its documented undo.
        assertThat(deletePayment(loan, recorded.toString()).status()).isEqualTo(204);
        assertThat(payments(loan)).isZero();
        assertThat(balance(loan)).isEqualByComparingTo(opening);
        assertThat(claimAsks(loan)).isEmpty();
        assertThat(heldAsks(loan)).as("the person took it off; nothing to ask").isEmpty();

        // Months later, an unrelated extra payment logged and deleted records nothing.
        ApiResponse extra = byHand(loan, nineteenth(), ",\"extraPayment\":true");
        assertThat(extra.status()).as(extra.body()).isEqualTo(201);
        assertThat(deletePayment(loan, extra.stringField("id")).status()).isEqualTo(204);
        assertThat(payments(loan)).as("the deleted payment never comes back").isZero();
        assertThat(balance(loan)).isEqualByComparingTo(opening);
        assertThat(statusOn(loan, nineteenth())).isEqualTo("PAID");
    }

    @Test
    void n2_moving_the_hand_payment_off_the_held_date_records_the_banks_payment() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        BigDecimal checking = accountBalance(loan.owner(), loan.checking());
        JsonNode ask = heldOnTheNineteenth(loan, nineteenth());
        UUID occurrence = UUID.fromString(ask.get("occurrenceId").asString());
        BigDecimal afterTheHandPayment = balance(loan);

        ApiResponse moved =
                correct(
                        loan,
                        ask.get("paymentId").asString(),
                        "\"paidDate\":\"%s\""
                                .formatted(nineteenth().withDayOfMonth(3).minusMonths(1)));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);

        assertThat(paymentsFor(occurrence))
                .as("the 19th is paid down by the bank's row")
                .isEqualTo(1);
        assertThat(payments(loan)).isEqualTo(2);
        assertThat(balance(loan)).isLessThan(afterTheHandPayment).isLessThan(opening);
        assertThat(held(occurrence)).isFalse();
        assertThat(claimAsks(loan)).isEmpty();
        assertThat(heldAsks(loan)).isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("only the bank's row took money out")
                .isEqualByComparingTo(checking.subtract(new BigDecimal("300")));
    }

    @Test
    void n2_counting_the_hand_payment_toward_a_planned_extra_records_the_banks_payment() {
        Loan loan = dueOnTheNineteenth();
        JsonNode ask = heldOnTheNineteenth(loan, nineteenth());
        UUID occurrence = UUID.fromString(ask.get("occurrenceId").asString());
        BigDecimal afterTheHandPayment = balance(loan);
        ApiResponse planned =
                loan.owner()
                        .post(
                                "/api/debt-plan/planned-extras",
                                "{\"debtId\":\"%s\",\"month\":\"%s\",\"amount\":\"300.00\"}"
                                        .formatted(
                                                loan.debt(),
                                                nineteenth().toString().substring(0, 7)));
        assertThat(planned.status()).as(planned.body()).isEqualTo(201);

        ApiResponse edited =
                correct(
                        loan,
                        ask.get("paymentId").asString(),
                        "\"plannedExtraId\":\"%s\"".formatted(planned.stringField("id")));
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);

        assertThat(paymentsFor(occurrence))
                .as("an extra is on top: the bank's row is the 19th's payment")
                .isEqualTo(1);
        assertThat(balance(loan)).isLessThan(afterTheHandPayment);
        assertThat(claimAsks(loan)).isEmpty();
        assertThat(heldAsks(loan)).isEmpty();
    }

    @Test
    void n3_mark_paid_on_an_out_of_range_row_holds_and_deleting_the_hand_payment_records_it() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        ApiResponse hand = byHand(loan, nineteenth().withDayOfMonth(3), "");
        assertThat(hand.status()).isEqualTo(201);
        // The escrow changed: the bank's row is above the bill's range, so Needs you asks.
        ApiResponse row =
                loan.owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-450.00\",\"payeeName\":\"ALLY AUTO PMT\"}"
                                        .formatted(loan.checking(), nineteenth()));
        assertThat(row.status()).isEqualTo(201);
        JsonNode asks = JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("asks");
        assertThat(asks).hasSize(1);
        assertThat(asks.get(0).get("reason").asString()).isEqualTo("OUT_OF_RANGE");

        ApiResponse marked =
                loan.owner()
                        .post(
                                "/api/bill-matches/"
                                        + asks.get(0).get("id").asString()
                                        + "/mark-paid",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}"
                                        .formatted(loan.bill(), nineteenth()));
        assertThat(marked.status()).as(marked.body()).isEqualTo(204);
        assertThat(statusOn(loan, nineteenth())).isEqualTo("PAID");
        assertThat(payments(loan)).as("the hand payment may be the 19th's").isEqualTo(1);
        JsonNode claim = claimAsks(loan);
        assertThat(claim).as("so the date is held and asked about").hasSize(1);
        UUID occurrence = UUID.fromString(claim.get(0).get("occurrenceId").asString());
        assertThat(held(occurrence)).isTrue();

        assertThat(deletePayment(loan, hand.stringField("id")).status()).isEqualTo(204);

        assertThat(paymentsFor(occurrence)).as("the bank's row pays the debt down").isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount FROM debt_payments WHERE bill_occurrence_id = ?",
                                BigDecimal.class,
                                occurrence))
                .isEqualByComparingTo("450.00");
        assertThat(balance(loan)).isLessThan(opening);
        assertThat(heldAsks(loan)).isEmpty();
    }

    /**
     * A held date no hand payment claims any more: the state a build before this one left when the
     * hand payment was deleted with its date not recorded (N1's third step), which every path now
     * records or refuses, and what a row also dating a payment of the debt leaves (N5). The hand
     * payment goes the way that build's delete took it, without the bank's being recorded. Returns
     * the question.
     */
    private JsonNode heldWithNothingToClaimIt(Loan loan) {
        JsonNode ask = heldOnTheNineteenth(loan, nineteenth());
        jdbc.update(
                "DELETE FROM debt_payments WHERE id = ?::uuid", ask.get("paymentId").asString());
        assertThat(payments(loan)).isZero();
        assertThat(claimAsks(loan)).isEmpty();
        JsonNode asks = heldAsks(loan);
        assertThat(asks).as("never silent").hasSize(1);
        assertThat(NeedsYouCounts.assertSummaryMatchesReads(loan.owner()).get("heldAsks").asLong())
                .isEqualTo(1);
        return asks.get(0);
    }

    @Test
    void the_held_question_yes_records_the_banks_payment_and_its_undo_takes_back_only_that() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        BigDecimal checking = accountBalance(loan.owner(), loan.checking());
        JsonNode ask = heldWithNothingToClaimIt(loan);
        assertThat(ask.get("debtName").asString()).isEqualTo("Mortgage");
        assertThat(new BigDecimal(ask.get("rowAmount").asString())).isEqualByComparingTo("300.00");
        assertThat(ask.get("rowDate").asString()).isEqualTo(nineteenth().toString());
        assertThat(balance(loan)).isEqualByComparingTo(opening);
        String record = "/api/bill-matches/held/" + ask.get("occurrenceId").asString() + "/record";

        assertThat(home.viewer().post(record, "{}").status()).isEqualTo(403);
        ApiResponse yes = loan.owner().post(record, "{}");
        assertThat(yes.status()).as(yes.body()).isEqualTo(200);
        assertThat(loan.owner().post(record, "{}").stringField("paymentId"))
                .as("the same answer again records nothing more")
                .isEqualTo(yes.stringField("paymentId"));

        assertThat(payments(loan)).isEqualTo(1);
        assertThat(balance(loan)).isLessThan(opening);
        assertThat(heldAsks(loan)).isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("recording it moved no money; the bank's row did")
                .isEqualByComparingTo(checking.subtract(new BigDecimal("300")));

        assertThat(deletePayment(loan, yes.stringField("paymentId")).status()).isEqualTo(204);
        assertThat(payments(loan)).isZero();
        assertThat(balance(loan)).isEqualByComparingTo(opening);
        assertThat(statusOn(loan, nineteenth()))
                .as("the bank's row still paid the bill")
                .isEqualTo("PAID");
        assertThat(heldAsks(loan)).as("the hold was spent: deleting it was the answer").isEmpty();
    }

    @Test
    void the_held_question_no_leaves_the_debt_as_it_is_and_is_not_asked_again() {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        JsonNode ask = heldWithNothingToClaimIt(loan);
        UUID occurrence = UUID.fromString(ask.get("occurrenceId").asString());
        String leave = "/api/bill-matches/held/" + occurrence + "/leave";

        assertThat(home.viewer().post(leave, "{}").status()).isEqualTo(403);
        assertThat(held(occurrence)).isTrue();
        assertThat(loan.owner().post(leave, "{}").status()).isEqualTo(204);
        assertThat(loan.owner().post(leave, "{}").status())
                .as("the same answer again")
                .isEqualTo(204);

        assertThat(held(occurrence)).isFalse();
        assertThat(payments(loan)).isZero();
        assertThat(balance(loan)).isEqualByComparingTo(opening);
        assertThat(heldAsks(loan)).isEmpty();
        assertThat(statusOn(loan, nineteenth())).isEqualTo("PAID");
        assertThat(
                        loan.owner()
                                .post("/api/bill-matches/held/" + occurrence + "/record", "{}")
                                .status())
                .as("no longer asked")
                .isEqualTo(409);
    }

    // ------------------------------------------- the security review of de30c0e5's follow-ups

    @Test
    void a_payment_naming_another_debts_held_date_is_a_400_and_that_debts_question_stays() {
        Loan mortgage = dueOnTheNineteenth();
        UUID occurrence =
                UUID.fromString(heldWithNothingToClaimIt(mortgage).get("occurrenceId").asString());
        Loan car = loanOnThe19th(home.owner(), mortgage.checking(), "Car loan", "CAPITAL AUTO");
        BigDecimal carOpening = balance(car);

        ApiResponse crossed =
                car.owner()
                        .post(
                                "/api/debts/" + car.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"billOccurrenceId\":\"%s\"}"
                                        .formatted(nineteenth(), occurrence));

        assertThat(crossed.status()).as(crossed.body()).isEqualTo(400);
        assertThat(crossed.stringField("code")).isEqualTo("validation-failed");
        assertThat(crossed.stringField("field")).isEqualTo("billOccurrenceId");
        assertThat(payments(car)).isZero();
        assertThat(balance(car)).isEqualByComparingTo(carOpening);
        assertThat(held(occurrence)).as("the mortgage's hold is not spent").isTrue();
        assertThat(heldAsks(mortgage)).as("and its question is still asked").hasSize(1);
    }

    @Test
    void a_hand_payment_moved_onto_a_date_its_bill_already_paid_is_a_409_until_confirmed() {
        Loan loan = dueOnTheNineteenth();
        // Paid by hand in last month's window, so it claims last month's date; then the bank's row
        // pays this month's 19th down by itself.
        LocalDate lastMonth = last19Th().plusDays(3);
        ApiResponse hand = byHand(loan, lastMonth, "");
        assertThat(hand.status()).as(hand.body()).isEqualTo(201);
        assertThat(pull(loan, nineteenth()).status()).isEqualTo(201);
        assertThat(payments(loan)).as("the bank's row paid the 19th down").isEqualTo(2);
        BigDecimal before = balance(loan);
        BigDecimal checking = accountBalance(loan.owner(), loan.checking());
        String id = hand.stringField("id");
        LocalDate eighteenth = nineteenth().minusDays(1);

        ApiResponse moved = correct(loan, id, "\"paidDate\":\"%s\"".formatted(eighteenth));

        assertThat(moved.status()).as(moved.body()).isEqualTo(409);
        assertThat(moved.stringField("code")).isEqualTo("debt-already-paid-this-month");
        assertThat(moved.body()).contains("\"dueDate\":\"" + nineteenth() + "\"");
        assertThat(balance(loan)).as("nothing moved").isEqualByComparingTo(before);
        assertThat(paidDateOf(id)).isEqualTo(lastMonth);

        ApiResponse confirmed =
                correct(
                        loan,
                        id,
                        "\"paidDate\":\"%s\",\"confirmSecondPayment\":true".formatted(eighteenth));

        assertThat(confirmed.status()).as(confirmed.body()).isEqualTo(200);
        assertThat(paidDateOf(id)).isEqualTo(eighteenth);
        // Its claim on last month's date cannot be paid from the 18th, so it is decided again from
        // the new date, once (ADR-0086, decision 14): the 19th is the bank's, so it claims none.
        assertThat(
                        jdbc.queryForMap(
                                "SELECT claimed_due_date, claim_decided FROM debt_payments"
                                        + " WHERE id = ?::uuid",
                                id))
                .containsEntry("claimed_due_date", null)
                .containsEntry("claim_decided", true);
        assertThat(payments(loan)).as("the person said it is another payment").isEqualTo(2);
        // Moved into a month whose interest the bank's payment already carries, it is principal
        // only (ADR-0043): the debt can only be lower, never paid down a third time.
        assertThat(balance(loan)).isLessThanOrEqualTo(before);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("a correction moves no money")
                .isEqualByComparingTo(checking);
    }

    private LocalDate paidDateOf(String paymentId) {
        return jdbc.queryForObject(
                "SELECT paid_date FROM debt_payments WHERE id = ?::uuid",
                LocalDate.class,
                paymentId);
    }

    @Test
    void n4_a_mark_committed_while_a_delete_waits_for_the_debt_is_a_409_and_the_retry_records_it()
            throws Exception {
        Loan loan = dueOnTheNineteenth();
        ApiResponse hand = byHand(loan, nineteenth(), "");
        assertThat(hand.status()).isEqualTo(201);
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM debts WHERE id = ?", UUID.class, loan.debt());
        // The 19th has a row of its own, still due, so the delete reads it (as an entity) while
        // working out which held rows to lock, before the debt's lock.
        UUID occurrence = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,
                                              expected_amount, status)
                VALUES (?, ?, ?, ?, ?, 300.0000, 'DUE')
                """,
                occurrence,
                household,
                loan.bill(),
                nineteenth().withDayOfMonth(1),
                nineteenth());
        UUID row =
                createTransaction(
                        loan.owner(), loan.checking(), nineteenth().toString(), "-300.00", null);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        ApiResponse deleted;
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "debts", loan.debt());
            Future<ApiResponse> deleting =
                    pool.submit(() -> deletePayment(loan, hand.stringField("id")));
            awaitABackendBlockedBy(gate);
            // Meanwhile an automatic mark pays the 19th with the row, holding the pay-down back for
            // the hand payment, and commits: what the delete must now see under the debt's lock.
            try (PreparedStatement marked =
                    gate.prepareStatement(
                            """
                            UPDATE bill_occurrences
                               SET status = 'PAID', status_source = 'AUTO_MATCHED',
                                   actual_amount = 300.0000, paid_date = ?, transaction_id = ?,
                                   debt_payment_held = true
                             WHERE id = ?
                            """)) {
                marked.setObject(1, nineteenth());
                marked.setObject(2, row);
                marked.setObject(3, occurrence);
                marked.executeUpdate();
            }
            gate.commit();
            deleted = deleting.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(409);
        assertThat(deleted.stringField("code")).isEqualTo("record-busy");
        assertThat(payments(loan)).as("the hand payment stays").isEqualTo(1);

        // Tried again, the row is locked first, and the bank's payment is recorded (M2).
        assertThat(deletePayment(loan, hand.stringField("id")).status()).isEqualTo(204);
        assertThat(paymentsFor(occurrence)).isEqualTo(1);
        assertThat(held(occurrence)).isFalse();
    }

    @Test
    void the_held_questions_answers_need_their_csrf_token() {
        Loan loan = dueOnTheNineteenth();
        UUID occurrence =
                UUID.fromString(heldWithNothingToClaimIt(loan).get("occurrenceId").asString());
        ApiClient forged = loan.owner().withoutCsrfToken();

        ApiResponse record = forged.post("/api/bill-matches/held/" + occurrence + "/record", "{}");
        ApiResponse leave = forged.post("/api/bill-matches/held/" + occurrence + "/leave", "{}");

        assertThat(record.status()).isEqualTo(403);
        assertThat(record.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(leave.status()).isEqualTo(403);
        assertThat(leave.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(payments(loan)).isZero();
        assertThat(held(occurrence)).isTrue();
        assertThat(heldAsks(loan)).as("still asked").hasSize(1);
    }

    @Test
    void the_held_questions_record_racing_a_hand_payment_on_its_date_pays_the_debt_down_once()
            throws Exception {
        Loan loan = dueOnTheNineteenth();
        BigDecimal opening = balance(loan);
        String record =
                "/api/bill-matches/held/"
                        + heldWithNothingToClaimIt(loan).get("occurrenceId").asString()
                        + "/record";
        ExecutorService pool = Executors.newFixedThreadPool(2);
        ApiResponse recorded;
        ApiResponse typed;
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "debts", loan.debt());
            // Both wait for the debt's lock: Record holding the bank's row, the hand payment not.
            Future<ApiResponse> recording = pool.submit(() -> home.owner().post(record, "{}"));
            Future<ApiResponse> byHandToo =
                    pool.submit(
                            () ->
                                    home.member()
                                            .post(
                                                    "/api/debts/" + loan.debt() + "/payments",
                                                    "{\"paidDate\":\"%s\",\"amount\":\"300.00\"}"
                                                            .formatted(nineteenth())));
            awaitBackendsBlockedBy(gate, 2);
            gate.commit();
            recorded = recording.get(30, TimeUnit.SECONDS);
            typed = byHandToo.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        if (recorded.status() == 200) {
            // Record won: the hand payment is M1's question, not a second pay-down.
            assertThat(typed.status()).as(typed.body()).isEqualTo(409);
            assertThat(typed.stringField("code")).isEqualTo("debt-already-paid-this-month");
        } else {
            // The hand payment won and claims the date: the held question is no longer asked.
            assertThat(typed.status()).as(typed.body()).isEqualTo(201);
            assertThat(recorded.status()).as(recorded.body()).isEqualTo(409);
        }
        assertThat(payments(loan)).as("one of them, never both").isEqualTo(1);
        assertThat(balance(loan)).isLessThan(opening);
        assertThat(heldAsks(loan)).isEmpty();
    }
}
