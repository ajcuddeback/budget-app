package com.budgetowl.checkin.service;

import java.util.UUID;

/** Open bank "Same one?" questions, implemented by the bank connections feature. */
public interface CheckInBankQuestions {

    int open(UUID householdId);
}
