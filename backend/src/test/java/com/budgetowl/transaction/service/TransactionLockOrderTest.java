package com.budgetowl.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.card.persistence.CardCashBackRepository;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.service.CardPaymentEffects;
import com.budgetowl.checkin.persistence.CheckInLedgerRepository;
import com.budgetowl.checkin.service.CheckInCompletion;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.envelope.persistence.EnvelopeEntryRepository;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.imports.service.ImportWriter;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transfer.service.TransferChanges;
import com.budgetowl.transfer.service.TransferService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * Transaction rows are locked in Java's UUID order wherever more than one is taken (#149): a goal
 * attach, and a transfer's edit, delete and split, which take both legs after the cards and before
 * writing anything. {@code BankLockOrderTest} pins the same order for a sync and a check-in.
 */
class TransactionLockOrderTest {

    /** UUID compares its halves as signed numbers, so HIGH_BYTE sorts first, unlike PostgreSQL. */
    static final UUID LOW_BYTE = UUID.fromString("7f000000-0000-4000-8000-000000000000");

    static final UUID HIGH_BYTE = UUID.fromString("80000000-0000-4000-8000-000000000000");

    static Transaction leg(UUID id, UUID group) {
        Transaction row = mock(Transaction.class);
        when(row.id()).thenReturn(id);
        when(row.transferGroupId()).thenReturn(Optional.ofNullable(group));
        return row;
    }

    @Test
    void lockingSeveralRowsTakesThemInUuidOrderAndOnce() {
        TransactionRepository transactions = mock(TransactionRepository.class);
        UUID household = UUID.randomUUID();
        when(transactions.findByIdAndHouseholdIdForUpdate(any(), any()))
                .thenAnswer(call -> Optional.of(leg(call.getArgument(0), null)));

        TransactionLocks.lockInOrder(
                transactions, household, List.of(LOW_BYTE, HIGH_BYTE, LOW_BYTE));

        InOrder order = inOrder(transactions);
        order.verify(transactions).findByIdAndHouseholdIdForUpdate(HIGH_BYTE, household);
        order.verify(transactions).findByIdAndHouseholdIdForUpdate(LOW_BYTE, household);
        order.verifyNoMoreInteractions();
    }

    @Test
    void attachingAGoalToATransferLocksBothLegsInThatOrder() {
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

        List<UUID> movement = TransactionLocks.lockMovement(transactions, household, LOW_BYTE);

        InOrder order = inOrder(transactions);
        order.verify(transactions).findByIdAndHouseholdIdForUpdate(HIGH_BYTE, household);
        order.verify(transactions).findByIdAndHouseholdIdForUpdate(LOW_BYTE, household);
        assertThat(movement).containsExactly(LOW_BYTE, HIGH_BYTE);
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

        assertThatThrownBy(() -> TransactionLocks.lockMovement(transactions, household, LOW_BYTE))
                .isInstanceOf(ConflictException.class);
    }

    // ------------------------------------------------------------------- a transfer's two legs

    /** Thrown by the first write, so a test sees what was locked before anything was written. */
    private static final class FirstWrite extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    private record Transfer(
            TransferService service,
            TransactionRepository transactions,
            AccountRepository accounts,
            UUID household) {}

    /** The account the arriving leg is in: a card, so it is locked before either leg. */
    private static final UUID CARD = UUID.fromString("00000000-0000-4000-8000-0000000000ca");

    /** The leaving leg is LOW_BYTE and is read first, as findTransferLegs orders the legs. */
    private static Transfer transfer(UUID group) {
        TransactionRepository transactions = mock(TransactionRepository.class);
        MembershipService memberships = mock(MembershipService.class);
        AccountRepository accounts = mock(AccountRepository.class);
        CardPaymentEffects cardPayments = mock(CardPaymentEffects.class);
        UUID household = UUID.randomUUID();
        HouseholdMember member = mock(HouseholdMember.class);
        Household home = mock(Household.class);
        when(home.id()).thenReturn(household);
        when(member.household()).thenReturn(home);
        when(memberships.requireWriteAccess(any())).thenReturn(member);
        Transaction out = leg(LOW_BYTE, group);
        Transaction in = leg(HIGH_BYTE, group);
        when(transactions.findTransferLegs(household, group)).thenReturn(List.of(out, in));
        when(transactions.findByIdAndHouseholdIdForUpdate(any(), any()))
                .thenAnswer(call -> Optional.of(call.getArgument(0).equals(LOW_BYTE) ? out : in));
        Account card = mock(Account.class);
        when(card.id()).thenReturn(CARD);
        when(card.isCard()).thenReturn(true);
        when(accounts.findByIdAndHouseholdId(any(), any())).thenReturn(Optional.of(card));
        when(transactions.accountsOf(any(), any()))
                .thenReturn(List.of(new TransactionAccount(HIGH_BYTE, CARD, "Visa")));
        when(cardPayments.undo(any(), any())).thenReturn(Optional.empty());
        when(transactions.saveAndFlush(any())).thenThrow(new FirstWrite());
        doThrow(new FirstWrite()).when(transactions).delete(any());
        TransferService service =
                new TransferService(
                        transactions,
                        accounts,
                        memberships,
                        mock(TransactionService.class),
                        mock(EnvelopeEntryRepository.class),
                        mock(BillOccurrenceRepository.class),
                        mock(GoalContributionRepository.class),
                        cardPayments,
                        mock(CardItemPaymentRepository.class),
                        mock(CardCashBackRepository.class),
                        mock(TransactionSplits.class),
                        mock(com.budgetowl.investmove.persistence.InvestmentMoveRepository.class),
                        mock(
                                com.budgetowl.card.persistence.CardSettlementAllocationRepository
                                        .class),
                        event -> {});
        return new Transfer(service, transactions, accounts, household);
    }

    /** The card first, then both legs, high byte first, and only then the first write. */
    private static void lockedBothLegsBeforeWriting(Transfer transfer, Runnable write) {
        InOrder order = inOrder(transfer.accounts(), transfer.transactions());
        order.verify(transfer.accounts())
                .findByIdAndHouseholdIdForUpdate(CARD, transfer.household());
        order.verify(transfer.transactions())
                .findByIdAndHouseholdIdForUpdate(HIGH_BYTE, transfer.household());
        order.verify(transfer.transactions())
                .findByIdAndHouseholdIdForUpdate(LOW_BYTE, transfer.household());
        write.run();
    }

    @Test
    void editingATransferLocksBothLegsInThatOrderBeforeWriting() {
        UUID group = UUID.randomUUID();
        Transfer transfer = transfer(group);
        TransferChanges note =
                new TransferChanges(null, null, null, new Change.SetTo<>("rent"), 0L);

        assertThatThrownBy(() -> transfer.service().update(UUID.randomUUID(), group, note))
                .isInstanceOf(FirstWrite.class);

        lockedBothLegsBeforeWriting(
                transfer, () -> verify(transfer.transactions()).saveAndFlush(any()));
    }

    @Test
    void deletingATransferLocksBothLegsInThatOrderBeforeWriting() {
        UUID group = UUID.randomUUID();
        Transfer transfer = transfer(group);

        assertThatThrownBy(() -> transfer.service().delete(UUID.randomUUID(), group))
                .isInstanceOf(FirstWrite.class);

        lockedBothLegsBeforeWriting(transfer, () -> verify(transfer.transactions()).delete(any()));
    }

    @Test
    void splittingATransferLocksBothLegsInThatOrderBeforeWriting() {
        UUID group = UUID.randomUUID();
        Transfer transfer = transfer(group);

        assertThatThrownBy(() -> transfer.service().split(UUID.randomUUID(), group, 0L))
                .isInstanceOf(FirstWrite.class);

        lockedBothLegsBeforeWriting(
                transfer, () -> verify(transfer.transactions()).saveAndFlush(any()));
    }

    // ------------------------------------------------------------------------- the check-in

    @Test
    @SuppressWarnings("unchecked")
    void aCheckInLocksItsAccountsBeforeItsRowsEachInUuidOrder() {
        Consumer<UUID> lockAccount = mock(Consumer.class);
        CheckInLedgerRepository ledger = mock(CheckInLedgerRepository.class);
        UUID household = UUID.randomUUID();

        CheckInCompletion.lockAccountsThenRows(
                lockAccount,
                ledger,
                household,
                List.of(LOW_BYTE, HIGH_BYTE),
                List.of(LOW_BYTE, HIGH_BYTE, LOW_BYTE));

        InOrder order = inOrder(lockAccount, ledger);
        order.verify(lockAccount).accept(HIGH_BYTE);
        order.verify(lockAccount).accept(LOW_BYTE);
        order.verify(ledger).lock(household, HIGH_BYTE);
        order.verify(ledger).lock(household, LOW_BYTE);
        order.verifyNoMoreInteractions();
    }

    // ----------------------------------------------------------------------------- an import

    @Test
    void anImportLocksItsOwnAccountAndItsCardsAsOneSetInUuidOrder() {
        AccountRepository accounts = mock(AccountRepository.class);
        UUID household = UUID.randomUUID();
        when(accounts.findByIdAndHouseholdIdForUpdate(any(), any()))
                .thenAnswer(call -> Optional.of(mock(Account.class)));

        // The import's own account is the low byte; the card it pays sorts first.
        ImportWriter.lockAccounts(accounts, household, LOW_BYTE, List.of(HIGH_BYTE, LOW_BYTE));

        InOrder order = inOrder(accounts);
        order.verify(accounts).findByIdAndHouseholdIdForUpdate(HIGH_BYTE, household);
        order.verify(accounts).findByIdAndHouseholdIdForUpdate(LOW_BYTE, household);
        order.verifyNoMoreInteractions();
    }

    // ----------------------------------------------------------------- rules (#97)

    /** A rule service over mocks, for a household whose rule files KROGER rows. */
    private record Rules(
            com.budgetowl.rule.service.RuleService service,
            TransactionRepository transactions,
            com.budgetowl.rule.persistence.RuleLedger ledger,
            UUID household,
            UUID rule) {}

    private static Rules rules() {
        TransactionRepository transactions = mock(TransactionRepository.class);
        MembershipService memberships = mock(MembershipService.class);
        UUID household = UUID.randomUUID();
        HouseholdMember member = mock(HouseholdMember.class);
        Household home = mock(Household.class);
        when(home.id()).thenReturn(household);
        when(member.household()).thenReturn(home);
        when(memberships.requireWriteAccess(any())).thenReturn(member);
        UUID rule = UUID.randomUUID();
        com.budgetowl.checkin.persistence.PayeeRuleRepository repository =
                mock(com.budgetowl.checkin.persistence.PayeeRuleRepository.class);
        when(repository.findByIdAndHouseholdId(rule, household))
                .thenReturn(Optional.of(mock(com.budgetowl.checkin.domain.PayeeRule.class)));
        com.budgetowl.rule.domain.RuleMatcher.Candidate kroger =
                new com.budgetowl.rule.domain.RuleMatcher.Candidate(
                        rule,
                        com.budgetowl.checkin.domain.RuleMatchKind.CONTAINS,
                        "kroger",
                        null,
                        null,
                        null,
                        UUID.randomUUID(),
                        null);
        com.budgetowl.rule.service.RuleBook book = mock(com.budgetowl.rule.service.RuleBook.class);
        when(book.load(household))
                .thenReturn(
                        new com.budgetowl.rule.service.RuleBook.Book(
                                com.budgetowl.rule.domain.RuleMatcher.of(List.of(kroger)),
                                java.util.Map.of(rule, kroger),
                                java.util.Map.of(rule, "KROGER"),
                                java.util.Map.of()));
        com.budgetowl.rule.persistence.RuleLedger ledger =
                mock(com.budgetowl.rule.persistence.RuleLedger.class);
        com.budgetowl.rule.service.RuleService service =
                new com.budgetowl.rule.service.RuleService(
                        memberships,
                        repository,
                        book,
                        ledger,
                        mock(com.budgetowl.category.persistence.CategoryRepository.class),
                        mock(AccountRepository.class),
                        transactions,
                        mock(com.budgetowl.imports.persistence.ImportPayees.class),
                        mock(com.budgetowl.investmove.service.InvestmentMoveService.class));
        return new Rules(service, transactions, ledger, household, rule);
    }

    private static com.budgetowl.rule.persistence.RuleLedger.PastRow kroger(UUID id) {
        return new com.budgetowl.rule.persistence.RuleLedger.PastRow(
                id,
                UUID.randomUUID(),
                java.time.LocalDate.of(2026, 8, 1),
                java.math.BigDecimal.TEN.negate(),
                UUID.randomUUID(),
                "KROGER #1");
    }

    @Test
    void applyingARuleToPastRowsLocksThemInUuidOrderNotTheQuerysOrder() {
        Rules rules = rules();
        // Newest first from the query, and in PostgreSQL's order: low byte before high byte.
        when(rules.ledger()
                        .needingACategory(
                                any(),
                                any(),
                                any(),
                                any(),
                                any(),
                                any(),
                                org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(List.of(kroger(LOW_BYTE), kroger(HIGH_BYTE)));

        rules.service().apply(UUID.randomUUID(), rules.rule());

        InOrder order = inOrder(rules.transactions());
        order.verify(rules.transactions())
                .findByIdAndHouseholdIdForUpdate(HIGH_BYTE, rules.household());
        order.verify(rules.transactions())
                .findByIdAndHouseholdIdForUpdate(LOW_BYTE, rules.household());
    }

    @Test
    void undoingARuleRunLocksItsRowsInUuidOrderNotTheQuerysOrder() {
        Rules rules = rules();
        UUID run = UUID.randomUUID();
        when(rules.ledger().runForUpdate(rules.household(), run))
                .thenReturn(
                        Optional.of(
                                new com.budgetowl.rule.persistence.RuleLedger.Run(
                                        run, rules.rule(), 2, java.time.Instant.now(), null)));
        // ORDER BY transaction_id: PostgreSQL's unsigned order, low byte first.
        when(rules.ledger().runRows(rules.household(), run))
                .thenReturn(
                        List.of(
                                new com.budgetowl.rule.persistence.RuleLedger.RunRow(
                                        LOW_BYTE, null, UUID.randomUUID(), null),
                                new com.budgetowl.rule.persistence.RuleLedger.RunRow(
                                        HIGH_BYTE, null, UUID.randomUUID(), null)));

        rules.service().undo(UUID.randomUUID(), run);

        InOrder order = inOrder(rules.transactions());
        order.verify(rules.transactions())
                .findByIdAndHouseholdIdForUpdate(HIGH_BYTE, rules.household());
        order.verify(rules.transactions())
                .findByIdAndHouseholdIdForUpdate(LOW_BYTE, rules.household());
    }
}
