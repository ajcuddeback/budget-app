package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.checkin.persistence.CheckInLedgerRepository;
import com.budgetowl.checkin.service.CheckInCompletion;
import com.budgetowl.common.ConflictException;
import com.budgetowl.goal.service.TransferLegLocks;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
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

    private static Transaction leg(UUID id, UUID group) {
        Transaction row = mock(Transaction.class);
        when(row.id()).thenReturn(id);
        when(row.transferGroupId()).thenReturn(Optional.ofNullable(group));
        return row;
    }

    @Test
    void attachingAGoalToATransferLocksBothLegsInThatOrderToo() {
        TransactionRepository transactions = mock(TransactionRepository.class);
        UUID household = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        // The person names the low leg; the high one must still be locked first (#149).
        Transaction named = leg(LOW_BYTE, group);
        Transaction other = leg(HIGH_BYTE, group);
        when(transactions.findByIdAndHouseholdId(LOW_BYTE, household))
                .thenReturn(Optional.of(named));
        when(transactions.findTransferLegs(household, group)).thenReturn(List.of(named, other));
        when(transactions.findByIdAndHouseholdIdForUpdate(any(), any()))
                .thenAnswer(
                        call -> Optional.of(call.getArgument(0).equals(LOW_BYTE) ? named : other));
        when(transactions.findTransferGroupIdOf(LOW_BYTE, household))
                .thenReturn(Optional.of(group));

        TransferLegLocks.Movement movement =
                TransferLegLocks.lock(transactions, household, LOW_BYTE);

        InOrder order = inOrder(transactions);
        order.verify(transactions).findByIdAndHouseholdIdForUpdate(HIGH_BYTE, household);
        order.verify(transactions).findByIdAndHouseholdIdForUpdate(LOW_BYTE, household);
        assertThat(movement.rowIds()).containsExactly(LOW_BYTE, HIGH_BYTE);
    }

    @Test
    void aGoalAttachRefusesARowThatJoinedATransferBetweenTheLookAndTheLock() {
        TransactionRepository transactions = mock(TransactionRepository.class);
        UUID household = UUID.randomUUID();
        Transaction named = leg(LOW_BYTE, null);
        when(transactions.findByIdAndHouseholdId(LOW_BYTE, household))
                .thenReturn(Optional.of(named));
        when(transactions.findByIdAndHouseholdIdForUpdate(LOW_BYTE, household))
                .thenReturn(Optional.of(named));
        when(transactions.findTransferGroupIdOf(LOW_BYTE, household))
                .thenReturn(Optional.of(UUID.randomUUID()));

        assertThatThrownBy(() -> TransferLegLocks.lock(transactions, household, LOW_BYTE))
                .isInstanceOf(ConflictException.class);
    }
}
