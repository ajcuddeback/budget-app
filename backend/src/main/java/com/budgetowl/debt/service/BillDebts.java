package com.budgetowl.debt.service;

import com.budgetowl.bill.service.BillChanges;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.NewBill;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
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

    @Transactional
    public BillView create(UUID actorId, NewBill requested, DebtForBill debt) {
        BillView bill = bills.create(actorId, requested);
        if (debt == null) {
            return bill;
        }
        payOff(actorId, bill, debt);
        // Read again, so the answer names the debt it now pays off.
        return bills.get(actorId, bill.id(), null);
    }

    @Transactional
    public BillView update(UUID actorId, UUID billId, BillChanges changes, DebtForBill debt) {
        BillView bill = bills.update(actorId, billId, changes);
        if (debt == null) {
            return bill;
        }
        payOff(actorId, bill, debt);
        return bills.get(actorId, bill.id(), null);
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
                        monthlyMinimumOf(bill).toPlainString(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        bill.id(),
                        null,
                        null,
                        null));
    }

    /**
     * The monthly minimum a debt made from {@code bill} takes: the bill's amount, or for a yearly
     * or every-few-months bill its share of one month (#210): the amount ÷ 12, or ÷ N. Rounded down
     * to the minor unit, so N months of it never exceed the bill and the bill covers the minimum it
     * stands for.
     */
    static BigDecimal monthlyMinimumOf(BillView bill) {
        BigDecimal amount = bill.expectedAmount().amount();
        Recurrence recurrence = bill.recurrence();
        int months =
                switch (recurrence.kind()) {
                    case YEARLY -> 12;
                    case EVERY_N_MONTHS -> recurrence.everyMonths();
                    default -> 1;
                };
        if (months == 1) {
            return amount;
        }
        int digits = bill.expectedAmount().currency().getDefaultFractionDigits();
        int scale = digits < 0 ? Money.SCALE : Math.min(digits, Money.SCALE);
        return amount.divide(BigDecimal.valueOf(months), scale, RoundingMode.DOWN);
    }

    /** The kind the type implies. */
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
