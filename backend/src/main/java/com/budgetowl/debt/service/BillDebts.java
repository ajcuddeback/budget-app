package com.budgetowl.debt.service;

import com.budgetowl.bill.service.BillChanges;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.NewBill;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "This bill pays off a debt" (bills-and-income.md): a bill saved together with the debt it pays,
 * created from the bill or linked, in one transaction, so a refused debt leaves no bill behind.
 *
 * <p>The link is the one {@code debts.bill_id} already is, explicit and never inferred; the debt's
 * own rules (terms, cap, scoping) apply through {@link DebtService}.
 */
@Service
public class BillDebts {

    private final BillService bills;
    private final DebtService debtService;
    private final DebtRepository debts;
    private final MembershipService memberships;

    public BillDebts(
            BillService bills,
            DebtService debtService,
            DebtRepository debts,
            MembershipService memberships) {
        this.bills = bills;
        this.debtService = debtService;
        this.debts = debts;
        this.memberships = memberships;
    }

    /**
     * The debt a bill pays: link one ({@code debtId}) or create one from the bill.
     *
     * @param name for a created debt; null takes the bill's
     */
    public record DebtForBill(
            UUID debtId,
            String name,
            String type,
            String servicer,
            String balance,
            LocalDate balanceDate,
            String apr) {

        /** Redacted: a balance and a rate are somebody's debt. */
        @Override
        public String toString() {
            return "DebtForBill[link=" + (debtId != null) + "]";
        }
    }

    /** The debt a bill pays, for the bill's row and form. */
    public record LinkedDebt(UUID debtId, String name) {

        @Override
        public String toString() {
            return "LinkedDebt[debtId=" + debtId + "]";
        }
    }

    @Transactional
    public BillView create(UUID actorId, NewBill requested, DebtForBill debt) {
        BillView bill = bills.create(actorId, requested);
        if (debt != null) {
            payOff(actorId, bill, debt);
        }
        return bill;
    }

    @Transactional
    public BillView update(UUID actorId, UUID billId, BillChanges changes, DebtForBill debt) {
        BillView bill = bills.update(actorId, billId, changes);
        if (debt != null) {
            payOff(actorId, bill, debt);
        }
        return bill;
    }

    /** Each linked bill's debt, by bill id. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public Map<UUID, LinkedDebt> byBill(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        Map<UUID, LinkedDebt> found = new HashMap<>();
        for (Debt debt : debts.findAllForHousehold(household.id(), true)) {
            debt.billId()
                    .ifPresent(bill -> found.put(bill, new LinkedDebt(debt.id(), debt.name())));
        }
        return found;
    }

    private void payOff(UUID actorId, BillView bill, DebtForBill wanted) {
        boolean link = wanted.debtId() != null;
        boolean create = wanted.type() != null || wanted.balance() != null;
        if (link == create) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "link a debt or create one, not both and not neither",
                    Map.of("field", "paysOffDebt"));
        }
        Household household = memberships.requireWriteAccess(actorId).household();
        if (link) {
            Debt debt =
                    debts.findByIdAndHouseholdId(wanted.debtId(), household.id())
                            .orElseThrow(() -> new NotFoundException("no such debt"));
            if (debt.billId().filter(other -> !other.equals(bill.id())).isPresent()) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "that debt is already paid by another bill");
            }
            debtService.linkToBill(actorId, debt.id(), bill.id());
            return;
        }
        String name = wanted.name() == null ? bill.name() : wanted.name();
        debtService.create(
                actorId,
                new NewDebt(
                        name.length() > Debt.NAME_MAX_LENGTH
                                ? name.substring(0, Debt.NAME_MAX_LENGTH).strip()
                                : name,
                        kindOf(wanted.type()),
                        wanted.type(),
                        wanted.servicer(),
                        null,
                        wanted.balance(),
                        wanted.balanceDate(),
                        wanted.apr(),
                        bill.expectedAmount().amount().toPlainString(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        bill.id()));
    }

    /** A credit card is the revolving kind; every other type is an installment loan. */
    private static String kindOf(String type) {
        if (type == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "a debt has a type", Map.of("field", "type"));
        }
        try {
            return DebtType.valueOf(type.strip().toUpperCase(Locale.ROOT)).kind().name();
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown debt type", Map.of("field", "type"));
        }
    }
}
