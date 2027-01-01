package com.budgetowl.api;

import static com.budgetowl.api.MoneyExpectation.becomes;
import static com.budgetowl.api.MoneyExpectation.changes;
import static com.budgetowl.api.MoneyExpectation.delta;
import static com.budgetowl.api.MoneyExpectation.lower;
import static com.budgetowl.api.MoneyExpectation.moves;
import static com.budgetowl.api.MoneyExpectation.unchanged;

import java.time.LocalDate;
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
     * @param undoRebuilds consumers its undo puts back to the same figures with new records (a
     *     payment rebuilt rather than restored), each with why: the figures are checked, the
     *     identities are not
     */
    public record MoneyAction(
            String name,
            Set<String> covers,
            String gap,
            Perform prepare,
            Perform perform,
            Map<Consumer, MoneyExpectation> expects,
            Map<Consumer, String> undoLeaves,
            Map<Consumer, String> undoRebuilds) {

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
        private final Map<Consumer, String> undoRebuilds = new EnumMap<>(Consumer.class);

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

        public Row undoRebuilds(Consumer consumer, String why) {
            undoRebuilds.put(consumer, why);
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
                    Collections.unmodifiableMap(new EnumMap<>(undoLeaves)),
                    Collections.unmodifiableMap(new EnumMap<>(undoRebuilds)));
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
                "PlannedExtraService#create",
                "a planned extra is a planning figure: no money moves until a payment counts"
                        + " toward it (PlannedExtrasIT)");
        reasons.put(
                "PossibleClaimQuestions#yes",
                "says which bill date a payment logged by hand pays; no money moves (#176)");
        reasons.put(
                "DebtPaymentService#claimBillDate",
                "the claim itself: a date on a payment, no amount or account");
        reasons.put(
                "BalanceCorrectionService#preview",
                "a read-only preview: the correction's shared work writes only when recording");
        reasons.put(
                "DebtAnchorLog#onPostInsert",
                "logs the anchor a debt write set, inside that write's flush; the write's path is"
                        + " named");
        reasons.put("DebtAnchorLog#onPostUpdate", "as onPostInsert, for an anchor changed");
        reasons.put("PlannedExtraService#update", "the planning figure's amount or month");
        reasons.put(
                "PlannedExtraService#delete",
                "the planning figure goes; payments that counted toward it keep their money");
        return Collections.unmodifiableMap(reasons);
    }

    /**
     * {@code JdbcTemplate} writes that move no money, by the method they are written in, each with
     * why (#176 review, follow-up 5a). One that moves money is a sink of the guard instead.
     */
    public static final Map<String, String> JDBC_NOT_MONEY = jdbcNotMoney();

    private static Map<String, String> jdbcNotMoney() {
        Map<String, String> reasons = new LinkedHashMap<>();
        every(
                reasons,
                "BankFeedStore",
                "the bank's feed as it arrived, before any row is in the ledger (BankFeedStore#move"
                        + " is the sink)",
                "answered",
                "dismissRejected",
                "reject",
                "remember",
                "rememberOpenedFromBank",
                "replaceAccounts");
        every(
                reasons,
                "BankRecords",
                "a sync's runs, events, call counts and sealed keys: bookkeeping, no money",
                "acknowledge",
                "countCall",
                "endRun",
                "event",
                "forgetCallsBefore",
                "reseal",
                "restoreMarker",
                "startRun",
                "uncountCall");
        every(
                reasons,
                "DebtPlanPointRepository",
                "the debt plan history's cache, rebuilt from the debts (ADR-0086's sound cache)",
                "deleteAll",
                "deleteBefore",
                "deleteFrom",
                "insertAll",
                "saveStart");
        every(
                reasons,
                "NetWorthPointRepository",
                "the net-worth history's cache, rebuilt from the accounts",
                "deleteAll",
                "deleteBefore",
                "deleteFrom",
                "insertAll",
                "saveStart");
        every(
                reasons,
                "NetWorthDirtyRepository",
                "marks which history days to rebuild",
                "clear",
                "mark",
                "markAll",
                "markHoldersOf",
                "markHoldersOfSymbol");
        every(
                reasons,
                "HousePriceIndexStore",
                "a public house-price index and when it was fetched",
                "due",
                "insert",
                "loaded",
                "place",
                "replace",
                "tried");
        every(
                reasons,
                "AppLogRepository",
                "the server's own log for Admin -> Logs: no money is ever logged (ADR-0090)",
                "deleteOldestBeyond",
                "deleteOlderThan",
                "insertBatch");
        every(
                reasons,
                "AdminAuditRepository",
                "who changed logging or downloaded the log, kept a year: no money (ADR-0090)",
                "deleteOlderThan",
                "insert");
        every(
                reasons,
                "LogSettingsRepository",
                "how long logs are kept and the log levels set in Admin (ADR-0090)",
                "deleteLevel",
                "saveLevel",
                "updateRetention");
        every(
                reasons,
                "IdempotencyKeyRepository",
                "the replay record of a retried request, not the request's own write",
                "complete",
                "deleteBatchOlderThan",
                "deleteIfOlderThan",
                "insert");
        every(
                reasons,
                "NotificationRecords",
                "reminders sent to a phone",
                "claimNew",
                "claimRetry",
                "markFailed",
                "markGivenUp",
                "markSent",
                "purgeBefore");
        every(reasons, "ImportPayees", "a payee's name for imported rows", "getOrCreate");
        every(
                reasons,
                "RecurringLedger",
                "a dismissed recurring-spending suggestion",
                "dismiss",
                "undismiss");
        every(
                reasons,
                "RuleLedger",
                "a categorising rule's run and its undo marker; categories only",
                "markUndone",
                "recordRun");
        every(
                reasons,
                "SecurityPriceCandidates",
                "which public price symbols to follow",
                "forget",
                "keep");
        every(
                reasons,
                "BankPendingStore",
                "rows still pending at the bank, kept outside the ledger; no figure reads them"
                        + " (ADR-0087)",
                "clear",
                "replace");
        every(
                reasons,
                "MemberBankRowsSeen",
                "a member's own mark for which bank rows show as New; no money",
                "markSeen");
        return Collections.unmodifiableMap(reasons);
    }

    private static void every(
            Map<String, String> reasons, String owner, String why, String... methods) {
        for (String method : methods) {
            reasons.put(nameOf(owner, method), why);
        }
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

    /**
     * A typed row linked to the mortgage bill by the hand attach, with the debt box as {@code
     * debtBox} sends it: absent pays the loan down because the mortgage pays down by itself (an
     * installment debt kept by hand), {@code false} leaves the loan and the bill says so.
     */
    private static MoneyAction linkedFromTransactions(
            String name, String debtBox, boolean paysDown) {
        Row row =
                paysTheMortgageBill(
                        row(name)
                                .perform(
                                        world -> {
                                            UUID typed =
                                                    world.typed("Checking", "-1800.00", "Halifax");
                                            world.ok(
                                                    world.owner()
                                                            .post(
                                                                    "/api/transactions/"
                                                                            + typed
                                                                            + "/plan-link",
                                                                    "{\"billId\":\"%s\",\"dueDate\":\"%s\"%s}"
                                                                            .formatted(
                                                                                    world.id(
                                                                                            "Mortgage bill"),
                                                                                    world.due(),
                                                                                    debtBox)));
                                            return undo -> {
                                                undo.ok(
                                                        undo.owner()
                                                                .delete(
                                                                        "/api/transactions/"
                                                                                + typed
                                                                                + "/plan-link"),
                                                        204);
                                                deleteRow(undo, typed);
                                            };
                                        }));
        row.expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                .expect(Consumer.BILL, moves(becomes(MORTGAGE_BILL, "PAID 1800.0000 linked")))
                .expect(Consumer.BUDGET_LEFT, moves(delta("billsOutstanding", "-1800")))
                .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                .expect(Consumer.CHECK_IN, moves(becomes("row.Halifax", "CATEGORIZE")))
                .expect(Consumer.NEEDS_YOU, unchanged());
        if (paysDown) {
            row.expect(Consumer.DEBT, moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                    .expect(Consumer.PLANNER, moves(lower("owed")))
                    .expect(
                            Consumer.NET_WORTH,
                            moves(changes("netWorth"), lower("debts"), changes("history")));
        } else {
            row.expect(Consumer.DEBT, unchanged())
                    .expect(Consumer.PLANNER, unchanged())
                    .expect(Consumer.NET_WORTH, moves(changes("netWorth"), changes("history")));
        }
        return row.build();
    }

    /** The rows. Built once; a row that leaves a consumer unstated fails here, at class load. */
    public static final List<MoneyAction> ACTIONS =
            List.of(
                    paysTheMortgageBill(
                                    row("a typed row named like the mortgage bill marks it paid")
                                            .gap("G1")
                                            .covers(
                                                    "TransactionService#create(UUID, NewTransaction)",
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
                                            .covers(
                                                    "BillAutoMark#onSynced",
                                                    "BillAutoMark#afterPairing")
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
                    // #176 review: a payment logged by hand early may be the date's own; the
                    // bank's row asks, and No logs the bank's payment too.
                    paysTheMortgageBill(
                                    row("an early hand payment, then the bank's row: answered No")
                                            .covers("PossibleClaimQuestions#no")
                                            .prepare(
                                                    world -> {
                                                        logEarlyMortgagePayment(world);
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        UUID row =
                                                                world.synced(
                                                                        "Checking",
                                                                        "-1800.00",
                                                                        "MORTGAGE PMT");
                                                        UUID occurrence =
                                                                world.jdbc()
                                                                        .queryForObject(
                                                                                "SELECT id FROM bill_occurrences WHERE transaction_id = ?",
                                                                                UUID.class,
                                                                                row);
                                                        String logged =
                                                                world.ok(
                                                                                world.owner()
                                                                                        .post(
                                                                                                "/api/bill-matches/claims/"
                                                                                                        + occurrence
                                                                                                        + "/no",
                                                                                                "{}"))
                                                                        .stringField("paymentId");
                                                        return undo -> {
                                                            undo.ok(
                                                                    undo.owner()
                                                                            .delete(
                                                                                    "/api/debts/"
                                                                                            + undo
                                                                                                    .id(
                                                                                                            "Mortgage")
                                                                                            + "/payments/"
                                                                                            + logged),
                                                                    204);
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
                            .expect(
                                    Consumer.PLANNER,
                                    moves(lower("owed"), changes("debtFreeMonth")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            // The early payment booked the month's interest, so the bank's payment
                            // is all principal: net worth holds while the debts fall.
                            .expect(Consumer.NET_WORTH, moves(lower("debts")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(
                                    Consumer.CHECK_IN,
                                    moves(becomes("row.MORTGAGE PMT", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, moves(delta("marked", "1")))
                            .build(),
                    // The review of 993b8a2f: a held date no hand payment claims any more is asked
                    // about ("Record it on Mortgage?"), and Yes records the bank's payment.
                    paysTheMortgageBill(
                                    row("a held bank payment nothing claims: Record it, Yes")
                                            .covers("PossibleClaimQuestions#record")
                                            .prepare(
                                                    world -> {
                                                        heldWithNothingToClaimIt(world);
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        UUID occurrence =
                                                                world.jdbc()
                                                                        .queryForObject(
                                                                                "SELECT id FROM bill_occurrences WHERE debt_payment_held",
                                                                                UUID.class);
                                                        String logged =
                                                                world.ok(
                                                                                world.owner()
                                                                                        .post(
                                                                                                "/api/bill-matches/held/"
                                                                                                        + occurrence
                                                                                                        + "/record",
                                                                                                "{}"))
                                                                        .stringField("paymentId");
                                                        return undo ->
                                                                undo.ok(
                                                                        undo.owner()
                                                                                .delete(
                                                                                        "/api/debts/"
                                                                                                + undo
                                                                                                        .id(
                                                                                                                "Mortgage")
                                                                                                + "/payments/"
                                                                                                + logged),
                                                                        204);
                                                    }))
                            .expect(Consumer.ACCOUNT, unchanged())
                            .expect(
                                    Consumer.DEBT,
                                    moves(lower(MORTGAGE), delta(MORTGAGE_PAYMENTS, "1")))
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, unchanged())
                            .expect(Consumer.CHECK_IN, unchanged())
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("a typed row fills a bill already ticked paid by hand")
                                            .covers(
                                                    "BillService#record(UUID, UUID, LocalDate, StatusRecord)",
                                                    "BillService#record(UUID, UUID, LocalDate, StatusRecord, BeforeTheBill)",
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
                                                    "BillService#forget(UUID, UUID, LocalDate)",
                                                    "BillService#forget(UUID, UUID, LocalDate, BeforeTheBill)",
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
                    // An irregular bill has no date until it is paid (#210): Mark paid on the date
                    // chosen records the payment, the account moves, and the month's bills count it
                    // only now. Undo takes back the occurrence and the row it recorded.
                    paysTheMortgageBill(
                                    row("Mark paid on an irregular bill, Paid from checking")
                                            .prepare(
                                                    world -> {
                                                        world.ok(
                                                                world.owner()
                                                                        .post(
                                                                                "/api/bills",
                                                                                irregularVet()
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Checking"))),
                                                                201);
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        world.ok(
                                                                world.owner()
                                                                        .put(
                                                                                vetOccurrence(
                                                                                        world),
                                                                                "{\"status\":\"PAID\",\"actualAmount\":\"84.50\",\"paidFromAccountId\":\"%s\",\"requireTransaction\":true}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Checking"))));
                                                        return undo ->
                                                                undo.ok(
                                                                        undo.owner()
                                                                                .delete(
                                                                                        vetOccurrence(
                                                                                                undo)),
                                                                        204);
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-84.50")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.BILL, moves(becomes("Vet", "PAID 84.5000 recorded")))
                            // Not counted until paid: the bills total, and so what is left, take
                            // the
                            // 84.50 paid only now, never the 250.00 expected. Nothing was
                            // outstanding for it, so billsOutstanding stays put.
                            .expect(Consumer.BUDGET_LEFT, moves(delta("left", "-84.50")))
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "84.50")))
                            .expect(Consumer.CHECK_IN, moves(becomes("row.Vet", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    paysTheMortgageBill(
                                    row("the same bill marked paid again at a corrected amount")
                                            .undoRebuilds(
                                                    Consumer.DEBT,
                                                    "re-stating a paid bill rebuilds the payment"
                                                            + " it logged (#127): the same figures,"
                                                            + " a new payment")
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
                                                    "DebtPaymentService#on(Amended)",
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
                    // 0.8.2, the AutoFin loan: the phone's Transactions link sent no debt box at
                    // all,
                    // and the loan never moved. The rows above only ever ticked it.
                    // The security review of e4fd48dc, M1: the payment typed on the loan first,
                    // then the bank's row linked from Transactions to next month's date with the
                    // box left out. The loan must not be paid down a second time.
                    paysTheMortgageBill(
                                    row("a payment typed on the mortgage, then its bank row linked"
                                                    + " to next month's date, the box left out")
                                            .prepare(
                                                    world -> {
                                                        world.ok(
                                                                world.owner()
                                                                        .post(
                                                                                "/api/debts/"
                                                                                        + world.id(
                                                                                                "Mortgage")
                                                                                        + "/payments",
                                                                                "{\"paidDate\":\"%s\",\"amount\":\"1800.00\"}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .due())),
                                                                201);
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        UUID typed =
                                                                world.typed(
                                                                        "Checking",
                                                                        "-1800.00",
                                                                        "Halifax");
                                                        world.ok(
                                                                world.owner()
                                                                        .post(
                                                                                "/api/transactions/"
                                                                                        + typed
                                                                                        + "/plan-link",
                                                                                "{\"billId\":\"%s\",\"dueDate\":\"%s\"}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Mortgage bill"),
                                                                                                java
                                                                                                        .time
                                                                                                        .LocalDate
                                                                                                        .parse(
                                                                                                                world
                                                                                                                        .due())
                                                                                                        .plusMonths(
                                                                                                                1))));
                                                        return undo -> {
                                                            undo.ok(
                                                                    undo.owner()
                                                                            .delete(
                                                                                    "/api/transactions/"
                                                                                            + typed
                                                                                            + "/plan-link"),
                                                                    204);
                                                            deleteRow(undo, typed);
                                                        };
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(Consumer.CHECK_IN, moves(becomes("row.Halifax", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    // The re-review of 75c911d6: this month's date ticked paid from checking with
                    // the
                    // debt box on, then the bank's row linked to next month's date with the box
                    // ticked (a 0.8.2 phone's default). One real payment: the loan once.
                    paysTheMortgageBill(
                                    row("the mortgage ticked paid with the debt box, then its bank row"
                                                    + " linked to next month's date, the box ticked")
                                            .prepare(
                                                    world -> {
                                                        world.ok(
                                                                world.owner()
                                                                        .put(
                                                                                "/api/bills/"
                                                                                        + world.id(
                                                                                                "Mortgage bill")
                                                                                        + "/occurrences/"
                                                                                        + world
                                                                                                .due(),
                                                                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"requireTransaction\":true,\"recordDebtPayment\":true}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Checking"))));
                                                        return undo -> {};
                                                    })
                                            .perform(
                                                    world -> {
                                                        UUID typed =
                                                                world.typed(
                                                                        "Checking",
                                                                        "-1800.00",
                                                                        "Halifax");
                                                        world.ok(
                                                                world.owner()
                                                                        .post(
                                                                                "/api/transactions/"
                                                                                        + typed
                                                                                        + "/plan-link",
                                                                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"recordDebtPayment\":true}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Mortgage bill"),
                                                                                                java
                                                                                                        .time
                                                                                                        .LocalDate
                                                                                                        .parse(
                                                                                                                world
                                                                                                                        .due())
                                                                                                        .plusMonths(
                                                                                                                1))));
                                                        return undo -> {
                                                            undo.ok(
                                                                    undo.owner()
                                                                            .delete(
                                                                                    "/api/transactions/"
                                                                                            + typed
                                                                                            + "/plan-link"),
                                                                    204);
                                                            deleteRow(undo, typed);
                                                        };
                                                    }))
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-1800")))
                            // Round 4 on ba28a2a2: the bank's row the same day, at the tick's
                            // amount, may be the tick's own money. Pairing cannot merge a row a
                            // debt payment names, so the link holds the pay-down back and Needs
                            // you asks, the box ticked or not: nothing moves on the loan.
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(Consumer.CHECK_IN, moves(becomes("row.Halifax", "CATEGORIZE")))
                            .expect(Consumer.NEEDS_YOU, unchanged())
                            .build(),
                    linkedFromTransactions(
                            "a typed row linked to the mortgage bill from Transactions, the debt"
                                    + " box left out as the phone sent it",
                            "",
                            true),
                    linkedFromTransactions(
                            "a typed row linked to the mortgage bill from Transactions, the debt"
                                    + " box said no",
                            ",\"recordDebtPayment\":false",
                            false),
                    paysTheMortgageBill(
                                    row("Log a payment on the mortgage, taken out of checking")
                                            .gap("G8")
                                            .covers(
                                                    "DebtPaymentService#log(UUID, UUID, NewDebtPayment)",
                                                    "DebtPaymentService#log(UUID, UUID, NewDebtPayment, Currency)",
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
                                    row("a person's own payment survives its bill being un-paid")
                                            .gap("review M3")
                                            .perform(
                                                    world -> {
                                                        UUID payment = logMortgagePayment(world);
                                                        // The bill the payment marked, un-paid:
                                                        // the payment is the person's and stays.
                                                        unpay(world);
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
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.BUDGET_LEFT, unchanged())
                            .expect(Consumer.PLANNER, moves(lower("owed")))
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(changes("netWorth"), lower("debts"), changes("history")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedOut", "1800")))
                            .expect(Consumer.CHECK_IN, moves(changes("row.Mortgage")))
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
                    row("the mortgage held at checking, as an older phone may: still counted")
                            .gap("G6")
                            .perform(
                                    world -> {
                                        holdTheMortgageAt(
                                                world, "\"" + world.id("Checking") + "\"");
                                        return undo -> holdTheMortgageAt(undo, "null");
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
                    // 0.10.2: "Use this bank deposit instead". The paycheck was marked received by
                    // hand, recording its own $3,000.00, and the bank's $3,100.00 then arrived as
                    // a second row. The swap deletes only the recorded deposit and links the bank's
                    // row, so the money counts once and the month counts what arrived.
                    row("a paycheck's recorded deposit replaced by the bank's row")
                            .covers(
                                    "PlanLinkService#replaceRecordedDeposit",
                                    "IncomeService#replaceRecordedDeposit")
                            .prepare(
                                    world -> {
                                        receive(world, "{\"recordDeposit\":true}");
                                        world.typed("Checking", "3100.00", "ACME DIRECT DEP");
                                        return undo -> {};
                                    })
                            .perform(
                                    world -> {
                                        UUID bank =
                                                world.jdbc()
                                                        .queryForObject(
                                                                "SELECT t.id FROM transactions t"
                                                                        + " JOIN payees p ON p.id ="
                                                                        + " t.payee_id WHERE"
                                                                        + " t.account_id = ? AND"
                                                                        + " p.name = 'ACME DIRECT"
                                                                        + " DEP'",
                                                                UUID.class,
                                                                world.id("Checking"));
                                        world.ok(
                                                world.owner()
                                                        .post(
                                                                "/api/transactions/"
                                                                        + bank
                                                                        + "/plan-link",
                                                                "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\",\"replaceRecordedDeposit\":true}"
                                                                        .formatted(
                                                                                world.id("Acme"),
                                                                                world.due())));
                                        // Unlink the bank's row, then receive by hand again: the
                                        // recorded deposit the swap removed is written afresh.
                                        return undo -> {
                                            undo.ok(
                                                    undo.owner()
                                                            .delete(
                                                                    "/api/transactions/"
                                                                            + bank
                                                                            + "/plan-link"),
                                                    204);
                                            receive(undo, "{\"recordDeposit\":true}");
                                        };
                                    })
                            .expect(Consumer.ACCOUNT, moves(delta(CHECKING, "-3000")))
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, unchanged())
                            .expect(Consumer.BILL, unchanged())
                            .expect(Consumer.PAYCHECK, moves(becomes(PAYCHECK, "3100.0000 linked")))
                            .expect(Consumer.GOAL, unchanged())
                            .expect(Consumer.ENVELOPE, unchanged())
                            .expect(
                                    Consumer.BUDGET_LEFT,
                                    moves(delta("income", "100"), delta("left", "100")))
                            .expect(Consumer.PLANNER, unchanged())
                            .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                            .expect(
                                    Consumer.NET_WORTH,
                                    moves(delta("netWorth", "-3000"), delta("history", "-3000")))
                            .expect(Consumer.REPORTS, moves(delta("uncategorisedIn", "-3000")))
                            .expect(Consumer.CHECK_IN, moves(becomes("row.Acme", null)))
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
                                                    "TransferService#create(UUID, NewTransfer)",
                                                    "TransferService#create(UUID, NewTransfer, ClaimedRows)",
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
                    // #176 G11: a synced card payment for a card kept by hand, answered Yes in
                    // Needs you, is Pay a card with the bank's row as the money that left.
                    cardRow(
                                    row("Was this a payment to Visa? answered Yes")
                                            .gap("G11")
                                            .covers("CardPaymentQuestions#pay")
                                            .perform(
                                                    world -> {
                                                        UUID row =
                                                                world.synced(
                                                                        "Checking",
                                                                        "-300.00",
                                                                        "VISA ONLINE PMT");
                                                        world.ok(
                                                                world.owner()
                                                                        .post(
                                                                                "/api/card-payments/from-row/"
                                                                                        + row,
                                                                                "{\"cardId\":\"%s\"}"
                                                                                        .formatted(
                                                                                                world
                                                                                                        .id(
                                                                                                                "Visa"))),
                                                                201);
                                                        UUID group = cardPaymentGroup(world);
                                                        return undo -> {
                                                            deleteTransfer(undo, group);
                                                            deleteRow(undo, row);
                                                        };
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
                    // #172 follow-up (#176): Stop counting a payment Pay a card counted.
                    row("Stop counting a card payment Pay a card counted")
                            .covers("CardPaymentExtras#stopCounting")
                            .prepare(
                                    world -> {
                                        payTheCardCounted(world);
                                        return undo -> {};
                                    })
                            .perform(
                                    world -> {
                                        world.ok(
                                                world.owner()
                                                        .delete(
                                                                "/api/card-payments/"
                                                                        + cardPaymentGroup(world)
                                                                        + "/count-extra"),
                                                204);
                                        return undo -> {};
                                    })
                            .undoLeaves(
                                    Consumer.PLANNED_EXTRA,
                                    "stopping is the person's answer; counting it again is a new"
                                            + " Pay a card, not an undo")
                            .expect(Consumer.ACCOUNT, unchanged())
                            .expect(Consumer.DEBT, unchanged())
                            .expect(Consumer.PLANNED_EXTRA, moves(delta("Visa.remaining", "200")))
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
                    // G2: Move money into a card settles it as Pay a card does.
                    cardRow(
                                    row("Move money from checking into the card")
                                            .gap("G2")
                                            .covers("PairingService#moveMoney")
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
                            .expect(
                                    Consumer.ACCOUNT,
                                    moves(delta(VISA, "-4.85"), delta("Visa.unpaidTotal", "4.85")))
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
     * Writers whose consumers their own ITs state, each named with them: the check-in's wizard, the
     * bank and imports beneath a synced or imported row, and the writers the guard has found since
     * it follows calls across classes (#176 review, M5). Each is a candidate for a matrix row of
     * its own; until then the IT named is where what it moves is checked.
     */
    public static final Map<String, String> COVERED_BY_THEIR_OWN_IT = covered();

    private static Map<String, String> covered() {
        Map<String, String> its = new LinkedHashMap<>();
        // The weekly check-in's completion: a multi-step wizard.
        its.put("BillService#recordFromCheckIn", "CheckInMarkPaidIT");
        // #212: saving up for a bill. Each asserts both accounts' balances and the undo.
        its.put(
                "BillSaveUpService#setAside",
                "BillSaveUpIT, BillFundPaymentIT: a transfer into savings, an earmark capped, a"
                        + " link, each with both balances");
        its.put(
                "BillSaveUpService#removeSetAside",
                "BillSaveUpIT: removing a set-aside removes the transfer it recorded");
        its.put(
                "BillSaveUpService#moveLater",
                "BillFundPaymentIT: Move from Savings after the payment, or the bank's transfer"
                        + " linked, with both balances");
        its.put("DebtPaymentService#logFromCheckIn(UUID, UUID, Money)", "CheckInSurplusRecordedIT");
        its.put(
                "DebtPaymentService#logFromCheckIn(UUID, UUID, Money, UUID)",
                "CheckInSurplusRecordedIT");
        its.put("GoalService#contributeFromCheckIn(UUID, UUID, Money)", "CheckInSurplusRecordedIT");
        its.put(
                "GoalService#contributeFromCheckIn(UUID, UUID, Money, UUID)",
                "CheckInSurplusRecordedIT");
        its.put("CheckInCompletion#complete", "CheckInCompletionIT");
        its.put("CheckInService#complete", "CheckInCompletionIT, CheckInMarkPaidIT");
        // #172: card payments and planned extras.
        its.put(
                "CardPaymentExtras#answer",
                "CardExtraBankIT: the answer to a synced card payment's question (#172)");
        // The bank: sync, its questions, its loans and pairs. A synced row is a matrix row of its
        // own ("a synced row named like the mortgage bill"); these are the writers beneath.
        its.put(
                "BankMatchService#answer",
                "BankReviewIT, BankReverseMatchIT: New writes a row, its reverse deletes one, Same"
                        + " one takes the bank's amount and moves debt-payment dates (rule 28)");
        its.put("BankSyncWriter#write", "BankSyncIT, BankRowIT");
        its.put("BankLoanRecorder#record", "BankLoanIT");
        its.put("BankPairService#undo", "BankPairIT");
        // Programmatic transactions (#176 review, F2): the sync and what runs after it.
        its.put("BankSyncService#syncNow", "BankSyncIT, BankRowIT: a sync writes the bank's rows");
        its.put(
                "BankLinkService#save",
                "BankSyncIT: saving the links syncs at once, which writes the bank's rows");
        its.put(
                "BankPairService#afterSync",
                "BankPairIT: card payments and transfers paired after a sync");
        its.put("BankPairService#pairAutomatically", "BankPairIT");
        its.put("BankPairService#answer", "BankPairIT: Which account paid this? answered");
        // #176 phase 2: a card-held debt's payment that moves money is a card payment.
        its.put("CardHeldDebtPayments#log", "CardPathsSettleIT (G3)");
        // Imports.
        its.put("ImportWriter#write", "ImportIT, ImportSameOneAndCardIT");
        its.put("ImportService#commit", "ImportIT: the commit that writes the import's rows");
        // The schedule a sync runs on (#176 review, follow-up 5e).
        its.put(
                "BankSchedule#afterSingletonsInstantiated",
                "BankSyncIT: the scheduled sync is BankSyncService's sync");
        // Investments and metals (follow-up 5d).
        its.put("InvestmentBankService#recordFromSync", "BankInvestmentIT");
        its.put("InvestmentMoveService#file", "InvestmentMoveIT");
        its.put("InvestmentMoveService#on(Amended)", "InvestmentMoveIT: the move follows its row");
        its.put("InvestmentMoveService#on(Deleting)", "InvestmentMoveIT: the move goes with it");
        its.put("InvestmentService#addEntry", "InvestmentIT");
        its.put("InvestmentService#addPosition", "InvestmentIT");
        its.put("InvestmentService#deleteEntry", "InvestmentIT");
        its.put("MetalEntryService#priceOpening", "MetalEntryIT");
        its.put("ImportHistoryService#undo", "ImportIT");
        // Needs you's bill questions.
        its.put("BillMatchInbox#markPaid(UUID, UUID, UUID, LocalDate)", "BillStatementNameIT");
        its.put(
                "BillMatchInbox#markPaid(UUID, UUID, UUID, LocalDate, Boolean)",
                "BillStatementNameIT, DebtLinkIT (Count the extra)");
        its.put("BillMatchInbox#undo", "BillStatementNameIT");
        its.put("StatementNameService#add", "BillStatementNameIT: a name marks this month's rows");
        // Plan links (#112, #170).
        its.put("PlanLinkService#attach", "PlanLinkIT");
        its.put(
                "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, boolean)",
                "PlanLinkIT, BillPaidDebtPaymentIT");
        its.put(
                "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, boolean,"
                        + " PlannedExtraPart)",
                "DebtLinkIT");
        its.put(
                "PlanLinkService#attachToBillPayingWhenCertain",
                "PaidDownOnceIT, BillStatementNameIT");
        // 0.8.2, the AutoFin loan: the link as a client sends it (an absent debt box pays the loan
        // down when certain), moving a payment to the date it belongs on, and recording the loan
        // payment a paid date never made.
        its.put(
                "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean)",
                "BankRowPaysItsLoanIT");
        its.put(
                "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean,"
                        + " boolean)",
                "BankRowPaysItsLoanIT: secondDebtPayment, and ALREADY_LOGGED (the one rule)");
        its.put("PlanLinkService#attachToIncome", "PlanLinkIT, IncomeDepositIT");
        its.put("PlanLinkService#detach", "PlanLinkIT, AutomaticBillPaymentIT");
        // #176, the review of 84ae9df9 (M2): taking back a claim the bank's row was held back for
        // records that row's payment on the debt when nothing else may be it, as deleting the hand
        // payment does; PaidDownOnceIT asserts the debt and checking balances of both.
        its.put("DebtPaymentService#unclaimBillDate", "PaidDownOnceIT");
        // The review of 993b8a2f: "No, leave the debt as is" spends the hold and records nothing;
        // PaidDownOnceIT asserts the debt is unchanged and the date is not asked again.
        its.put("PossibleClaimQuestions#leave", "PaidDownOnceIT");
        its.put("PlanLinkService#forgetOccurrence", "BillPaidDebtPaymentIT");
        its.put("PlanLinkService#markBillPaidFromBankRow", "BankRowIT");
        its.put(
                "PlanLinkService#markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID)",
                "BillPaidFromIT");
        its.put(
                "PlanLinkService#markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID, boolean)",
                "BillPaidDebtPaymentIT");
        // 0.8.2, the review of 6645e877: the occurrence PUT's link with secondDebtPayment, and its
        // answer saying what was done on the loan; BankRowPaysItsLoanIT asserts both balances.
        its.put(
                "PlanLinkService#markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID, boolean,"
                        + " boolean)",
                "BankRowPaysItsLoanIT");
        its.put("PlanLinkService#recordOccurrence", "BillPaidDebtPaymentIT, BillPaidFromIT");
        its.put("PlanLinkedTransactions#create", "PlanLinkAtSaveIT");
        its.put("PlanLinkedTransactions#update", "PlanLinkAtSaveIT");
        // Debts.
        its.put("DebtService#create", "DebtIT");
        its.put("DebtService#update", "DebtIT, DebtHeldAtIT");
        its.put("DebtService#delete", "DebtIT");
        its.put("DebtService#archive", "DebtIT");
        its.put("DebtService#unarchive", "DebtIT");
        its.put("DebtService#addCard", "CardIT, CardPaymentIT");
        // 0.10.1, ADR-0092: a hand-kept card debt follows its card; the IT asserts the card's
        // balance, the plan's owed and net worth, before and after, and that nothing counts twice.
        its.put("DebtService#followCard", "DebtFollowsCardIT");
        its.put("DebtService#linkToBill", "BillPaysOffDebtIT");
        its.put(
                "DebtService#confirmBalance",
                "DebtIT, MonthInterestIT: a statement's balance re-anchors the debt, and moves"
                        + " the Debt, Planner and Net worth figures; no account");
        its.put("DebtPastBalanceService#add", "DebtPastBalanceIT");
        its.put("DebtTermsHistoryService#remove", "BillAndDebtTermsIT");
        its.put(
                "DebtTermsHistoryService#replaceFrom",
                "BillAndDebtTermsIT: new terms from a month change the debt's figures, no account");
        its.put("DebtPaymentService#on(Deleting)", "PaidDownOnceIT (review L2)");
        its.put("BillDebts#create", "BillPaysOffDebtIT");
        its.put("BillDebts#update", "BillPaysOffDebtIT");
        its.put("PayoffPlanService#update", "DebtIT: the plan's order, saved on each debt");
        // Paychecks, goals, envelopes.
        its.put(
                "IncomeService#receive(UUID, UUID, LocalDate, String, UUID, Boolean)",
                "IncomeDepositIT");
        its.put(
                "IncomeService#receive(UUID, UUID, LocalDate, String, UUID, Boolean, boolean)",
                "IncomeDepositIT");
        its.put(
                "IncomeService#receive(UUID, UUID, LocalDate, String, UUID, Boolean, boolean,"
                        + " String)",
                "IncomeDepositIT, BankRowIT");
        its.put("IncomeService#attachDeposit", "IncomeDepositIT");
        its.put("IncomeService#releaseDeposit", "IncomeDepositIT");
        its.put("IncomeService#undo", "IncomePaycheckIT");
        its.put("IncomeService#on", "RecordedRowFollowsIT");
        its.put("GoalService#correct", "GoalIT");
        its.put(
                "GoalService#removeContribution(UUID, UUID, UUID)",
                "GoalIT, GoalWithdrawalRecordedIT");
        its.put("GoalService#on", "RecordedRowFollowsIT: a withdrawal's deposit follows its row");
        its.put("EnvelopeService#logEntry", "EnvelopeIT");
        its.put("EnvelopeService#recordInto", "EnvelopeIT");
        its.put("EnvelopeService#updateEntry", "EnvelopeIT, EnvelopeEntryFollowsTransactionIT");
        its.put("EnvelopeService#deleteEntry", "EnvelopeIT");
        // Assets and investments.
        its.put("AssetService#create", "VehicleIT: a vehicle bought with a loan adds the loan");
        its.put("AssetService#update", "VehicleIT");
        its.put("AssetSaleService#sell", "AssetSaleIT, AssetSaleNetWorthHistoryIT");
        its.put("AssetSaleService#undoSale", "AssetSaleIT");
        its.put("MetalEntryService#add", "MetalEntryIT");
        its.put("MetalEntryService#delete", "MetalEntryIT");
        its.put("InvestmentMoveService#undo(UUID, UUID, UUID)", "InvestmentMoveIT");
        its.put("InvestmentMoveService#unfile", "InvestmentMoveIT");
        // The planner's scenarios applied to the real plan.
        its.put("ApplyService#apply", "ApplyBackIT");
        return Collections.unmodifiableMap(its);
    }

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
        return row.expect(
                        Consumer.ACCOUNT,
                        moves(
                                delta(CHECKING, "-300"),
                                delta(VISA, "300"),
                                delta("Visa.unpaidTotal", "-300")))
                .expect(Consumer.DEBT, moves(delta(VISA, "-300"), delta("Visa.paymentCount", "1")))
                .expect(Consumer.BILL, unchanged())
                .expect(Consumer.PAYCHECK, unchanged())
                .expect(Consumer.GOAL, unchanged())
                .expect(Consumer.ENVELOPE, unchanged())
                .expect(Consumer.BUDGET_LEFT, moves(delta("left", "25")))
                .expect(Consumer.PLANNER, moves(delta("owed", "-300"), changes("debtFreeMonth")))
                // Paid each month shows passed months only; G10's card months are
                // CardPathsSettleIT's.
                .expect(Consumer.DEBT_PLAN_HISTORY, unchanged())
                .expect(Consumer.NET_WORTH, unchanged())
                .expect(Consumer.REPORTS, unchanged())
                .expect(Consumer.CHECK_IN, unchanged())
                .expect(Consumer.NEEDS_YOU, unchanged());
    }

    // ------------------------------------------------------------------------- the actions

    /**
     * An irregular vet bill paid from checking, with no category: set up by its row alone. Its
     * expected 250.00 is not the 84.50 paid, so a figure that counted the bill before it was paid,
     * or counted the expected amount, would move by the wrong amount and fail the row.
     */
    private static String irregularVet() {
        return "{\"name\":\"Vet\",\"expectedAmount\":\"250.00\",\"schedule\":{\"kind\":\"IRREGULAR\"},"
                + "\"paidFromAccountId\":\"%s\"}";
    }

    /** The irregular vet bill's payment on the month's date: recording it brings it into being. */
    private static String vetOccurrence(World world) {
        UUID vet =
                world.jdbc()
                        .queryForObject(
                                "SELECT id FROM bills WHERE name = 'Vet' AND household_id = ?",
                                UUID.class,
                                householdOf(world));
        return "/api/bills/" + vet + "/occurrences/" + world.due();
    }

    private static UUID householdOf(World world) {
        return world.jdbc()
                .queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?",
                        UUID.class,
                        world.id("Checking"));
    }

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

    /** Eleven days before the due date: outside its window, so only possibly its payment. */
    /**
     * The mortgage's bank row held back for an early hand payment that is gone with the date not
     * recorded: what a build before the review of 993b8a2f left (N1), and what a held row that also
     * dates a payment of the debt leaves (N5). Needs you asks "Record it on Mortgage?".
     */
    private static void heldWithNothingToClaimIt(World world) {
        UUID early =
                created(
                        world,
                        world.owner()
                                .post(
                                        "/api/debts/" + world.id("Mortgage") + "/payments",
                                        "{\"paidDate\":\"%s\",\"amount\":\"1800.00\"}"
                                                .formatted(
                                                        LocalDate.parse(world.due())
                                                                .minusDays(11))));
        world.synced("Checking", "-1800.00", "MORTGAGE PMT");
        world.jdbc().update("DELETE FROM debt_payments WHERE id = ?", early);
    }

    private static void logEarlyMortgagePayment(World world) {
        created(
                world,
                world.owner()
                        .post(
                                "/api/debts/" + world.id("Mortgage") + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"1800.00\"}"
                                        .formatted(LocalDate.parse(world.due()).minusDays(11))));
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

    /**
     * The mortgage held at an account (#176, G6; review L4): the current forms offer cards only, an
     * older phone any account, and net worth counts the mortgage either way.
     */
    private static void holdTheMortgageAt(World world, String accountId) {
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
                                "{\"accountId\":%s,\"version\":%d}".formatted(accountId, version)),
                200);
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

    /** The question or mark Nightjar Budget made about a row. */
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
