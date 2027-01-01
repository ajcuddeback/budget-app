package com.budgetowl.imports.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.persistence.AutoMatchedLink;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.persistence.FundMoveState;
import com.budgetowl.bill.service.BillSaveUpService;
import com.budgetowl.card.service.CardService;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.imports.persistence.ImportPairAllocationRepository;
import com.budgetowl.imports.persistence.ImportPairRepository;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transfer.service.TransferService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * An import's undo reads the moves back from savings of the bill dates it auto-matched twice,
 * before its locks and under the bills' locks, and stops when they differ (the review of f4cd4178,
 * N2). The second read must be of values, not of the occurrences the transaction already holds, or
 * a move committed in between is never seen (the review of 843b446d, L2).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ImportUndoEffectsMoveRaceTest {

    private static final UUID HOUSEHOLD = UUID.randomUUID();
    private static final UUID BATCH = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID OCCURRENCE = UUID.randomUUID();
    private static final UUID LEG = UUID.randomUUID();

    private final BillOccurrenceRepository occurrences = mock(BillOccurrenceRepository.class);
    private final BillSaveUpService saveUps = mock(BillSaveUpService.class);
    private final ImportUndoEffects effects =
            new ImportUndoEffects(
                    mock(ImportLedgerRepository.class),
                    mock(ImportPairRepository.class),
                    mock(TransactionRepository.class),
                    mock(AccountRepository.class),
                    mock(TransferService.class),
                    mock(CardService.class),
                    mock(ImportAdopter.class),
                    mock(ImportPairAllocationRepository.class),
                    occurrences,
                    mock(BillRepository.class),
                    saveUps);

    private static FundMoveState noMove() {
        return new FundMoveState(OCCURRENCE, null, false);
    }

    private static FundMoveState recorded(UUID leg) {
        return new FundMoveState(OCCURRENCE, leg, true);
    }

    @Test
    void the_same_state_read_twice_is_no_change() {
        assertThat(ImportUndoEffects.movedMeanwhile(List.of(noMove()), List.of(noMove())))
                .isFalse();
        assertThat(ImportUndoEffects.movedMeanwhile(List.of(recorded(LEG)), List.of(recorded(LEG))))
                .isFalse();
        assertThat(ImportUndoEffects.movedMeanwhile(List.of(), List.of())).isFalse();
    }

    @Test
    void a_move_recorded_removed_or_replaced_meanwhile_is_a_change() {
        assertThat(ImportUndoEffects.movedMeanwhile(List.of(noMove()), List.of(recorded(LEG))))
                .isTrue();
        assertThat(ImportUndoEffects.movedMeanwhile(List.of(recorded(LEG)), List.of(noMove())))
                .isTrue();
        assertThat(
                        ImportUndoEffects.movedMeanwhile(
                                List.of(recorded(LEG)), List.of(recorded(UUID.randomUUID()))))
                .isTrue();
        assertThat(
                        ImportUndoEffects.movedMeanwhile(
                                List.of(recorded(LEG)),
                                List.of(new FundMoveState(OCCURRENCE, LEG, false))))
                .isTrue();
        assertThat(ImportUndoEffects.movedMeanwhile(List.of(noMove()), List.of())).isTrue();
    }

    @Test
    void the_order_the_rows_come_back_in_is_no_change() {
        FundMoveState other = new FundMoveState(UUID.randomUUID(), null, false);

        assertThat(
                        ImportUndoEffects.movedMeanwhile(
                                List.of(recorded(LEG), other), List.of(other, recorded(LEG))))
                .isFalse();
    }

    @Test
    void a_move_recorded_between_the_reads_stops_the_undo_before_it_writes() {
        when(occurrences.findAutoMatchedByImportBatch(HOUSEHOLD, BATCH))
                .thenReturn(
                        List.of(
                                new AutoMatchedLink(
                                        OCCURRENCE, UUID.randomUUID(), UUID.randomUUID())));
        // Before the locks: nothing moved. Under the bills' locks: a Move from Savings committed.
        when(occurrences.findFundMoves(eq(HOUSEHOLD), any()))
                .thenReturn(List.of(noMove()))
                .thenReturn(List.of(recorded(LEG)));

        assertThatThrownBy(() -> effects.undo(ACTOR, HOUSEHOLD, BATCH))
                .isInstanceOfSatisfying(
                        ConflictException.class,
                        conflict ->
                                assertThat(conflict.errorCode())
                                        .isEqualTo(ErrorCode.STALE_VERSION));
        verify(occurrences, never()).findByIdAndHouseholdId(any(), any());
        verify(saveUps, never()).undoMove(any(), any(), any());
    }

    @Test
    void an_unchanged_move_state_lets_the_undo_go_on() {
        when(occurrences.findAutoMatchedByImportBatch(HOUSEHOLD, BATCH))
                .thenReturn(
                        List.of(
                                new AutoMatchedLink(
                                        OCCURRENCE, UUID.randomUUID(), UUID.randomUUID())));
        when(occurrences.findFundMoves(eq(HOUSEHOLD), any())).thenReturn(List.of(noMove()));

        ImportUndoEffects.Undone undone = effects.undo(ACTOR, HOUSEHOLD, BATCH);

        assertThat(undone).isEqualTo(new ImportUndoEffects.Undone(0, 0, 0));
        verify(occurrences).findByIdAndHouseholdId(OCCURRENCE, HOUSEHOLD);
    }
}
