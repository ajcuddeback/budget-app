package com.budgetowl.planlink.service;

import com.budgetowl.bill.service.BillService;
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
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Settles a bill with a transaction as it is written, when a charge rule says it pays that bill
 * (#112). Runs inside the writer's database transaction, for a transaction entered by hand and for
 * the plain rows of a file import.
 *
 * <p><b>The rule.</b> A new outflow is attached only when all of these hold; otherwise nothing
 * happens and nothing is reported:
 *
 * <ul>
 *   <li>it has a payee, is not half of a transfer, and is in the household's currency;
 *   <li>nothing in the plan owns it already ({@link PlanLinkGate}), and it is not dated in the
 *       future;
 *   <li>a charge rule exists for its {@code (payee, account)}, and its bill is active;
 *   <li>the bill's unpaid occurrence nearest the charge's date <b>in the charge's own month</b> is
 *       {@code DUE} with no transaction (a paid, skipped or already-linked one is never touched,
 *       and the next-nearest is not tried);
 *   <li>the charge is within that occurrence's tolerance (exact for a bill with a fixed amount),
 *       the check-in's own test. Outside tolerance is a question for a person, not a match.
 * </ul>
 *
 * <p>The occurrence is marked {@code PAID} with {@code statusSource AUTO_MATCHED}, the actual
 * amount the charge's size and the paid date its date, through {@link BillService#autoAttach}.
 * Nothing here can fail the transaction being written: every "does not apply" is a quiet {@code
 * false}.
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
    private final BillService bills;

    public PlanLinkAutoAttach(
            MembershipService memberships,
            TransactionRepository transactions,
            ChargeRuleRepository chargeRules,
            PlanLinkGate gate,
            OpenBillOccurrences openBills,
            BillService bills) {
        this.memberships = memberships;
        this.transactions = transactions;
        this.chargeRules = chargeRules;
        this.gate = gate;
        this.openBills = openBills;
        this.bills = bills;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCreated(TransactionsCreated event) {
        UUID actorId = event.actorId();
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        if (!householdId.equals(event.householdId())) {
            return;
        }
        List<ChargeRule> rules = chargeRules.findAllForHousehold(householdId);
        if (rules.isEmpty()) {
            return;
        }
        Map<Pair, UUID> billOf = new HashMap<>();
        for (ChargeRule rule : rules) {
            billOf.put(new Pair(rule.payeeId(), rule.accountId()), rule.billId());
        }

        List<Transaction> rows =
                transactions
                        .findAllByHouseholdIdAndIdIn(householdId, event.transactionIds())
                        .stream()
                        .sorted(
                                Comparator.comparing(Transaction::date)
                                        .thenComparing(Transaction::id))
                        .toList();
        for (Transaction transaction : rows) {
            if (transaction.amount().signum() >= 0
                    || transaction.payeeId().isEmpty()
                    || transaction.isTransfer()) {
                continue;
            }
            UUID billId =
                    billOf.get(new Pair(transaction.payeeId().get(), transaction.accountId()));
            if (billId == null || gate.refusal(household, transaction).isPresent()) {
                continue;
            }
            // Read per matched row: an earlier row of this same event may have just settled one.
            List<Open> open = openBills.around(actorId, householdId, transaction.date(), 0);
            BigDecimal charge = transaction.amount().negate();
            // Nearest first, so the first of this bill's is the one; the next is never tried.
            Open target =
                    open.stream()
                            .filter(each -> each.billId().equals(billId))
                            .min(
                                    Comparator.comparingLong(Open::gapDays)
                                            .thenComparing(Open::dueDate))
                            .orElse(null);
            if (target == null
                    || !ChargeDetection.withinTolerance(
                            charge, target.expected().amount(), target.tolerance())) {
                continue;
            }
            if (bills.autoAttach(
                    actorId,
                    billId,
                    target.dueDate(),
                    Money.of(charge, household.baseCurrency()),
                    transaction.date(),
                    transaction.id())) {
                log.info(
                        "transaction auto-attached by a charge rule householdId={}"
                                + " transactionId={} billId={}",
                        householdId,
                        transaction.id(),
                        billId);
            }
        }
    }
}
