package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.MoneyMovements.Consumer;
import com.budgetowl.api.MoneyMovements.MoneyAction;
import com.budgetowl.api.MoneyMovements.Undo;
import com.budgetowl.bank.service.BankRowsWritten;
import com.budgetowl.billmatch.service.BillAutoMark;
import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every way money moves × everything that should notice it, then undo (#176).
 *
 * <p>One rich household, built through the API before each row: checking, savings, a card in the
 * debt plan, a mortgage with its bill and statement name, a car loan with no bill, a paycheck, a
 * goal kept in savings, an envelope, a planned extra and an investment. Each row of {@link
 * MoneyMovements#ACTIONS} is done to it, every {@link Consumer} is read before and after, and the
 * row's table says what each must show. Undo must then put every consumer back.
 *
 * <p>The clock is stopped on a Friday in August 2026, the day after the bill and the paycheck were
 * due, so every date is the same on every run.
 */
@Import(ReportTestBase.ReportClock.class)
class MoneyMovementMatrixIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    static final LocalDate TODAY = LocalDate.of(2026, 8, 21);
    static final LocalDate DUE = TODAY.minusDays(1);
    static final YearMonth MONTH = YearMonth.from(TODAY);

    @Autowired private ReportTestBase.MovableClock clock;
    @Autowired private NetWorthHistoryJob history;
    @Autowired private BillAutoMark autoMark;
    @Autowired private com.budgetowl.bankpair.service.BankPairService pairs;
    @Autowired private com.budgetowl.debt.service.BillClaims claims;
    @Autowired private com.budgetowl.debt.persistence.DebtRepository debts;

    private Rich world;

    static Stream<MoneyAction> actions() {
        return MoneyMovements.ACTIONS.stream();
    }

    @BeforeEach
    void buildTheRichHousehold() {
        // Members are invited at the real time (an invitation's expiry is the database's now()),
        // then the household's own day is the stopped one.
        clock.moveTo(Instant.now());
        Household household = seedHousehold();
        clock.moveTo(Instant.parse("2026-08-21T12:00:00Z"));
        world = new Rich(household);
        world.build();
    }

    /**
     * What a row does to the mortgage, worked out by hand from what the row does and written out
     * here, never read from the code under test (round 3 on 6645e877): how many payments it adds to
     * the loan and what they add up to. A row not named adds none. The balance then moves the same
     * way.
     */
    record LoanChange(int payments, String paid) {}

    static final Map<String, LoanChange> MORTGAGE =
            Map.ofEntries(
                    // The matcher marks the date paid, and the loan is paid by itself (#176).
                    Map.entry(
                            "a typed row named like the mortgage bill marks it paid",
                            new LoanChange(1, "1800.00")),
                    Map.entry(
                            "a synced row named like the mortgage bill marks it paid",
                            new LoanChange(1, "1800.00")),
                    // "No, this is another one": the bank's payment is logged.
                    Map.entry(
                            "an early hand payment, then the bank's row: answered No",
                            new LoanChange(1, "1800.00")),
                    Map.entry(
                            "a held bank payment nothing claims: Record it, Yes",
                            new LoanChange(1, "1800.00")),
                    // A fill is only filled: the person's tick decided the loan.
                    Map.entry(
                            "a typed row fills a bill already ticked paid by hand",
                            new LoanChange(0, "0")),
                    Map.entry(
                            "Needs you's Mark paid on an out-of-range row",
                            new LoanChange(1, "1750.00")),
                    // The payment is rebuilt at the new amount: still one, $50 more.
                    Map.entry(
                            "the same bill marked paid again at a corrected amount",
                            new LoanChange(0, "50.00")),
                    Map.entry(
                            "the row a bill's Mark paid recorded, edited in Transactions",
                            new LoanChange(0, "50.00")),
                    // Logged on the loan, then the bill un-paid: the person's payment stays.
                    Map.entry(
                            "a person's own payment survives its bill being un-paid",
                            new LoanChange(1, "1800.00")),
                    Map.entry(
                            "a logged mortgage payment's amount corrected",
                            new LoanChange(0, "100.00")),
                    Map.entry(
                            "Mark paid, Paid from checking, the debt box ticked",
                            new LoanChange(1, "1800.00")),
                    Map.entry(
                            "a typed row matched to the mortgage bill, debt box ticked",
                            new LoanChange(1, "1800.00")),
                    // The typed payment claims this month's date, which the row's own date claims:
                    // the same real payment, so nothing more.
                    Map.entry(
                            "a payment typed on the mortgage, then its bank row linked to next"
                                    + " month's date, the box left out",
                            new LoanChange(0, "0")),
                    // The tick recorded its own row, so this month's date is that row's: the bank
                    // row is another real payment and pays the loan for next month.
                    Map.entry(
                            "the mortgage ticked paid with the debt box, then its bank row linked"
                                    + " to next month's date, the box ticked",
                            new LoanChange(1, "1800.00")),
                    Map.entry(
                            "a typed row linked to the mortgage bill from Transactions, the debt"
                                    + " box left out as the phone sent it",
                            new LoanChange(1, "1800.00")),
                    Map.entry(
                            "a typed row linked to the mortgage bill from Transactions, the debt"
                                    + " box said no",
                            new LoanChange(0, "0")),
                    Map.entry(
                            "Log a payment on the mortgage, taken out of checking",
                            new LoanChange(1, "1800.00")));

    @ParameterizedTest(name = "{0}")
    @MethodSource("actions")
    void every_consumer_sees_it_and_undo_restores_it(MoneyAction action) {
        action.prepare().run(world);
        Map<Consumer, Map<String, String>> before = snapshot();
        LoanState loanBefore = mortgage();

        Map<Consumer, Map<String, String>> identitiesBefore = identities();
        Undo undo = action.perform().run(world);
        Map<Consumer, Map<String, String>> after = snapshot();

        List<String> failures = new ArrayList<>();
        for (Consumer consumer : Consumer.values()) {
            for (String failure :
                    action.expects()
                            .get(consumer)
                            .failures(before.get(consumer), after.get(consumer))) {
                failures.add(consumer + ": " + failure);
            }
        }
        assertThat(failures).as("what each consumer saw after: " + action).isEmpty();
        theMortgageAsWorkedOut(action, loanBefore);
        loansFollowTheirBills(action);

        undo.run(world);
        Map<Consumer, Map<String, String>> undone = snapshot();
        List<String> left = new ArrayList<>();
        for (Consumer consumer : Consumer.values()) {
            if (!action.undoLeaves().containsKey(consumer)
                    && !before.get(consumer).equals(undone.get(consumer))) {
                left.add(consumer + ": " + before.get(consumer) + " -> " + undone.get(consumer));
            }
        }
        assertThat(left).as("what undo left behind: " + action).isEmpty();
        // Finer than the figures (#176 review, L8): undo puts back the very payments and bill
        // dates there were, not others that happen to add up the same.
        Map<Consumer, Map<String, String>> identitiesUndone = identities();
        List<String> replaced = new ArrayList<>();
        for (Consumer consumer : identitiesBefore.keySet()) {
            if (!action.undoLeaves().containsKey(consumer)
                    && !action.undoRebuilds().containsKey(consumer)
                    && !identitiesBefore.get(consumer).equals(identitiesUndone.get(consumer))) {
                replaced.add(
                        consumer
                                + ": "
                                + identitiesBefore.get(consumer)
                                + " -> "
                                + identitiesUndone.get(consumer));
            }
        }
        assertThat(replaced).as("what undo replaced: " + action).isEmpty();
    }

    /**
     * The invariant behind the Tesla loan (0.8.2, ADR-0086's amendment), after every row: never two
     * payments on the loan for one bill date or one bank row. Never none is the oracle's ({@link
     * #theMortgageAsWorkedOut}), which reads only what the row added.
     */
    private record LoanState(int payments, java.math.BigDecimal paid, java.math.BigDecimal owed) {}

    private LoanState mortgage() {
        Map<String, Object> found =
                jdbc.queryForMap(
                        "SELECT count(*) AS n, coalesce(sum(amount), 0) AS paid FROM debt_payments"
                                + " WHERE debt_id = ?",
                        world.id("Mortgage"));
        return new LoanState(
                ((Number) found.get("n")).intValue(),
                (java.math.BigDecimal) found.get("paid"),
                new java.math.BigDecimal(
                        world.owner()
                                .get("/api/debts/" + world.id("Mortgage"))
                                .stringField("balance")));
    }

    /**
     * Never none and never two, against the oracle above: the payments the row added to the loan,
     * their sum, and the balance that follows from them. Reads only the ledger, never the rule.
     */
    private void theMortgageAsWorkedOut(MoneyAction action, LoanState before) {
        LoanChange expected = MORTGAGE.getOrDefault(action.name(), new LoanChange(0, "0"));
        LoanState after = mortgage();
        assertThat(after.payments() - before.payments())
                .as("payments the row added to the mortgage, after: " + action)
                .isEqualTo(expected.payments());
        java.math.BigDecimal added = after.paid().subtract(before.paid());
        assertThat(added)
                .as("what they add up to, after: " + action)
                .isEqualByComparingTo(expected.paid());
        // Lower when more was paid, higher when less, the same when nothing changed: what of a
        // payment is principal is the debt's own arithmetic, not the rule's.
        assertThat(after.owed().compareTo(before.owed()))
                .as("the mortgage balance, after: " + action)
                .isEqualTo(-added.signum());
    }

    private void loansFollowTheirBills(MoneyAction action) {
        assertThat(
                        jdbc.queryForList(
                                """
                                SELECT bill_occurrence_id FROM debt_payments
                                 WHERE household_id = ? AND bill_occurrence_id IS NOT NULL
                                 GROUP BY bill_occurrence_id HAVING count(*) > 1
                                """,
                                world.householdId()))
                .as("a bill date paid down twice, after: " + action)
                .isEmpty();
        // One bank row pays one date down, never two (the security review of e4fd48dc, L4).
        assertThat(
                        jdbc.queryForList(
                                """
                                SELECT plan_link_transaction_id FROM debt_payments
                                 WHERE household_id = ? AND plan_link_transaction_id IS NOT NULL
                                   AND bill_occurrence_id IS NOT NULL
                                 GROUP BY plan_link_transaction_id
                                HAVING count(DISTINCT bill_occurrence_id) > 1
                                """,
                                world.householdId()))
                .as("one bank row paying down two bill dates, after: " + action)
                .isEmpty();
        assertThat(oneRealPaymentClaimedTwice())
                .as("one real payment on the loan twice, after: " + action)
                .isEmpty();
    }

    /**
     * A payment typed on the loan and one a bank row's link logged that claim the same bill date:
     * one real payment on the loan twice (L4; M1's row linked to a date it is not near, after the
     * payment was typed). The row's own date says which date it pays, by {@code BillClaims}.
     */
    private List<String> oneRealPaymentClaimedTwice() {
        UUID household = world.householdId();
        Map<String, List<String>> claimed = new HashMap<>();
        for (Map<String, Object> typed :
                jdbc.queryForList(
                        """
                        SELECT debt_id, paid_date, claimed_due_date FROM debt_payments
                         WHERE household_id = ? AND bill_occurrence_id IS NULL
                           AND plan_link_transaction_id IS NULL AND planned_extra_id IS NULL
                           AND NOT extra_payment
                        """,
                        household)) {
            Object explicit = typed.get("claimed_due_date");
            claimedBy(
                    claimed,
                    household,
                    (UUID) typed.get("debt_id"),
                    ((java.sql.Date) typed.get("paid_date")).toLocalDate(),
                    explicit == null ? null : ((java.sql.Date) explicit).toLocalDate(),
                    "typed");
        }
        for (Map<String, Object> linked :
                jdbc.queryForList(
                        """
                        SELECT p.debt_id, t.date, t.id AS row_id FROM debt_payments p
                          JOIN transactions t ON t.id = p.plan_link_transaction_id
                          JOIN bill_occurrences o ON o.id = p.bill_occurrence_id
                         WHERE p.household_id = ? AND NOT p.recorded_transaction
                           AND NOT o.recorded_transaction
                        """,
                        household)) {
            // A row claims the date its own date claims, never one another row holds: a tick that
            // recorded its own row is that row's real payment (round 3 on 6645e877).
            UUID debtId = (UUID) linked.get("debt_id");
            debts.findByIdAndHouseholdId(debtId, household)
                    .flatMap(
                            debt ->
                                    claims.claimedDueForRow(
                                            household,
                                            debt,
                                            ((java.sql.Date) linked.get("date")).toLocalDate(),
                                            (UUID) linked.get("row_id")))
                    .ifPresent(
                            due ->
                                    claimed.computeIfAbsent(
                                                    debtId + " " + due, key -> new ArrayList<>())
                                            .add("linked"));
        }
        // A tick with the debt box on (re-review of 75c911d6): tied to its date, naming no bank
        // row, or the row the tick recorded itself.
        for (Map<String, Object> ticked :
                jdbc.queryForList(
                        """
                        SELECT p.debt_id, o.due_date FROM debt_payments p
                          JOIN bill_occurrences o ON o.id = p.bill_occurrence_id
                         WHERE p.household_id = ?
                           AND (p.plan_link_transaction_id IS NULL OR o.recorded_transaction)
                        """,
                        household)) {
            claimed.computeIfAbsent(
                            ticked.get("debt_id")
                                    + " "
                                    + ((java.sql.Date) ticked.get("due_date")).toLocalDate(),
                            key -> new ArrayList<>())
                    .add("typed");
        }
        List<String> twice = new ArrayList<>();
        claimed.forEach(
                (date, kinds) -> {
                    if (kinds.contains("typed") && kinds.contains("linked")) {
                        twice.add(date);
                    }
                });
        return twice;
    }

    private void claimedBy(
            Map<String, List<String>> claimed,
            UUID household,
            UUID debtId,
            LocalDate paidDate,
            LocalDate explicit,
            String kind) {
        debts.findByIdAndHouseholdId(debtId, household)
                .flatMap(debt -> claims.claimedDue(household, debt, paidDate, explicit, false))
                .ifPresent(
                        due ->
                                claimed.computeIfAbsent(
                                                debtId + " " + due, key -> new ArrayList<>())
                                        .add(kind));
    }

    /**
     * Who is who, for undo only: each debt's payments by id, and each bill date of the month with
     * its status, paid date and paying row. Not part of the table, whose figures say what moved.
     */
    private Map<Consumer, Map<String, String>> identities() {
        Map<Consumer, Map<String, String>> found = new EnumMap<>(Consumer.class);
        Map<String, String> payments = new TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        """
                        SELECT d.name, string_agg(p.id::text, ',' ORDER BY p.id) AS ids
                          FROM debt_payments p JOIN debts d ON d.id = p.debt_id
                         WHERE p.household_id = ?
                         GROUP BY d.name
                        """,
                        world.householdId())) {
            payments.put((String) row.get("name"), (String) row.get("ids"));
        }
        found.put(Consumer.DEBT, payments);
        Map<String, String> dates = new TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        """
                        SELECT b.name, o.due_date, o.status, o.paid_date, o.transaction_id
                          FROM bill_occurrences o JOIN bills b ON b.id = o.bill_id
                         WHERE o.household_id = ? AND o.status <> 'DUE'
                        """,
                        world.householdId())) {
            dates.put(
                    row.get("name") + " " + row.get("due_date"),
                    row.get("status")
                            + " "
                            + row.get("paid_date")
                            + " "
                            + row.get("transaction_id"));
        }
        found.put(Consumer.BILL, dates);
        return found;
    }

    // ------------------------------------------------------------------------------ consumers

    /** Every consumer's figures, with the caches brought up to date as the job would. */
    private Map<Consumer, Map<String, String>> snapshot() {
        history.runDueWork();
        ApiClient owner = world.owner();
        Map<Consumer, Map<String, String>> seen = new EnumMap<>(Consumer.class);
        Map<String, String> accounts =
                list(get(owner, "/api/accounts"), "/content", "name", "balance");
        // What the card still owes on its purchases (#176, G2): a card payment pays them.
        accounts.put(
                "Visa.unpaidTotal",
                text(get(owner, "/api/accounts/" + world.id("Visa") + "/card").get("unpaidTotal")));
        seen.put(Consumer.ACCOUNT, accounts);
        Map<String, String> debts = new TreeMap<>();
        JsonNode debtList = get(owner, "/api/debts");
        debts.putAll(list(debtList, "/debts", "name", "balance"));
        debts.putAll(list(debtList, "/debts", "name", "paymentCount"));
        seen.put(Consumer.DEBT, debts);
        seen.put(
                Consumer.PLANNED_EXTRA,
                list(
                        get(owner, "/api/debt-plan/planned-extras?month=" + MONTH),
                        "/content",
                        "debtName",
                        "remaining"));
        seen.put(Consumer.BILL, bills());
        seen.put(Consumer.PAYCHECK, paychecks());
        seen.put(Consumer.GOAL, list(get(owner, "/api/goals"), "/content", "name", "saved"));
        seen.put(
                Consumer.ENVELOPE,
                list(get(owner, "/api/envelopes?period=" + MONTH), "/content", "name", "spent"));
        seen.put(
                Consumer.BUDGET_LEFT,
                fields(
                        get(owner, "/api/periods/" + MONTH + "/summary"),
                        "left",
                        "notInPlan",
                        "billsOutstanding",
                        "income"));
        JsonNode plan = get(owner, "/api/debt-plan");
        Map<String, String> planner = new TreeMap<>();
        planner.put("debtFreeMonth", text(plan.at("/currencies/0/selected/debtFreeMonth")));
        planner.put("owed", text(plan.at("/currencies/0/owed")));
        seen.put(Consumer.PLANNER, planner);
        JsonNode planHistory = get(owner, "/api/debt-plan/history");
        Map<String, String> paidDown = list(planHistory, "/paidByMonth", "month", "paid");
        JsonNode owedOn = planHistory.get("points");
        paidDown.put(
                "owed",
                owedOn.isEmpty() ? null : text(owedOn.get(owedOn.size() - 1).get("balance")));
        seen.put(Consumer.DEBT_PLAN_HISTORY, paidDown);
        Map<String, String> worth = fields(get(owner, "/api/net-worth"), "netWorth", "debts");
        JsonNode points = get(owner, "/api/net-worth/history").get("points");
        worth.put("history", text(points.get(points.size() - 1).get("netWorth")));
        seen.put(Consumer.NET_WORTH, worth);
        seen.put(
                Consumer.REPORTS,
                fields(
                        get(
                                        owner,
                                        "/api/reports/income-and-spending?from="
                                                + MONTH
                                                + "&to="
                                                + MONTH)
                                .at("/currencies/0/totals"),
                        "income",
                        "spending",
                        "uncategorisedIn",
                        "uncategorisedOut"));
        seen.put(Consumer.CHECK_IN, checkIn(get(owner, "/api/check-ins/current")));
        JsonNode inbox = get(owner, "/api/bill-matches");
        Map<String, String> needsYou = new TreeMap<>();
        needsYou.put("asks", text(inbox.get("asksTotal")));
        needsYou.put("marked", Integer.toString(inbox.get("marked").size()));
        seen.put(Consumer.NEEDS_YOU, needsYou);
        return seen;
    }

    /** Each bill's occurrence this month: its status, amount and whether a row pays it. */
    private Map<String, String> bills() {
        Map<String, String> found = new TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        """
                        SELECT b.name, o.status, o.actual_amount, o.transaction_id,
                               o.recorded_transaction
                          FROM bill_occurrences o JOIN bills b ON b.id = o.bill_id
                         WHERE o.due_date BETWEEN ? AND ?
                        """,
                        MONTH.atDay(1),
                        MONTH.atEndOfMonth())) {
            String paidBy =
                    row.get("transaction_id") == null
                            ? "none"
                            : Boolean.TRUE.equals(row.get("recorded_transaction"))
                                    ? "recorded"
                                    : "linked";
            String status = (String) row.get("status");
            if ("DUE".equals(status)) {
                // A due date with nothing recorded reads as no occurrence at all.
                continue;
            }
            found.put(
                    (String) row.get("name"),
                    status + " " + row.get("actual_amount") + " " + paidBy);
        }
        return found;
    }

    private Map<String, String> paychecks() {
        Map<String, String> found = new TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        """
                        SELECT s.name, r.received_amount, r.transaction_id, r.recorded_transaction
                          FROM income_receipts r JOIN income_sources s ON s.id = r.income_source_id
                         WHERE r.pay_date BETWEEN ? AND ?
                        """,
                        MONTH.atDay(1),
                        MONTH.atEndOfMonth())) {
            String paidBy =
                    row.get("transaction_id") == null
                            ? "none"
                            : Boolean.TRUE.equals(row.get("recorded_transaction"))
                                    ? "recorded"
                                    : "linked";
            found.put((String) row.get("name"), row.get("received_amount") + " " + paidBy);
        }
        return found;
    }

    /** What the week's check-in asks about, and which paychecks it counts as received. */
    private static Map<String, String> checkIn(JsonNode week) {
        Map<String, String> asked = new TreeMap<>();
        for (JsonNode step : week.get("steps")) {
            for (JsonNode item : step.path("items")) {
                // By what it is about, not by its key: a key carries ids that differ every run. An
                // item about nothing named is counted by its kind.
                if (item.hasNonNull("billName")) {
                    asked.put("bill." + text(item.get("billName")), text(item.get("kind")));
                } else if (item.hasNonNull("payeeName")) {
                    asked.put("row." + text(item.get("payeeName")), text(item.get("kind")));
                } else {
                    asked.merge(text(item.get("kind")), "1", MoneyMovementMatrixIT::plusOne);
                }
            }
            for (JsonNode paycheck : step.path("income")) {
                asked.put("income." + text(paycheck.get("name")), text(paycheck.get("received")));
            }
        }
        return asked;
    }

    private static String plusOne(String count, String one) {
        return Integer.toString(Integer.parseInt(count) + Integer.parseInt(one));
    }

    private static JsonNode get(ApiClient client, String path) {
        ApiResponse response = client.get(path);
        assertThat(response.status()).as(path + ": " + response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static Map<String, String> list(
            JsonNode body, String pointer, String keyField, String valueField) {
        Map<String, String> found = new TreeMap<>();
        for (JsonNode each : body.at(pointer)) {
            found.put(text(each.get(keyField)) + "." + valueField, text(each.get(valueField)));
        }
        return found;
    }

    private static Map<String, String> fields(JsonNode body, String... names) {
        Map<String, String> found = new TreeMap<>();
        for (String name : names) {
            found.put(name, text(body.get(name)));
        }
        return found;
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
    }

    // -------------------------------------------------------------------------------- the world

    /** The rich household, and what the rows ask of the test. */
    private final class Rich implements MoneyMovements.World {

        private final Household household;
        private final Map<String, UUID> ids = new HashMap<>();
        private int synced;

        Rich(Household household) {
            this.household = household;
        }

        UUID householdId() {
            return jdbc.queryForObject(
                    "SELECT household_id FROM accounts WHERE id = ?", UUID.class, id("Checking"));
        }

        void build() {
            ApiClient o = owner();
            ids.put("Checking", account("Checking", "CHECKING", "5000.00"));
            ids.put("Savings", account("Savings", "SAVINGS", "1000.00"));
            ids.put("Visa", account("Visa", "CREDIT_CARD", "0.00"));
            // A purchase on the card first: a card owing nothing has no terms to solve.
            typed("Visa", "-300.00", "Grocer");
            ids.put(
                    "Visa debt",
                    created(
                            o.post(
                                    "/api/accounts/" + id("Visa") + "/debt",
                                    "{\"minimumPayment\":\"25.00\",\"apr\":\"20\"}")));
            ids.put(
                    "Mortgage bill",
                    created(
                            o.post(
                                    "/api/bills",
                                    """
                                    {"name":"Mortgage","expectedAmount":"1800.00",
                                     "schedule":{"kind":"MONTHLY","dayOfMonth":%d},
                                     "paidFromAccountId":"%s"}
                                    """
                                            .formatted(DUE.getDayOfMonth(), id("Checking")))));
            ok(
                    o.put(
                            "/api/bills/" + id("Mortgage bill") + "/statement-names",
                            "{\"names\":[{\"matchText\":\"MORTGAGE PMT\"}]}"),
                    200);
            ids.put(
                    "Mortgage",
                    created(
                            o.post(
                                    "/api/debts",
                                    """
                                    {"name":"Mortgage","kind":"INSTALLMENT","type":"MORTGAGE",
                                     "balance":"200000.00","balanceDate":"%s","apr":"6",
                                     "minimumPayment":"1800.00","billId":"%s"}
                                    """
                                            .formatted(MONTH.atDay(1), id("Mortgage bill")))));
            ids.put(
                    "Car loan",
                    created(
                            o.post(
                                    "/api/debts",
                                    """
                                    {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                     "balance":"10000.00","balanceDate":"%s","apr":"5",
                                     "minimumPayment":"300.00"}
                                    """
                                            .formatted(MONTH.atDay(1)))));
            ids.put(
                    "Acme",
                    created(
                            o.post(
                                    "/api/income",
                                    """
                                    {"name":"Acme","amount":"3000.00",
                                     "schedule":{"kind":"MONTHLY","dayOfMonth":%d},
                                     "accountId":"%s"}
                                    """
                                            .formatted(DUE.getDayOfMonth(), id("Checking")))));
            ids.put(
                    "Holiday",
                    created(
                            o.post(
                                    "/api/goals",
                                    "{\"name\":\"Holiday\",\"targetAmount\":\"6000.00\","
                                            + "\"accountId\":\""
                                            + id("Savings")
                                            + "\"}")));
            ids.put(
                    "Groceries",
                    created(
                            o.post(
                                    "/api/envelopes",
                                    "{\"name\":\"Groceries\",\"period\":\"%s\",\"amount\":\"400.00\"}"
                                            .formatted(MONTH))));
            ids.put(
                    "Mortgage extra",
                    created(
                            o.post(
                                    "/api/debt-plan/planned-extras",
                                    "{\"month\":\"%s\",\"amount\":\"500.00\",\"debtId\":\"%s\"}"
                                            .formatted(MONTH, id("Mortgage")))));
            ids.put(
                    "Visa extra",
                    created(
                            o.post(
                                    "/api/debt-plan/planned-extras",
                                    "{\"month\":\"%s\",\"amount\":\"200.00\",\"debtId\":\"%s\"}"
                                            .formatted(MONTH, id("Visa debt")))));
            ids.put(
                    "Robo",
                    created(
                            o.post(
                                    "/api/assets",
                                    "{\"name\":\"Robo\",\"kind\":\"INVESTMENT\",\"valuation\":"
                                            + "\"MANUAL\",\"currency\":\"GBP\",\"value\":\"1000.00\","
                                            + "\"valueAsOf\":\""
                                            + MONTH.atDay(1)
                                            + "\"}")));
        }

        private UUID account(String name, String type, String opening) {
            return created(
                    owner().post(
                                    "/api/accounts",
                                    """
                                    {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s"}
                                    """
                                            .formatted(name, type, opening)));
        }

        private UUID created(ApiResponse response) {
            return UUID.fromString(ok(response, 201).stringField("id"));
        }

        @Override
        public ApiClient owner() {
            return household.owner();
        }

        @Override
        public JdbcTemplate jdbc() {
            return jdbc;
        }

        @Override
        public UUID id(String name) {
            UUID id = ids.get(name);
            if (id == null) {
                throw new AssertionError("the rich household has no " + name);
            }
            return id;
        }

        @Override
        public String due() {
            return DUE.toString();
        }

        @Override
        public String today() {
            return TODAY.toString();
        }

        @Override
        public UUID typed(String account, String amount, String payee) {
            return created(
                    owner().post(
                                    "/api/transactions",
                                    """
                                    {"accountId":"%s","date":"%s","amount":"%s","payeeName":"%s"}
                                    """
                                            .formatted(id(account), DUE, amount, payee)));
        }

        @Override
        public UUID synced(String account, String amount, String payee) {
            UUID household =
                    jdbc.queryForObject(
                            "SELECT household_id FROM accounts WHERE id = ?",
                            UUID.class,
                            id(account));
            UUID payeeId =
                    jdbc
                            .query(
                                    "SELECT id FROM payees WHERE household_id = ? AND name = ?",
                                    (row, index) -> row.getObject(1, UUID.class),
                                    household,
                                    payee)
                            .stream()
                            .findFirst()
                            .orElseGet(
                                    () -> {
                                        UUID made = UUID.randomUUID();
                                        jdbc.update(
                                                "INSERT INTO payees (id, household_id, name)"
                                                        + " VALUES (?, ?, ?)",
                                                made,
                                                household,
                                                payee);
                                        return made;
                                    });
            UUID row = UUID.randomUUID();
            jdbc.update(
                    """
                    INSERT INTO transactions (id, household_id, account_id, date, amount, payee_id,
                                              status, external_id)
                    VALUES (?, ?, ?, ?, CAST(? AS numeric), ?, 'CLEARED', ?)
                    """,
                    row,
                    household,
                    id(account),
                    DUE,
                    amount,
                    payeeId,
                    "sfin1:" + String.format("%064d", ++synced));
            // The sync's own path (#176 review, F2): the writer's event, which waits for pairing,
            // then pairing, then the bill matcher, as BankSyncService runs them.
            autoMark.onSynced(new BankRowsWritten(household, List.of(row), true));
            UUID owner =
                    jdbc.queryForObject(
                            "SELECT user_id FROM household_members WHERE household_id = ?"
                                    + " AND role = 'OWNER' ORDER BY created_at LIMIT 1",
                            UUID.class,
                            household);
            pairs.afterSync(household, null, owner);
            autoMark.afterPairing(household, List.of(row));
            return row;
        }

        @Override
        public ApiResponse ok(ApiResponse response, int... status) {
            int[] wanted = status.length == 0 ? new int[] {200} : status;
            for (int each : wanted) {
                if (response.status() == each) {
                    return response;
                }
            }
            throw new AssertionError(
                    "expected " + java.util.Arrays.toString(wanted) + ": " + response.body());
        }
    }
}
