package com.budgetowl.bank.service;

import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.checkin.service.CheckInBankQuestions;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Every unanswered question, whatever its date (rule 25). */
@Service
public class BankCheckInQuestions implements CheckInBankQuestions {

    private final PendingMatchRepository matches;

    public BankCheckInQuestions(PendingMatchRepository matches) {
        this.matches = matches;
    }

    @Override
    @Transactional(readOnly = true)
    public int open(UUID householdId) {
        return Math.toIntExact(matches.countByHouseholdId(householdId));
    }
}
