package com.budgetowl.bank.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What a bank says is owed on a loan, whichever sign it uses (rule 32b). */
class LoanBalanceTest {

    private static final Currency USD = Currency.getInstance("USD");

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"-4800.00, 4800.00", "4800.00, 4800.00", "0, 0", "-0.01, 0.01"})
    void owesTheSizeOfTheBanksFigure(String bank, String owed) {
        Money result = LoanBalance.owed(Money.of(new BigDecimal(bank), USD));

        assertThat(result).isEqualTo(Money.of(new BigDecimal(owed), USD));
        assertThat(result.isNegative()).isFalse();
    }

    @Test
    void keepsTheCurrency() {
        Currency gbp = Currency.getInstance("GBP");
        assertThat(LoanBalance.owed(Money.of(new BigDecimal("-1"), gbp)).currency()).isEqualTo(gbp);
    }

    private static BankLoanLink link() {
        return BankLoanLink.of(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "a".repeat(64),
                "Riverbank",
                "Personal Loan",
                false);
    }

    @Test
    void aLinkKeepsWhatIsOwedAndClearsItsFlag() {
        BankLoanLink link = link();
        link.flagged(LoanLinkFlag.MISSING);
        Instant at = Instant.parse("2026-12-20T10:00:00Z");

        link.bankSays(Money.of(new BigDecimal("4800.00"), USD), at);

        assertThat(link.flag()).isEmpty();
        assertThat(link.bankBalance(USD)).contains(Money.of(new BigDecimal("4800.00"), USD));
        assertThat(link.balanceAt()).isEqualTo(at);
        assertThat(link.createdDebt()).isFalse();
        assertThat(link.toString()).doesNotContain("Riverbank", "4800");
    }

    @Test
    void aLinkKeepsWhatItWasMadeWith() {
        UUID household = UUID.randomUUID();
        UUID connection = UUID.randomUUID();
        UUID debt = UUID.randomUUID();

        BankLoanLink link =
                BankLoanLink.of(
                        household, connection, debt, "b".repeat(64), "Riverbank", "Loan", true);

        assertThat(link.householdId()).isEqualTo(household);
        assertThat(link.connectionId()).isEqualTo(connection);
        assertThat(link.debtId()).isEqualTo(debt);
        assertThat(link.providerAccountHash()).isEqualTo("b".repeat(64));
        assertThat(link.bankName()).isEqualTo("Riverbank");
        assertThat(link.accountName()).isEqualTo("Loan");
        assertThat(link.createdDebt()).isTrue();
        assertThat(link.id()).isNull();
        assertThat(link.toString()).isEqualTo("BankLoanLink[id=null]");
    }

    @Test
    void aLinkRefusesANegativeFigure() {
        assertThatThrownBy(
                        () ->
                                link().bankSays(
                                                Money.of(new BigDecimal("-1"), USD),
                                                Instant.parse("2026-12-20T10:00:00Z")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aLinkHasNoFigureUntilTheBankGivesOne() {
        BankLoanLink link = link();
        assertThat(link.bankBalance(USD)).isEmpty();
        assertThat(link.flag()).isEmpty();
        link.flagged(LoanLinkFlag.CURRENCY_MISMATCH);
        assertThat(link.flag()).contains(LoanLinkFlag.CURRENCY_MISMATCH);
    }
}
