package com.budgetowl.bank.service;

import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.bankpair.service.BankPairService;
import com.budgetowl.checkin.service.CheckInBankQuestions;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Every unanswered question, whatever its date (rule 25). */
@Service
public class BankCheckInQuestions implements CheckInBankQuestions {

    private final PendingMatchRepository matches;
    private final BankPairService pairs;

    public BankCheckInQuestions(PendingMatchRepository matches, BankPairService pairs) {
        this.matches = matches;
        this.pairs = pairs;
    }

    @Override
    @Transactional(readOnly = true)
    public int open(UUID householdId) {
        // "Same one?" and the matcher's questions are one list (ADR-0082).
        return Math.toIntExact(matches.countByHouseholdId(householdId))
                + pairs.needsYou(householdId);
    }
}
