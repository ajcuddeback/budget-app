package com.budgetowl.planlink.service;

import com.budgetowl.checkin.domain.ChargeRule;
import com.budgetowl.checkin.persistence.ChargeRuleRepository;
import com.budgetowl.checkin.service.ChargeDetection;
import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.planlink.service.OpenBillOccurrences.Open;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionsCreated;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Settles a bill with a transaction just written, when a charge rule says it pays that bill (#112).
 * For a transaction entered by hand and for the plain rows of a file import.
 *
 * <p><b>After the save, in a transaction of its own per row.</b> The writer's transaction has
 * committed by now, so the row is in the ledger and anything the same request linked to it (an
 * envelope entry) is already its owner. Each row then runs in its own new transaction: whatever
 * goes wrong with one is undone with that row's own work, logged by class only, and skipped. It can
 * never fail, or roll back, the create or the import, and it never holds the writer's locks (debts
 * before bills stays the order everywhere). The cost is that the response to the create does not
 * yet show the match; a read does.
 *
 * <p><b>The rule.</b> A new outflow is attached only when all of these hold; otherwise nothing
 * happens and nothing is reported:
 *
 * <ul>
 *   <li>it has a payee, is not half of a transfer, and is in the household's currency;
 *   <li>nothing in the plan owns it ({@link PlanLinkGate}), and it is not dated in the future;
 *   <li>a charge rule exists for its {@code (payee, account)}, and its bill is active;
 *   <li>the bill's unpaid occurrence nearest the charge's date <b>in the charge's own month</b> is
 *       {@code DUE} with no transaction (a paid, skipped or already-linked one is never touched,
 *       and the next-nearest is not tried);
 *   <li>the charge is within that occurrence's tolerance (exact for a bill with a fixed amount),
 *       the check-in's own test. Outside tolerance is a question for a person, not a match.
 * </ul>
 *
 * <p>An occurrence already {@code PAID} with no transaction (#115) counts as the unpaid one for
 * this rule, judged on the amount it was paid at; it is filled in rather than re-marked, so its
 * status and source stay the person's own.
 *
 * <p>The occurrence is marked {@code PAID} with {@code statusSource AUTO_MATCHED}, the actual
 * amount the charge's size and the paid date its date, through {@link AutomaticBillPayment#mark},
 * which also logs the debt payment when the bill pays a debt it can be sure about (#176).
 */
@Service
public class PlanLinkAutoAttach {

    private static final Logger log = LoggerFactory.getLogger(PlanLinkAutoAttach.class);

    private record Pair(UUID payeeId, UUID accountId) {}

    private final MembershipService memberships;
    private final TransactionRepository transactions;
    private final ChargeRuleRepository chargeRules;
    private final PlanLinkGate gate;
    private final OpenBillOccurrences openBills;
    private final AutomaticBillPayment automatic;
    private final PlatformTransactionManager transactionManager;

    public PlanLinkAutoAttach(
            MembershipService memberships,
            TransactionRepository transactions,
            ChargeRuleRepository chargeRules,
            PlanLinkGate gate,
            OpenBillOccurrences openBills,
            AutomaticBillPayment automatic,
            PlatformTransactionManager transactionManager) {
        this.memberships = memberships;
        this.transactions = transactions;
        this.chargeRules = chargeRules;
        this.gate = gate;
        this.openBills = openBills;
        this.automatic = automatic;
        this.transactionManager = transactionManager;
    }

    /** Never throws: see the class Javadoc. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCreated(TransactionsCreated event) {
        TransactionTemplate own = new TransactionTemplate(transactionManager);
        own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        List<UUID> order;
        Map<Pair, UUID> billOf = new HashMap<>();
        try {
            order = own.execute(status -> plan(event, billOf));
        } catch (RuntimeException failed) { // NOPMD - by design: a match must never fail a save
            log.warn(
                    "auto-attach skipped householdId={} cause={}",
                    event.householdId(),
                    failed.getClass().getSimpleName());
            return;
        }
        if (order == null) {
            return;
        }
        for (UUID transactionId : order) {
            try {
                own.executeWithoutResult(
                        status ->
                                attachOne(
                                        event.actorId(),
                                        event.householdId(),
                                        billOf,
                                        transactionId));
            } catch (RuntimeException failed) { // NOPMD - by design: a match must never fail a save
                // Class only: a message can carry a row of somebody's statement.
                log.warn(
                        "auto-attach skipped householdId={} transactionId={} cause={}",
                        event.householdId(),
                        transactionId,
                        failed.getClass().getSimpleName());
            }
        }
    }

    /** The rows worth trying, oldest first, and the household's rules; null when none. */
    private List<UUID> plan(TransactionsCreated event, Map<Pair, UUID> billOf) {
        UUID householdId = memberships.requireWriteAccess(event.actorId()).household().id();
        if (!householdId.equals(event.householdId())) {
            return null;
        }
        List<ChargeRule> rules = chargeRules.findAllForHousehold(householdId);
        if (rules.isEmpty()) {
            return null;
        }
        for (ChargeRule rule : rules) {
            billOf.put(new Pair(rule.payeeId(), rule.accountId()), rule.billId());
        }
        return transactions
                .findAllByHouseholdIdAndIdIn(householdId, event.transactionIds())
                .stream()
                .filter(each -> each.amount().signum() < 0 && each.payeeId().isPresent())
                .filter(
                        each ->
                                billOf.containsKey(
                                        new Pair(each.payeeId().get(), each.accountId())))
                .sorted(Comparator.comparing(Transaction::date).thenComparing(Transaction::id))
                .map(Transaction::id)
                .toList();
    }

    private void attachOne(
            UUID actorId, UUID requestedHousehold, Map<Pair, UUID> billOf, UUID transactionId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        if (!householdId.equals(requestedHousehold)) {
            return;
        }
        // Locked, as every attach locks it, so a person attaching or filing the same row waits.
        Transaction transaction =
                transactions
                        .findByIdAndHouseholdIdForUpdate(transactionId, householdId)
                        .orElse(null);
        if (transaction == null
                || transaction.amount().signum() >= 0
                || transaction.payeeId().isEmpty()
                || transaction.isTransfer()) {
            return;
        }
        UUID billId = billOf.get(new Pair(transaction.payeeId().get(), transaction.accountId()));
        if (billId == null
                || gate.refusal(household, transaction).isPresent()
                // A card's bill is marked by the card payment (#176, G4).
                || automatic.paysACard(household.id(), billId)) {
            return;
        }
        List<Open> open = openBills.around(actorId, householdId, transaction.date(), 0);
        BigDecimal charge = transaction.amount().negate();
        // Nearest first, so the first of this bill's is the one; the next is never tried.
        Open target =
                open.stream()
                        .filter(each -> each.billId().equals(billId))
                        .min(Comparator.comparingLong(Open::gapDays).thenComparing(Open::dueDate))
                        .orElse(null);
        if (target == null
                || !ChargeDetection.withinTolerance(
                        charge, target.expected().amount(), target.tolerance())) {
            return;
        }
        if (automatic
                .mark(
                        actorId,
                        household,
                        billId,
                        target.dueDate(),
                        Money.of(charge, household.baseCurrency()),
                        transaction.date(),
                        transaction.id())
                .isPresent()) {
            log.info(
                    "transaction auto-attached by a charge rule householdId={} transactionId={}"
                            + " billId={}",
                    householdId,
                    transaction.id(),
                    billId);
        }
    }
}
