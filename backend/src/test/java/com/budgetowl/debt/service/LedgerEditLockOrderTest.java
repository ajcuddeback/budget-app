package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.CardPaymentExtraRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.transaction.service.LedgerRowChange;
import com.budgetowl.transaction.service.TransactionService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * An edit or delete of a ledger row that dates a debt payment takes the card the row is on before
 * the debts (#176 review, L1): cards and accounts, then debts, the order Log a payment and every
 * card path take them in, so the two queue instead of deadlocking.
 */
class LedgerEditLockOrderTest {

    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID ROW = UUID.fromString("00000000-0000-4000-8000-0000000000a2");
    private static final UUID DEBT = UUID.fromString("00000000-0000-4000-8000-0000000000a3");

    private final DebtPaymentRepository payments = mock(DebtPaymentRepository.class);
    private final DebtLinks links = mock(DebtLinks.class);
    private final DebtLocks locks = mock(DebtLocks.class);

    private final DebtPaymentService service =
            new DebtPaymentService(
                    mock(MembershipService.class),
                    mock(DebtRepository.class),
                    payments,
                    mock(DebtBalanceService.class),
                    links,
                    locks,
                    mock(TransactionService.class),
                    mock(PayeeService.class),
                    mock(BankRows.class),
                    mock(BillService.class),
                    mock(CardPaymentExtraRepository.class),
                    mock(BillClaims.class));

    @Test
    void the_card_is_held_before_the_debts_the_row_dates() {
        DebtPayment payment = mock(DebtPayment.class);
        when(payment.debtId()).thenReturn(DEBT);
        when(payments.findDatedBy(HOUSEHOLD, ROW)).thenReturn(List.of(payment));

        service.on(new LedgerRowChange.Touching(HOUSEHOLD, ROW));

        InOrder order = inOrder(links, locks);
        order.verify(links).holdCardOf(ROW, HOUSEHOLD);
        order.verify(locks).lockInOrder(eq(HOUSEHOLD), eq(List.of(DEBT)));
    }

    @Test
    void a_row_that_dates_no_payment_takes_nothing() {
        when(payments.findDatedBy(HOUSEHOLD, ROW)).thenReturn(List.of());

        service.on(new LedgerRowChange.Touching(HOUSEHOLD, ROW));

        verify(links, never()).holdCardOf(any(), any());
        verify(locks, never()).lockInOrder(any(), any());
    }

    // ------------------------------------------------------------------------------- F4

    @Test
    void a_payment_logged_with_the_row_between_its_two_reads_refuses_the_edit_as_stale() {
        DebtPayment payment = mock(DebtPayment.class);
        when(payment.debtId()).thenReturn(DEBT);
        TransactionSynchronizationManager.initSynchronization();
        try {
            when(payments.findDatedBy(HOUSEHOLD, ROW)).thenReturn(List.of());
            service.on(new LedgerRowChange.Touching(HOUSEHOLD, ROW));
            // An automatic mark holding the row first logged a payment on its debt meanwhile.
            when(payments.findDatedBy(HOUSEHOLD, ROW)).thenReturn(List.of(payment));

            assertThatThrownBy(() -> service.on(new LedgerRowChange.Deleting(HOUSEHOLD, ROW)))
                    .isInstanceOfSatisfying(
                            ConflictException.class,
                            refused ->
                                    assertThat(refused.errorCode())
                                            .isEqualTo(ErrorCode.STALE_VERSION));
            verify(locks, never()).lockInOrder(any(), any());
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }

    @Test
    void the_debts_locked_before_the_row_are_the_ones_it_still_dates_so_the_edit_goes_on() {
        DebtPayment payment = mock(DebtPayment.class);
        when(payment.debtId()).thenReturn(DEBT);
        when(payment.transactionId()).thenReturn(Optional.of(ROW));
        when(payments.findDatedBy(HOUSEHOLD, ROW)).thenReturn(List.of(payment));
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.on(new LedgerRowChange.Touching(HOUSEHOLD, ROW));

            assertThatCode(() -> service.on(new LedgerRowChange.Deleting(HOUSEHOLD, ROW)))
                    .doesNotThrowAnyException();
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }
}
