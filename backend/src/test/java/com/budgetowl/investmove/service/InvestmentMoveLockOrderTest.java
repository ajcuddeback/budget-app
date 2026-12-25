package com.budgetowl.investmove.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.service.InvestmentBooks;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.common.ConflictException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.imports.domain.ImportBatch;
import com.budgetowl.imports.persistence.ImportAdoptionRepository;
import com.budgetowl.imports.persistence.ImportBatchRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPairRepository;
import com.budgetowl.imports.service.ImportHistoryService;
import com.budgetowl.imports.service.ImportUndoEffects;
import com.budgetowl.investmove.domain.InvestmentMove;
import com.budgetowl.investmove.domain.MoveKind;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.investmove.persistence.MoveLocks;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.LedgerRowChange;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionSplits;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

/**
 * Money moved takes the investment, then the account, then the row (ADR-0079). These pin the two
 * paths that could otherwise take an investment while already holding an account: an import's undo,
 * and an edit or delete of a row filed after the ledger said it was touching it.
 */
class InvestmentMoveLockOrderTest {

    private static final UUID HOUSEHOLD = UUID.randomUUID();
    private static final UUID ASSET = UUID.randomUUID();
    private static final UUID ROW = UUID.randomUUID();
    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

    private final AssetRepository assets = mock(AssetRepository.class);
    private final InvestmentMoveRepository moves = mock(InvestmentMoveRepository.class);
    private final MoveValues values = mock(MoveValues.class);
    private final MoveLocks locks = mock(MoveLocks.class);

    private final InvestmentMoveService service =
            new InvestmentMoveService(
                    mock(MembershipService.class),
                    assets,
                    mock(AccountRepository.class),
                    mock(TransactionRepository.class),
                    mock(TransactionService.class),
                    moves,
                    values,
                    locks,
                    mock(BankRows.class),
                    mock(PayeeService.class),
                    mock(AssetValueRepository.class),
                    mock(InvestmentBooks.class),
                    mock(TransactionSplits.class),
                    Clock.systemUTC());

    @Test
    void an_imports_undo_locks_the_investments_before_any_account() {
        ImportBatchRepository batches = mock(ImportBatchRepository.class);
        ImportUndoEffects undoEffects = mock(ImportUndoEffects.class);
        InvestmentMoveService investmentMoves = mock(InvestmentMoveService.class);
        ImportLedgerRepository ledger = mock(ImportLedgerRepository.class);
        MembershipService memberships = mock(MembershipService.class);
        HouseholdMember member = mock(HouseholdMember.class);
        Household household = mock(Household.class);
        ImportBatch batch = mock(ImportBatch.class);
        UUID batchId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        when(memberships.requireWriteAccess(actor)).thenReturn(member);
        when(member.household()).thenReturn(household);
        when(household.id()).thenReturn(HOUSEHOLD);
        when(batch.id()).thenReturn(batchId);
        when(batches.findByIdAndHouseholdIdForUpdate(batchId, HOUSEHOLD))
                .thenReturn(Optional.of(batch));
        when(batches.findByIdAndHouseholdId(batchId, HOUSEHOLD)).thenReturn(Optional.of(batch));
        when(ledger.findRemovableIds(HOUSEHOLD, batchId)).thenReturn(List.of(ROW));
        ImportHistoryService history =
                new ImportHistoryService(
                        batches,
                        ledger,
                        mock(AccountRepository.class),
                        memberships,
                        mock(ApplicationEventPublisher.class),
                        undoEffects,
                        mock(ImportAdoptionRepository.class),
                        mock(ImportPairRepository.class),
                        investmentMoves);

        history.undo(actor, batchId);

        InOrder order = inOrder(batches, investmentMoves, undoEffects, ledger);
        order.verify(batches).findByIdAndHouseholdIdForUpdate(batchId, HOUSEHOLD);
        order.verify(investmentMoves).holdForImportUndo(HOUSEHOLD, batchId);
        order.verify(undoEffects).undo(actor, HOUSEHOLD, batchId);
        order.verify(investmentMoves).beforeRowsRemoved(HOUSEHOLD, List.of(ROW));
        order.verify(ledger).deleteRemovable(HOUSEHOLD, batchId);
    }

    @Test
    void an_edit_of_a_row_filed_since_it_was_touched_never_waits_for_the_investment() {
        filedRow();
        when(locks.tryLockInvestment(HOUSEHOLD, ASSET)).thenReturn(false);

        assertThatThrownBy(() -> service.on(amended("-80.00")))
                .isInstanceOf(ConflictException.class);

        verify(assets, never()).findByIdAndHouseholdIdForUpdate(any(), any());
        verify(values, never()).remove(any(), any());
    }

    @Test
    void a_delete_of_a_row_filed_since_it_was_touched_never_waits_for_the_investment() {
        filedRow();
        when(locks.tryLockInvestment(HOUSEHOLD, ASSET)).thenReturn(false);

        assertThatThrownBy(() -> service.on(new LedgerRowChange.Deleting(HOUSEHOLD, ROW)))
                .isInstanceOf(ConflictException.class);

        verify(assets, never()).findByIdAndHouseholdIdForUpdate(any(), any());
        verify(moves, never()).deleteByIdAndHouseholdId(any(), any());
    }

    @Test
    void an_edit_holding_the_investment_already_moves_the_value_without_waiting_first() {
        InvestmentMove move = filedRow();
        Asset investment = mock(Asset.class);
        when(investment.kind()).thenReturn(AssetKind.INVESTMENT);
        when(locks.tryLockInvestment(HOUSEHOLD, ASSET)).thenReturn(true);
        when(assets.findByIdAndHouseholdIdForUpdate(ASSET, HOUSEHOLD))
                .thenReturn(Optional.of(investment));
        LedgerRowChange.Amended amended = amended("-80.00");

        service.on(amended);

        InOrder order = inOrder(locks, assets, values);
        order.verify(locks).tryLockInvestment(HOUSEHOLD, ASSET);
        order.verify(assets).findByIdAndHouseholdIdForUpdate(ASSET, HOUSEHOLD);
        order.verify(values).remove(investment, move);
        order.verify(values).apply(investment, move, amended.row());
    }

    @Test
    void an_import_undo_with_nothing_filed_locks_nothing() {
        when(moves.findAssetIdsFiledFromBatch(any(), any())).thenReturn(List.of());

        service.holdForImportUndo(HOUSEHOLD, UUID.randomUUID());
        service.beforeRowsRemoved(HOUSEHOLD, List.of());

        verify(assets, never()).findByIdAndHouseholdIdForUpdate(any(), any());
        verify(moves, never()).findAllByHouseholdIdAndTransactionIdIn(any(), anyCollection());
    }

    private InvestmentMove filedRow() {
        InvestmentMove move =
                InvestmentMove.filed(
                        HOUSEHOLD, ASSET, ROW, MoveKind.CONTRIBUTION, UUID.randomUUID());
        move.ownsValueEntry(UUID.randomUUID());
        when(moves.findByHouseholdIdAndTransactionId(HOUSEHOLD, ROW)).thenReturn(Optional.of(move));
        return move;
    }

    private static LedgerRowChange.Amended amended(String amount) {
        Transaction row = mock(Transaction.class);
        when(row.id()).thenReturn(ROW);
        when(row.amount()).thenReturn(new BigDecimal(amount));
        when(row.date()).thenReturn(DAY);
        return new LedgerRowChange.Amended(HOUSEHOLD, ROW, row, DAY, new BigDecimal("-50.00"));
    }
}
