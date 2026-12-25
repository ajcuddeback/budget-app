package com.budgetowl.debt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.BalanceSource;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtKind;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.debt.persistence.DebtRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A bank's figure becomes a debt's anchor for its day, once, and never a future one (rule 32b). */
class DebtBankServiceTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final UUID HOUSEHOLD = UUID.randomUUID();
    private static final UUID DEBT = UUID.randomUUID();
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);

    private final DebtRepository debts = mock(DebtRepository.class);
    private final DebtLocks locks = mock(DebtLocks.class);
    private final DebtService service = mock(DebtService.class);
    private final DebtBalanceService balances = mock(DebtBalanceService.class);
    private final DebtBankService bank = new DebtBankService(debts, locks, service, balances);
    private final Debt debt = mock(Debt.class);

    private static Money usd(String amount) {
        return Money.of(new BigDecimal(amount), USD);
    }

    @BeforeEach
    void anOpenLoanAnchoredLastWeek() {
        when(locks.lock(DEBT, HOUSEHOLD)).thenReturn(debt);
        when(balances.today()).thenReturn(TODAY);
        when(debt.id()).thenReturn(DEBT);
        when(debt.kind()).thenReturn(DebtKind.INSTALLMENT);
        when(debt.type()).thenReturn(DebtType.PERSONAL_LOAN);
        when(debt.currency()).thenReturn(USD);
        when(debt.anchorDate()).thenReturn(TODAY.minusDays(7));
        when(debt.balanceSource()).thenReturn(BalanceSource.CONFIRMED);
    }

    private void derived(String balance) {
        DebtFacts facts = mock(DebtFacts.class);
        when(facts.balance()).thenReturn(usd(balance));
        when(balances.factsFor(debt)).thenReturn(facts);
    }

    @Test
    void anchorsTheBanksFigureOnItsDay() {
        derived("4900.00");

        DebtBankService.Recorded recorded =
                bank.recordFromSync(HOUSEHOLD, DEBT, usd("4800.00"), TODAY.minusDays(1));

        assertThat(recorded).isEqualTo(DebtBankService.Recorded.RECORDED);
        verify(service)
                .reanchor(
                        HOUSEHOLD,
                        debt,
                        usd("4800.00"),
                        TODAY.minusDays(1),
                        BalanceSource.LINKED_STATEMENT,
                        null);
        verify(debts).saveAndFlush(debt);
    }

    @Test
    void neverAnchorsInTheFuture() {
        derived("4900.00");

        bank.record(HOUSEHOLD, DEBT, usd("4800.00"), TODAY.plusDays(2));

        verify(service)
                .reanchor(
                        HOUSEHOLD,
                        debt,
                        usd("4800.00"),
                        TODAY,
                        BalanceSource.LINKED_STATEMENT,
                        null);
    }

    @Test
    void changesNothingForTheSameFigureOnTheSameDay() {
        when(debt.anchorDate()).thenReturn(TODAY);
        when(debt.balanceSource()).thenReturn(BalanceSource.LINKED_STATEMENT);
        derived("4800.00");

        assertThat(bank.recordFromSync(HOUSEHOLD, DEBT, usd("4800.0000"), TODAY))
                .isEqualTo(DebtBankService.Recorded.UNCHANGED);
        verify(service, never()).reanchor(any(), any(), any(), any(), any(), any());
        verify(debts, never()).saveAndFlush(any());
    }

    @Test
    void recordsANewFigureOnTheSameDay() {
        when(debt.anchorDate()).thenReturn(TODAY);
        when(debt.balanceSource()).thenReturn(BalanceSource.LINKED_STATEMENT);
        derived("4800.00");

        assertThat(bank.recordFromSync(HOUSEHOLD, DEBT, usd("4650.00"), TODAY))
                .isEqualTo(DebtBankService.Recorded.RECORDED);
    }

    @Test
    void leavesALaterAnchorStanding() {
        assertThat(bank.recordFromSync(HOUSEHOLD, DEBT, usd("4800.00"), TODAY.minusDays(8)))
                .isEqualTo(DebtBankService.Recorded.OLDER);
        verify(service, never()).reanchor(any(), any(), any(), any(), any(), any());
    }

    @Test
    void refusesADebtThatCanNoLongerBeKept() {
        when(debt.isArchived()).thenReturn(true);
        assertThat(bank.recordFromSync(HOUSEHOLD, DEBT, usd("1"), TODAY))
                .isEqualTo(DebtBankService.Recorded.NOT_ALLOWED);

        when(debt.isArchived()).thenReturn(false);
        when(debt.isBalanceFromAccount()).thenReturn(true);
        assertThat(bank.recordFromSync(HOUSEHOLD, DEBT, usd("1"), TODAY))
                .isEqualTo(DebtBankService.Recorded.NOT_ALLOWED);

        when(debt.isBalanceFromAccount()).thenReturn(false);
        when(debt.kind()).thenReturn(DebtKind.CREDIT_CARD);
        assertThat(bank.recordFromSync(HOUSEHOLD, DEBT, usd("1"), TODAY))
                .isEqualTo(DebtBankService.Recorded.NOT_ALLOWED);
        verify(service, never()).reanchor(any(), any(), any(), any(), any(), any());
    }

    @Test
    void refusesAFigureInAnotherCurrency() {
        assertThat(
                        bank.recordFromSync(
                                HOUSEHOLD,
                                DEBT,
                                Money.of(BigDecimal.ONE, Currency.getInstance("EUR")),
                                TODAY))
                .isEqualTo(DebtBankService.Recorded.NOT_ALLOWED);
    }

    @Test
    void refusesANegativeFigure() {
        assertThatThrownBy(() -> bank.recordFromSync(HOUSEHOLD, DEBT, usd("-1"), TODAY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requiresAnOpenLoanInTheBanksCurrency() {
        bank.requireLinkable(HOUSEHOLD, DEBT, USD);

        assertThatThrownBy(() -> bank.requireLinkable(HOUSEHOLD, DEBT, Currency.getInstance("EUR")))
                .isInstanceOf(InvalidRequestException.class);
        when(debt.kind()).thenReturn(DebtKind.CREDIT_CARD);
        assertThatThrownBy(() -> bank.requireLinkable(HOUSEHOLD, DEBT, USD))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void offersOnlyOpenLoans() {
        Debt card = mock(Debt.class);
        when(card.kind()).thenReturn(DebtKind.CREDIT_CARD);
        Debt archived = mock(Debt.class);
        when(archived.kind()).thenReturn(DebtKind.INSTALLMENT);
        when(archived.isArchived()).thenReturn(true);
        when(debt.name()).thenReturn("Loan");
        when(debts.findAllForHousehold(HOUSEHOLD, false)).thenReturn(List.of(debt, card, archived));

        assertThat(bank.linkable(HOUSEHOLD))
                .containsExactly(
                        new DebtBankService.LinkableDebt(
                                DEBT, "Loan", DebtType.PERSONAL_LOAN, USD));
    }

    @Test
    void refusesANewDebtOfARevolvingType() {
        assertThatThrownBy(
                        () ->
                                bank.createFromBank(
                                        UUID.randomUUID(),
                                        HOUSEHOLD,
                                        "x",
                                        DebtType.LINE_OF_CREDIT,
                                        usd("1"),
                                        TODAY,
                                        "1",
                                        "1"))
                .isInstanceOf(InvalidRequestException.class);
        verify(service, never()).create(any(), any());
        verify(locks, never()).lock(eq(DEBT), any());
    }
}
