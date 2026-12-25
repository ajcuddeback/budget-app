package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.checkin.persistence.CheckInLedgerRepository;
import com.budgetowl.checkin.service.CheckInCompletion;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** A sync locks accounts in the order every other money action does, or two can deadlock. */
class BankLockOrderTest {

    private static final UUID LOW_BYTE = UUID.fromString("7f000000-0000-4000-8000-000000000000");
    private static final UUID HIGH_BYTE = UUID.fromString("80000000-0000-4000-8000-000000000000");

    private static BankAccountLink to(UUID account) {
        return BankAccountLink.of(
                UUID.randomUUID(),
                UUID.randomUUID(),
                account,
                "a".repeat(64),
                "Bank",
                "Account",
                LocalDate.of(2026, 1, 1),
                null,
                false);
    }

    @Test
    void sortsAccountsAsTheServicesDoNotAsTheDatabaseDoes() {
        List<UUID> sync =
                BankSyncWriter.lockOrder(List.of(to(LOW_BYTE), to(HIGH_BYTE))).stream()
                        .map(BankAccountLink::accountId)
                        .toList();

        // UUID compares its halves as signed numbers, so 0x80... comes first; PostgreSQL, comparing
        // unsigned bytes, would put it last.
        assertThat(sync).containsExactly(HIGH_BYTE, LOW_BYTE);
        assertThat(sync).containsExactlyElementsOf(new TreeSet<>(List.of(LOW_BYTE, HIGH_BYTE)));
    }

    @Test
    void aCheckInLocksItsRowsInThatOrderToo() {
        CheckInLedgerRepository ledger = mock(CheckInLedgerRepository.class);
        UUID household = UUID.randomUUID();

        CheckInCompletion.lockRows(ledger, household, List.of(LOW_BYTE, HIGH_BYTE, LOW_BYTE));

        InOrder order = inOrder(ledger);
        order.verify(ledger).lock(household, HIGH_BYTE);
        order.verify(ledger).lock(household, LOW_BYTE);
        order.verifyNoMoreInteractions();
    }

    @Test
    void theBankMatcherLocksAccountsInThatOrderToo() {
        List<UUID> matcher =
                com.budgetowl.bankpair.service.BankPairService.lockOrder(
                        List.of(LOW_BYTE, HIGH_BYTE, LOW_BYTE));

        assertThat(matcher).containsExactly(HIGH_BYTE, LOW_BYTE);
    }
}
