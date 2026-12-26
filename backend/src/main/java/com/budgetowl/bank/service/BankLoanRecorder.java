package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankLoanLink;
import com.budgetowl.bank.domain.LoanLinkFlag;
import com.budgetowl.bank.persistence.BankLoanLinkRepository;
import com.budgetowl.common.Money;
import com.budgetowl.debt.service.DebtBankService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A sync's loan links, one debt at a time, each in its own transaction (rule 32b, ADR-0078 §4).
 *
 * <p>The debt's anchor and the link's figure are written together, after the debt's lock: the order
 * a debt's deletion takes too (the debt, then the link it cascades to). The sync's own transaction
 * never writes a loan link's row, so a debt deleted while the bank was being asked updates no row
 * and fails nothing else in the sync.
 */
@Service
class BankLoanRecorder {

    private final DebtBankService debts;
    private final BankLoanLinkRepository links;
    private final Clock clock;

    BankLoanRecorder(DebtBankService debts, BankLoanLinkRepository links, Clock clock) {
        this.debts = debts;
        this.links = links;
        this.clock = clock;
    }

    /**
     * Records what the bank says is owed as the debt's balance for its day, and on the link.
     *
     * @param link read by the sync; only its ids are used, never written through
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DebtBankService.Recorded record(
            BankLoanLink link, Money owed, LocalDate day, Instant at) {
        if (owed.isNegative()) {
            throw new IllegalArgumentException("what is owed is never negative");
        }
        DebtBankService.Recorded recorded =
                debts.record(link.householdId(), link.debtId(), owed, day);
        if (recorded == DebtBankService.Recorded.NOT_ALLOWED) {
            links.recordFlag(
                    link.householdId(), link.id(), LoanLinkFlag.NOT_RECORDED, clock.instant());
        } else {
            links.recordBalance(link.householdId(), link.id(), owed.amount(), at, clock.instant());
        }
        return recorded;
    }

    /** Flags the link for this sync; a link that is gone updates no row. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void flag(BankLoanLink link, LoanLinkFlag flag) {
        links.recordFlag(link.householdId(), link.id(), flag, clock.instant());
    }
}
