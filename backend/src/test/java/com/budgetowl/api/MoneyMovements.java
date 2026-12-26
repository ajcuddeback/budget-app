package com.budgetowl.api;

import static com.budgetowl.api.MoneyExpectation.becomes;
import static com.budgetowl.api.MoneyExpectation.changes;
import static com.budgetowl.api.MoneyExpectation.delta;
import static com.budgetowl.api.MoneyExpectation.lower;
import static com.budgetowl.api.MoneyExpectation.moves;
import static com.budgetowl.api.MoneyExpectation.unchanged;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Every way money moves, and what every consumer of it must see (#176): the table {@code
 * MoneyMovementMatrixIT} runs and {@code MoneyMovementCoverageTest} holds complete.
 *
 * <p>Each row is one action a person (or an automation) takes on the rich household {@code
 * MoneyMovementMatrixIT} builds, and states, for <b>every</b> {@link Consumer}, what it sees: a row
 * that leaves a consumer out does not build. Undo then puts every consumer back as it was, unless
 * the row says why one stays.
 *
 * <p>The rows were first written as the code behaved (#176's audit, on 0.8.0), then each gap's
 * expectation was flipped in the change that closed it, so the history of this file is the list of
 * gaps closing. Card rows still state today's behaviour; they are marked for #176's phase 2 or
 * #172.
 */
public final class MoneyMovements {

    private MoneyMovements() {}

    /** Everything that notices money moving. */
    public enum Consumer {
        ACCOUNT,
        DEBT,
        PLANNED_EXTRA,
        BILL,
        PAYCHECK,
        GOAL,
        ENVELOPE,
        BUDGET_LEFT,
        PLANNER,
        DEBT_PLAN_HISTORY,
        NET_WORTH,
        REPORTS,
        CHECK_IN,
        NEEDS_YOU
    }

    /** The household the rows act on, and the few things every row needs from the test. */
    public interface World {

        ApiClient owner();

        JdbcTemplate jdbc();

        /** An id by the name the fixture gave it: an account, debt, bill, income, goal, asset. */
        UUID id(String name);

        /** The bill's (and paycheck's) date this month, which has just passed. */
        String due();

        /** Today, as the household's clock has it. */
        String today();

        /** A row typed in Transactions, as a person types it. */
        UUID typed(String account, String amount, String payee);

        /** A row a bank sync wrote, and the matcher deciding it as the sync does. */
        UUID synced(String account, String amount, String payee);

        /** The response, after checking its status. */
        ApiResponse ok(ApiResponse response, int... status);
    }

    /** Takes an action back. */
    @FunctionalInterface
    public interface Undo {
        void run(World world);
    }

    /** Does an action, answering how to take it back. */
    @FunctionalInterface
    public interface Perform {
        Undo run(World world);
    }

    /**
     * One row of the matrix.
     *
     * @param covers the service methods this action is how a person reaches (the coverage guard's
     *     names, {@code Class#method}); its undo's count too
     * @param gap the gap a row's expectation documents and closes, or null
     * @param prepare what the row needs done first, before the "before" picture
     * @param undoLeaves consumers its undo does not put back, each with why
     */
    public record MoneyAction(
            String name,
            Set<String> covers,
            String gap,
            Perform prepare,
            Perform perform,
            Map<Consumer, MoneyExpectation> expects,
            Map<Consumer, String> undoLeaves) {

        @Override
        public String toString() {
            return gap == null ? name : name + " (" + gap + ")";
        }
    }

    /** Builds a row, and refuses to build one that leaves a consumer unstated. */
    public static final class Row {

        private final String name;
        private final Set<String> covers = new LinkedHashSet<>();
        private String gap;
        private Perform prepare = world -> world2 -> {};
        private Perform perform;
        private final Map<Consumer, MoneyExpectation> expects = new EnumMap<>(Consumer.class);
        private final Map<Consumer, String> undoLeaves = new EnumMap<>(Consumer.class);

        private Row(String name) {
            this.name = name;
        }

        public Row covers(String... names) {
            covers.addAll(List.of(names));
            return this;
        }

        public Row gap(String text) {
            this.gap = text;
            return this;
        }

        public Row prepare(Perform step) {
            this.prepare = step;
            return this;
        }

        public Row perform(Perform step) {
            this.perform = step;
            return this;
        }

        public Row expect(Consumer consumer, MoneyExpectation expectation) {
            if (expects.put(consumer, expectation) != null) {
                throw new IllegalStateException(name + " states " + consumer + " twice");
            }
            return this;
        }

        public Row undoLeaves(Consumer consumer, String why) {
            undoLeaves.put(consumer, why);
            return this;
        }

        MoneyAction build() {
            Set<Consumer> missing = new TreeSet<>(Set.of(Consumer.values()));
            missing.removeAll(expects.keySet());
            if (!missing.isEmpty()) {
                throw new IllegalStateException(name + " leaves " + missing + " unstated");
            }
            return new MoneyAction(
                    name,
                    Set.copyOf(covers),
                    gap,
                    prepare,
                    Objects.requireNonNull(perform, "perform"),
                    Collections.unmodifiableMap(new EnumMap<>(expects)),
                    Collections.unmodifiableMap(new EnumMap<>(undoLeaves)));
        }
    }

    static Row row(String name) {
        return new Row(name);
    }

    /** {@code Class#method}, the name the coverage guard and the rows share. */
    public static String nameOf(String owner, String method) {
        return owner + "#" + method;
    }

    /**
     * Writes the guard finds that move no money, each with why. A write that moves money does not
     * belong here: it gets a row.
     */
    public static final Map<String, String> NOT_MONEY = notMoney();

    private static Map<String, String> notMoney() {
        Map<String, String> reasons = new LinkedHashMap<>();
        reasons.put(
                "TransactionService#recategorise",
                "files a row under a category: the amount, date and account cannot change");
        reasons.put("RuleService#apply", "categorises rows by a rule; no amount, date or account");
        reasons.put("RuleService#undo", "takes back what RuleService#apply categorised");
        reasons.put("TagService#delete", "removes a tag from rows; touches only their version");
        reasons.put("TagService#merge", "re-tags rows; touches only their version");
        reasons.put(
                "BankMatchService#answer",
                "Same one keeps one of two copies of a movement the bank already holds once"
                        + " (bank-connections.md rule 28); BankMatchIT owns its money checks");
        reasons.put(
                "DebtService#confirmBalance",
                "a statement's balance: re-anchors what a debt owes, moves no account");
        return Collections.unmodifiableMap(reasons);
    }

    /** Every name the table accounts for: the rows' and the writes that move no money. */
    public static Set<String> named() {
        Set<String> names = new TreeSet<>(NOT_MONEY.keySet());
        names.addAll(COVERED_BY_THEIR_OWN_IT.keySet());
        for (MoneyAction action : ACTIONS) {
            names.addAll(action.covers());
        }
        return names;
    }

    // ------------------------------------------------------------------------------------ rows

    private static final String CHECKING = "Checking.balance";
    private static final String SAVINGS = "Savings.balance";
    private static final String VISA = "Visa.balance";
    private static final String MORTGAGE = "Mortgage.balance";
    private static final String MORTGAGE_PAYMENTS = "Mortgage.paymentCount";
    private static final String CAR_LOAN = "Car loan.balance";
    private static final String CAR_LOAN_PAYMENTS = "Car loan.paymentCount";
    private static final String MORTGAGE_EXTRA = "Mortgage.remaining";
    private static final String MORTGAGE_BILL = "Mortgage";
    private static final String PAYCHECK = "Acme";
    private static final String HOLIDAY = "Holiday.saved";
    private static final String GROCERIES = "Groceries.spent";

    /** A bill paid as expected, out of checking: what every row that pays the mortgage shows. */
    private static Row paysTheMortgageBill(Row row) {
        return row.expect(Consumer.PLANNED_EXTRA, unchanged())
                .expect(Consumer.PAYCHECK, unchanged())
                .expect(Consumer.GOAL, unchanged())
                .expect(Consumer.ENVELOPE, unchanged());
    }

    /** The rows. Built once; a row that leaves a consumer unstated fails here, at class load. */
    public static final List<MoneyAction> ACTIONS =
            List.of(
                    paysTheMortgageBill(
                                    row("a typed row named like the mortgage bill marks it paid")
                                            .gap("G1")
                                            .covers(
                                                    "TransactionService#create",
                                                    "BillAutoMark#onCreated",
                                                    "PlanLinkAutoAttach#onCreated",
                                                    "BillService#releaseTransaction",
                                                    "DebtPaymentService#deleteLoggedForOccurrence",
                                                    "TransactionService#delete")
                                            .perform(
                                                    world -> {
                                                        UUID row =
                                                                world.typed(
                                                                        "Checking",
                                                                        "-1800.00",
                                                                        "MORTGAGE PMT");
                                                        return undo -> {
                                                            undoTheMark(undo, row);
                                                            deleteRow(undo, row);
                                                        };
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            .expect(
                                    Consumer.DEBT,
                                    moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1800.0000 linked")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("billsOutstanding", "-1800")))
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(becomes("row.MORTGAGE PMT", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, moves(delta("marked", "1")))
                            .build(),
                    paysTheMortgageBill(
                                    row("a synced row named like the mortgage bill marks it paid")
                                            .gap("G1")
                                            .covers("BillAutoMark#onSynced")
                                            .perform(
                                                    world -> {
                                                        UUID row =
                                                                world.synced(
                                                                        "Checking",
                                                                        "-1800.00",
                                                                        "MORTGAGE PMT");
                                                        return undo -> {
                                                            undoTheMark(undo, row);
                                                            deleteRow(undo, row);
                                                        };
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            .expect(
                                    Consumer.DEBT,
                                    moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1800.0000 linked")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("billsOutstanding", "-1800")))
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(becomes("row.MORTGAGE PMT", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, moves(delta("marked", "1")))
                            .build(),
                    paysTheMortgageBill(
                                    row("a typed row fills a bill already ticked paid by hand")
                                            .covers(
                                                    "BillService#record",
                                                    "BillService#unfillTransaction")
                                            .prepare(
                                                    world -> {
                                                        world.ok(
                                                                world.owner()
                                                                        .put(
                                                                                occurrence(world),
                                                                                "{\"status\":\"PAID\","
                                                                                        + "\"actualAmount\":\"1800.00\"}"));
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        UUID row =
                                                                world.typed(
                                                                        "Checking",
                                                                        "-1800.00",
                                                                        "MORTGAGE PMT");
                                                        return undo -> {
                                                            undoTheMark(undo, row);
                                                            deleteRow(undo, row);
                                                        };
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            // Filled, not marked: whether the debt was paid then is the person's.
                            .expect(Consumer.DEBT, unchanged())
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1800.0000 linked")))
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "-1800"), delta("history", "-1800")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(becomes("row.MORTGAGE PMT", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, moves(delta("marked", "1")))
                            .build(),
                    paysTheMortgageBill(
                                    row("Needs you's Mark paid on an out-of-range row")
                                            .gap("G1")
                                            .covers("BillService#attachTransaction")
                                            .perform(
                                                    world -> {
                                                        UUID row =
                                                                world.typed(
                                                                        "Checking",
                                                                        "-1750.00",
                                                                        "MORTGAGE PMT");
                                                        String item = outcomeOf(world, row);
                                                        world.ok(
                                                                world.owner()
                                                                        .post(
                                                                                "/api/bill-matches/"
                                                                                        + item
                                                                                        + "/mark-paid",
                                                                                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Mortgage bill"),
                                                                                                world
                                                                                                        .due())),
                                                                204);
                                                        return undo -> {
                                                            unpay(undo);
                                                            deleteRow(undo, row);
                                                        };
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1750")))
                            .expect(
                                    Consumer.DEBT,
                                    moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1750.0000 linked")))
                            .expect(
                                    Consumer.BUDGET_LEFT,
                                    moves(changes("billsOutstanding"), delta("left", "50")))
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1750")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(becomes("row.MORTGAGE PMT", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("Mark paid, Paid from checking, the debt box ticked")
                                            .covers(
                                                    "BillService#forget",
                                                    "TransactionService#recordSpending",
                                                    "TransactionService#deleteRecorded",
                                                    "DebtPaymentService#logForPlanLink")
                                            .perform(
                                                    world -> {
                                                        markPaidFromChecking(world, "1800.00");
                                                        return undo ->
                                                                undo.ok(
                                                                        undo.owner()
                                                                                .delete(
                                                                                        occurrence(
                                                                                                undo)),
                                                                        204);
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            .expect(
                                    Consumer.DEBT,
                                    moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1800.0000 recorded")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("billsOutstanding", "-1800")))
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(Consumer.CHECK_IN, moves(becomes("row.Mortgage", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("the same bill marked paid again at a corrected amount")
                                            .covers(
                                                    "DebtPaymentService#deleteLoggedByLinking",
                                                    "TransactionService#amendRecorded")
                                            .prepare(
                                                    world -> {
                                                        markPaidFromChecking(world, "1800.00");
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        markPaidFromChecking(world, "1850.00");
                                                        return undo ->
                                                                markPaidFromChecking(
                                                                        undo, "1800.00");
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-50")))
                            .expect(Consumer.DEBT, moves(lower(MORTGAGE)))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1850.0000 recorded")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("left", "-50")))
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(Consumer.NET_WORTH, moves(lower("debts")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "50")))
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("the row a bill's Mark paid recorded, edited in Transactions")
                                            .gap("G5")
                                            .covers(
                                                    "TransactionService#update",
                                                    "DebtPaymentService#on",
                                                    "BillService#on")
                                            .prepare(
                                                    world -> {
                                                        markPaidFromChecking(world, "1800.00");
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        UUID row = billRow(world);
                                                        editAmount(world, row, "-1850.00");
                                                        return undo ->
                                                                editAmount(undo, row, "-1800.00");
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-50")))
                            .expect(Consumer.DEBT, moves(delta(MORTGAGE, "-50")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1850.0000 recorded")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("left", "-50")))
                            .expect(Consumer.PLANNER, moves(delta("owed", "-50")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(Consumer.NET_WORTH, moves(delta("debts", "-50")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "50")))
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("a typed row matched to the mortgage bill, debt box ticked")
                                            .perform(
                                                    world -> {
                                                        UUID row =
                                                                world.typed(
                                                                        "Checking",
                                                                        "-1800.00",
                                                                        "Halifax");
                                                        world.ok(
                                                                world.owner()
                                                                        .post(
                                                                                "/api/transactions/"
                                                                                        + row
                                                                                        + "/plan-link",
                                                                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Mortgage bill"),
                                                                                                world
                                                                                                        .due())));
                                                        return undo -> {
                                                            undo.ok(
                                                                    undo.owner()
                                                                            .delete(
                                                                                    "/api/transactions/"
                                                                                            + row
                                                                                            + "/plan-link"),
                                                                    204);
                                                            deleteRow(undo, row);
                                                        };
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            .expect(
                                    Consumer.DEBT,
                                    moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1800.0000 linked")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("billsOutstanding", "-1800")))
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(Consumer.CHECK_IN, moves(becomes("row.Halifax", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("Log a payment on the mortgage, taken out of checking")
                                            .gap("G8")
                                            .covers(
                                                    "DebtPaymentService#log",
                                                    "DebtPaymentService#delete",
                                                    "TransactionService#recordSpendingLocked",
                                                    "TransactionService#deleteRecordedUnlessSettled")
                                            .perform(
                                                    world -> {
                                                        UUID payment = logMortgagePayment(world);
                                                        return undo ->
                                                                undo.ok(
                                                                        undo.owner()
                                                                                .delete(
                                                                                        "/api/debts/"
                                                                                                + undo
                                                                                                        .id(
                                                                                                                "Mortgage")
                                                                                                + "/payments/"
                                                                                                + payment),
                                                                        204);
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            .expect(
                                    Consumer.DEBT,
                                    moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1800.0000 linked")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("billsOutstanding", "-1800")))
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(Consumer.CHECK_IN, moves(becomes("row.Mortgage", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("a logged mortgage payment's amount corrected")
                                            .covers(
                                                    "DebtPaymentService#correct",
                                                    "TransactionService#amendRecordedConservatively")
                                            .prepare(
                                                    world -> {
                                                        logMortgagePayment(world);
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        correctMortgagePayment(world, "1900.00");
                                                        return undo ->
                                                                correctMortgagePayment(
                                                                        undo, "1800.00");
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-100")))
                            .expect(Consumer.DEBT, moves(delta(MORTGAGE, "-100")))
                            .expect(
                                    Consumer.BILL,
                                    moves(becomes(MORTGAGE_BILL, "PAID 1900.0000 linked")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("left", "-100")))
                            .expect(Consumer.PLANNER, moves(delta("owed", "-100")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(Consumer.NET_WORTH, moves(delta("debts", "-100")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "100")))
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    row("the mortgage held at checking, refused: only a card holds a debt")
                            .gap("G6")
                            .perform(
                                    world -> {
                                        refuseToHoldTheMortgageAt(
                                                world, world.id("Checking").toString());
                                        return undo -> {};
                                    })
                            .expect(Consumer.ACCOUNT, unchanged())
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(Consumer.NET_WORTH, unchanged())
                            .expect(Consumer.REPORTS, unchanged())
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    row("a typed paycheck deposit")
                            .gap("AG1")
                            .perform(
                                    world -> {
                                        UUID row =
                                                world.typed("Checking", "3000.00", "ACME PAYROLL");
                                        return undo -> deleteRow(undo, row);
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "3000")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            // #176 AG1: the deposit arrives, and the paycheck stays expected.
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "3000"), delta("history", "3000")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedIn", "3000")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(becomes("row.ACME PAYROLL", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    row("a paycheck received, its deposit recorded")
                            .covers(
                                    "TransactionService#recordDeposit",
                                    "TransactionService#recordDepositLocked")
                            .perform(
                                    world -> {
                                        receive(world, "{\"recordDeposit\":true}");
                                        return undo ->
                                                undo.ok(undo.owner().delete(paycheck(undo)), 204);
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "3000")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(
                                    Consumer.PAYCHECK,
                                    moves(becomes(PAYCHECK, "3000.0000 recorded")))
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "3000"), delta("history", "3000")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedIn", "3000")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(
                                            becomes("income.Acme", "true"),
                                            becomes("row.Acme", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    row("a received paycheck's amount corrected")
                            .covers("TransactionService#amendRecordedDeposit")
                            .prepare(
                                    world -> {
                                        receive(world, "{\"recordDeposit\":true}");
                                        return undo -> {};
                                    })
                            .perform(
                                    world -> {
                                        receive(
                                                world,
                                                "{\"recordDeposit\":true,\"receivedAmount\":\"3100.00\"}");
                                        return undo ->
                                                receive(
                                                        undo,
                                                        "{\"recordDeposit\":true,\"receivedAmount\":\"3000.00\"}");
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "100")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(
                                    Consumer.PAYCHECK,
                                    moves(becomes(PAYCHECK, "3100.0000 recorded")))
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(
                                    Consumer.BUDGET_LEFT,
                                    moves(delta("income", "100"), delta("left", "100")))
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "100"), delta("history", "100")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedIn", "100")))
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    movesNoMoneyAnywhereElse(
                                    row("Move money from checking to savings")
                                            .covers(
                                                    "TransferService#create",
                                                    "TransferService#delete")
                                            .perform(
                                                    world -> {
                                                        UUID group =
                                                                transfer(
                                                                        world, "Savings", "200.00",
                                                                        "");
                                                        return undo -> deleteTransfer(undo, group);
                                                    }))
                            .expect(
                                    Consumer.ACCOUNT,
                                    moves(delta(CHECKING, "-200"), delta(SAVINGS, "200")))
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .build(),
                    movesNoMoneyAnywhereElse(
                                    row("a transfer's amount corrected")
                                            .covers("TransferService#update")
                                            .perform(
                                                    world -> {
                                                        UUID group =
                                                                transfer(
                                                                        world, "Savings", "200.00",
                                                                        "");
                                                        editTransfer(world, group, "250.00");
                                                        return undo -> deleteTransfer(undo, group);
                                                    }))
                            .expect(
                                    Consumer.ACCOUNT,
                                    moves(delta(CHECKING, "-250"), delta(SAVINGS, "250")))
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .build(),
                    row("two typed rows paired as one transfer")
                            .covers(
                                    "PairingService#pair",
                                    "TransferService#pair",
                                    "TransferService#split")
                            .prepare(
                                    world -> {
                                        world.typed("Checking", "-150.00", "To savings");
                                        world.typed("Savings", "150.00", "From checking");
                                        return undo -> {};
                                    })
                            .perform(
                                    world -> {
                                        UUID group = pairTheTwoRows(world);
                                        return undo -> splitTransfer(undo, group);
                                    })
                            .expect(Consumer.ACCOUNT, unchanged())
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(
                                    Consumer.BUDGET_LEFT,
                                    moves(changes("notInPlan"), delta("left", "150")))
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(Consumer.NET_WORTH, unchanged())
                            .expect(
                                    Consumer.REPORTS,
                                    moves(
                                            delta("uncategorisedIn", "-150"),
                                            delta("uncategorisedOut", "-150")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(
                                            becomes("row.To savings", null),
                                            becomes("row.From checking", null)))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .undoLeaves(
                                    Consumer.CHECK_IN,
                                    "a pair clears its rows' payees and splitting it does not put"
                                            + " them back (TransferService.asLeg)")
                            .build(),
                    row("money set aside for the goal, from checking")
                            .covers("GoalService#contribute")
                            .perform(
                                    world -> {
                                        UUID contribution =
                                                created(
                                                        world,
                                                        world.owner()
                                                                .post(
                                                                        "/api/goals/"
                                                                                + world.id(
                                                                                        "Holiday")
                                                                                + "/contributions",
                                                                        "{\"amount\":\"100.00\",\"date\":\"%s\",\"fromAccountId\":\"%s\"}"
                                                                                .formatted(
                                                                                        world
                                                                                                .today(),
                                                                                        world.id(
                                                                                                "Checking"))));
                                        return undo ->
                                                undo.ok(
                                                        undo.owner()
                                                                .delete(
                                                                        "/api/goals/"
                                                                                + undo.id("Holiday")
                                                                                + "/contributions/"
                                                                                + contribution),
                                                        204);
                                    })
                            .expect(
                                    Consumer.ACCOUNT,
                                    moves(delta(CHECKING, "-100"), delta(SAVINGS, "100")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, moves(delta(HOLIDAY, "100")))
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, moves(delta("left", "-100")))
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(Consumer.NET_WORTH, unchanged())
                            .expect(Consumer.REPORTS, unchanged())
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    movesNoMoneyAnywhereElse(
                                    row("Move money to savings, counted toward the goal")
                                            .covers("GoalService#recordTransferToward")
                                            .perform(
                                                    world -> {
                                                        UUID group =
                                                                transfer(
                                                                        world,
                                                                        "Savings",
                                                                        "100.00",
                                                                        ",\"goalId\":\""
                                                                                + world.id(
                                                                                        "Holiday")
                                                                                + "\"");
                                                        return undo -> deleteTransfer(undo, group);
                                                    }))
                            .expect(
                                    Consumer.ACCOUNT,
                                    moves(delta(CHECKING, "-100"), delta(SAVINGS, "100")))
                            .expect(Consumer.GOAL, moves(delta(HOLIDAY, "100")))
                            .expect(Consumer.BUDGET_LEFT, moves(delta("left", "-100")))
                            .build(),
                    row("a grocery shop logged in its envelope, paid with checking")
                            .covers("TransactionService#createForOwner")
                            .perform(
                                    world -> {
                                        UUID entry =
                                                created(
                                                        world,
                                                        world.owner()
                                                                .post(
                                                                        "/api/envelopes/"
                                                                                + world.id(
                                                                                        "Groceries")
                                                                                + "/entries",
                                                                        "{\"amount\":\"40.00\",\"date\":\"%s\",\"paidFromAccountId\":\"%s\"}"
                                                                                .formatted(
                                                                                        world.due(),
                                                                                        world.id(
                                                                                                "Checking"))));
                                        return undo ->
                                                undo.ok(
                                                        undo.owner()
                                                                .delete(
                                                                        "/api/envelopes/"
                                                                                + undo.id(
                                                                                        "Groceries")
                                                                                + "/entries/"
                                                                                + entry),
                                                        204);
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-40")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, moves(delta(GROCERIES, "40")))
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "-40"), delta("history", "-40")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "40")))
                            .expect(Consumer.CHECK_IN, moves(delta("CATEGORIZE", "1")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    // #172: card payments and planned extras.
                    cardRow(
                                    row("Pay a card, from checking")
                                            .covers("CardPaymentService#pay")
                                            .perform(
                                                    world -> {
                                                        UUID group = payTheCard(world);
                                                        return undo -> deleteTransfer(undo, group);
                                                    }))
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .build(),
                    // #172: card payments and planned extras.
                    cardRow(
                                    row("Pay from: one card purchase paid from checking")
                                            .covers("CardService#pay")
                                            .perform(
                                                    world -> {
                                                        UUID group = payTheGrocerItem(world);
                                                        return undo -> deleteTransfer(undo, group);
                                                    }))
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .build(),
                    // #172: a card payment counts toward the card's planned extra.
                    cardRow(
                                    row("Pay a card, counted toward the card's planned extra")
                                            .perform(
                                                    world -> {
                                                        UUID group = payTheCardCounted(world);
                                                        return undo -> deleteTransfer(undo, group);
                                                    }))
                            .expect(Consumer.PLANNED_EXTRA, moves(delta("Visa.remaining", "-200")))
                            .build(),
                    // #176 phase 2 (G2): Move money into a card settles nothing.
                    cardRow(
                                    row("Move money from checking into the card")
                                            .gap("G2")
                                            .perform(
                                                    world -> {
                                                        UUID group =
                                                                transfer(
                                                                        world, "Visa", "300.00",
                                                                        "");
                                                        return undo -> deleteTransfer(undo, group);
                                                    }))
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .build(),
                    row("interest charged on the card")
                            .covers("CardService#charge")
                            .perform(
                                    world -> {
                                        UUID row =
                                                created(
                                                        world,
                                                        world.owner()
                                                                .post(
                                                                        "/api/accounts/"
                                                                                + world.id("Visa")
                                                                                + "/card-charges",
                                                                        "{\"kind\":\"INTEREST\",\"amount\":\"4.85\",\"date\":\"%s\"}"
                                                                                .formatted(
                                                                                        world
                                                                                                .due())));
                                        return undo -> deleteRow(undo, row);
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(VISA, "-4.85")))
                            .expect(Consumer.DEBT, moves(delta(VISA, "4.85")))
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, moves(delta("owed", "4.85")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "-4.85"), delta("history", "-4.85")))
                            .expect(Consumer.REPORTS, moves(delta("spending", "4.85")))
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    row("cash back on the card")
                            .covers("CardCashBackService#record", "CardCashBackService#remove")
                            .perform(
                                    world -> {
                                        UUID cashBack =
                                                created(
                                                        world,
                                                        world.owner()
                                                                .post(
                                                                        "/api/accounts/"
                                                                                + world.id("Visa")
                                                                                + "/cash-back",
                                                                        "{\"amount\":\"10.00\",\"date\":\"%s\"}"
                                                                                .formatted(
                                                                                        world
                                                                                                .due())));
                                        return undo ->
                                                undo.ok(
                                                        undo.owner()
                                                                .delete(
                                                                        "/api/accounts/"
                                                                                + undo.id("Visa")
                                                                                + "/cash-back/"
                                                                                + cashBack),
                                                        204);
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(VISA, "10")))
                            .expect(Consumer.DEBT, moves(delta(VISA, "-10")))
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, moves(delta("owed", "-10")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "10"), delta("history", "10")))
                            .expect(Consumer.REPORTS, moves(delta("income", "10")))
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    row("Use the bank's balance on checking")
                            .covers("BalanceCorrectionService#record")
                            .perform(
                                    world -> {
                                        UUID row =
                                                created(
                                                        world,
                                                        world.owner()
                                                                .post(
                                                                        "/api/accounts/"
                                                                                + world.id(
                                                                                        "Checking")
                                                                                + "/balance-corrections",
                                                                        "{\"statedBalance\":\"4900.00\"}"));
                                        return undo -> deleteRow(undo, row);
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-100")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "-100"), delta("history", "-100")))
                            .expect(Consumer.REPORTS, unchanged())
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    row("money moved from checking into the investment")
                            .covers("InvestmentMoveService#record")
                            .perform(
                                    world -> {
                                        UUID move =
                                                created(
                                                        world,
                                                        world.owner()
                                                                .post(
                                                                        "/api/assets/"
                                                                                + world.id("Robo")
                                                                                + "/moves",
                                                                        "{\"kind\":\"CONTRIBUTION\",\"accountId\":\"%s\",\"amount\":\"250.00\",\"date\":\"%s\"}"
                                                                                .formatted(
                                                                                        world.id(
                                                                                                "Checking"),
                                                                                        world
                                                                                                .due())));
                                        return undo ->
                                                undo.ok(
                                                        undo.owner()
                                                                .delete(
                                                                        "/api/assets/"
                                                                                + undo.id("Robo")
                                                                                + "/moves/"
                                                                                + move),
                                                        204);
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-250")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, unchanged())
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(Consumer.BUDGET_LEFT, moves(delta("left", "-250")))
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(Consumer.NET_WORTH, unchanged())
                            .expect(Consumer.REPORTS, unchanged())
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build());

    /**
     * A write the weekly check-in makes when it is completed: a multi-step wizard, so its consumers
     * are stated by the check-in's own ITs, named here (#176 follow-up: a matrix row).
     */
    public static final Map<String, String> COVERED_BY_THEIR_OWN_IT =
            Map.of(
                    "CardPaymentExtras#answer",
                    "CardExtraBankIT: the answer to a synced card payment's question (#172)",
                    "CardPaymentExtras#stopCounting",
                    "CardExtraIT: stop counting a payment the bank question counted (#172)",
                    "BillService#recordFromCheckIn",
                    "CheckInMarkPaidIT",
                    "DebtPaymentService#logFromCheckIn",
                    "CheckInSurplusRecordedIT",
                    "GoalService#contributeFromCheckIn",
                    "CheckInSurplusRecordedIT");

    /**
     * A movement between two of the household's own accounts: nothing else moves, but what the
     * month sets aside may (a goal's), so each row states the budget itself.
     */
    private static Row movesNoMoneyAnywhereElse(Row row) {
        return row.expect(Consumer.DEBT, unchanged())
                .expect(Consumer.PLANNED_EXTRA, unchanged())
                .expect(Consumer.BILL, unchanged())
                .expect(Consumer.PAYCHECK, unchanged())
                .expect(Consumer.ENVELOPE, unchanged())
                .expect(Consumer.PLANNER, unchanged())
                .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                .expect(Consumer.NET_WORTH, unchanged())
                .expect(Consumer.REPORTS, unchanged())
                .expect(Consumer.CHECK_IN, unchanged())
                .expect(Consumer.NEEDS_YOU, unchanged());
    }

    /**
     * 300 out of checking and into the card in the plan: the card's purchase is paid. Whether it
     * counts toward the card's planned extra (#172) each row states.
     */
    private static Row cardRow(Row row) {
        return row.expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-300"), delta(VISA, "300")))
                .expect(Consumer.DEBT, moves(delta(VISA, "-300"), delta("Visa.paymentCount", "1")))
                .expect(Consumer.BILL, unchanged())
                .expect(Consumer.PAYCHECK, unchanged())
                .expect(Consumer.GOAL, unchanged())
                .expect(Consumer.ENVELOPE, unchanged())
                .expect(Consumer.BUDGET_LEFT, moves(delta("left", "25")))
                .expect(Consumer.PLANNER, moves(delta("owed", "-300"), changes("debtFreeMonth")))
                .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                .expect(Consumer.NET_WORTH, unchanged())
                .expect(Consumer.REPORTS, unchanged())
                .expect(Consumer.CHECK_IN, unchanged())
                .expect(Consumer.NEEDS_YOU, unchanged());
    }

    // ------------------------------------------------------------------------- the actions

    private static String occurrence(World world) {
        return "/api/bills/" + world.id("Mortgage bill") + "/occurrences/" + world.due();
    }

    private static String paycheck(World world) {
        return "/api/income/" + world.id("Acme") + "/paychecks/" + world.due();
    }

    private static void markPaidFromChecking(World world, String amount) {
        world.ok(
                world.owner()
                        .put(
                                occurrence(world),
                                "{\"status\":\"PAID\",\"actualAmount\":\"%s\",\"paidFromAccountId\":\"%s\",\"recordDebtPayment\":true}"
                                        .formatted(amount, world.id("Checking"))));
    }

    private static void unpay(World world) {
        world.ok(world.owner().put(occurrence(world), "{\"status\":\"DUE\"}"));
    }

    private static UUID billRow(World world) {
        return world.jdbc()
                .queryForObject(
                        "SELECT transaction_id FROM bill_occurrences WHERE bill_id = ?",
                        UUID.class,
                        world.id("Mortgage bill"));
    }

    private static void receive(World world, String body) {
        world.ok(world.owner().put(paycheck(world), body));
    }

    private static UUID logMortgagePayment(World world) {
        return created(
                world,
                world.owner()
                        .post(
                                "/api/debts/" + world.id("Mortgage") + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"1800.00\",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true}"
                                        .formatted(world.due(), world.id("Checking"))));
    }

    private static void correctMortgagePayment(World world, String amount) {
        String payments = "/api/debts/" + world.id("Mortgage") + "/payments";
        ApiResponse listed = world.ok(world.owner().get(payments));
        UUID payment =
                world.jdbc()
                        .queryForObject(
                                "SELECT id FROM debt_payments WHERE debt_id = ?",
                                UUID.class,
                                world.id("Mortgage"));
        Long version =
                world.jdbc()
                        .queryForObject(
                                "SELECT version FROM debt_payments WHERE id = ?",
                                Long.class,
                                payment);
        Objects.requireNonNull(listed);
        world.ok(
                world.owner()
                        .patch(
                                payments + "/" + payment,
                                "{\"amount\":\"%s\",\"version\":%d}".formatted(amount, version)));
    }

    private static void editAmount(World world, UUID row, String amount) {
        Long version =
                world.jdbc()
                        .queryForObject(
                                "SELECT version FROM transactions WHERE id = ?", Long.class, row);
        world.ok(
                world.owner()
                        .patch(
                                "/api/transactions/" + row,
                                "{\"amount\":\"%s\",\"version\":%d}".formatted(amount, version)));
    }

    /** Only a card holds a debt (#176): the form offers cards, and the server says so too. */
    private static void refuseToHoldTheMortgageAt(World world, String accountId) {
        Long version =
                world.jdbc()
                        .queryForObject(
                                "SELECT version FROM debts WHERE id = ?",
                                Long.class,
                                world.id("Mortgage"));
        world.ok(
                world.owner()
                        .patch(
                                "/api/debts/" + world.id("Mortgage"),
                                "{\"accountId\":\"%s\",\"version\":%d}"
                                        .formatted(accountId, version)),
                400);
    }

    private static UUID transfer(World world, String to, String amount, String extra) {
        return UUID.fromString(
                world.ok(
                                world.owner()
                                        .post(
                                                "/api/transfers",
                                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"amount\":\"%s\",\"date\":\"%s\"%s}"
                                                        .formatted(
                                                                world.id("Checking"),
                                                                world.id(to),
                                                                amount,
                                                                world.today(),
                                                                extra)),
                                201)
                        .stringField("id"));
    }

    private static void editTransfer(World world, UUID group, String amount) {
        long version =
                world.ok(world.owner().get("/api/transfers/" + group)).numberField("version");
        world.ok(
                world.owner()
                        .patch(
                                "/api/transfers/" + group,
                                "{\"amount\":\"%s\",\"version\":%d}".formatted(amount, version)));
    }

    private static void deleteTransfer(World world, UUID group) {
        world.ok(world.owner().delete("/api/transfers/" + group), 204);
    }

    private static UUID pairTheTwoRows(World world) {
        List<Map<String, Object>> rows =
                world.jdbc()
                        .queryForList(
                                "SELECT id, version FROM transactions WHERE abs(amount) = 150"
                                        + " ORDER BY amount");
        UUID out = (UUID) rows.get(0).get("id");
        UUID in = (UUID) rows.get(1).get("id");
        world.ok(
                world.owner()
                        .post(
                                "/api/transactions/" + out + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(
                                                in,
                                                (Long) rows.get(0).get("version"),
                                                (Long) rows.get(1).get("version"))));
        return world.jdbc()
                .queryForObject(
                        "SELECT transfer_group_id FROM transactions WHERE id = ?", UUID.class, out);
    }

    private static void splitTransfer(World world, UUID group) {
        long version =
                world.ok(world.owner().get("/api/transfers/" + group)).numberField("version");
        world.ok(
                world.owner()
                        .post(
                                "/api/transfers/" + group + "/split",
                                "{\"version\":%d}".formatted(version)));
    }

    private static UUID payTheCard(World world) {
        world.ok(
                world.owner()
                        .post(
                                "/api/card-payments",
                                "{\"fromAccountId\":\"%s\",\"date\":\"%s\",\"cards\":[{\"accountId\":\"%s\",\"amount\":\"300.00\"}]}"
                                        .formatted(
                                                world.id("Checking"),
                                                world.today(),
                                                world.id("Visa"))),
                200,
                201);
        return cardPaymentGroup(world);
    }

    private static UUID payTheCardCounted(World world) {
        world.ok(
                world.owner()
                        .post(
                                "/api/card-payments",
                                "{\"fromAccountId\":\"%s\",\"date\":\"%s\",\"cards\":[{\"accountId\":\"%s\",\"amount\":\"300.00\",\"plannedExtraId\":\"%s\"}]}"
                                        .formatted(
                                                world.id("Checking"),
                                                world.today(),
                                                world.id("Visa"),
                                                world.id("Visa extra"))),
                200,
                201);
        return cardPaymentGroup(world);
    }

    private static UUID payTheGrocerItem(World world) {
        UUID item =
                world.jdbc()
                        .queryForObject(
                                "SELECT id FROM transactions WHERE account_id = ? AND amount < 0",
                                UUID.class,
                                world.id("Visa"));
        world.ok(
                world.owner()
                        .post(
                                "/api/accounts/" + world.id("Visa") + "/card-payments",
                                "{\"fromAccountId\":\"%s\",\"amount\":\"300.00\",\"date\":\"%s\",\"itemIds\":[\"%s\"]}"
                                        .formatted(world.id("Checking"), world.today(), item)),
                200,
                201);
        return cardPaymentGroup(world);
    }

    private static UUID cardPaymentGroup(World world) {
        return world.jdbc()
                .queryForObject(
                        "SELECT transfer_group_id FROM transactions WHERE account_id = ?"
                                + " AND transfer_group_id IS NOT NULL",
                        UUID.class,
                        world.id("Visa"));
    }

    private static void deleteRow(World world, UUID row) {
        world.ok(world.owner().delete("/api/transactions/" + row), 204);
    }

    private static UUID created(World world, ApiResponse response) {
        return UUID.fromString(world.ok(response, 201).stringField("id"));
    }

    /** The question or mark Budget Owl made about a row. */
    private static String outcomeOf(World world, UUID row) {
        return world.jdbc()
                .queryForObject(
                        "SELECT id::text FROM bill_match_outcomes WHERE transaction_id = ?",
                        String.class,
                        row);
    }

    /** Undo on Home's "marked paid" line, as a person taps it. */
    private static void undoTheMark(World world, UUID row) {
        world.ok(
                world.owner().post("/api/bill-matches/" + outcomeOf(world, row) + "/undo", null),
                204);
    }
}
