package com.budgetowl.account.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.budgetowl.common.Money;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CardTermsTest {

    private static final Currency GBP = Currency.getInstance("GBP");

    @ParameterizedTest
    @ValueSource(ints = {1, 15, 28, 31})
    void acceptsEveryDayOfAMonth(int day) {
        assertThatCode(() -> new CardTerms(null, day, day, null)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 32, -1})
    void refusesADayNoMonthHas(int day) {
        assertThatIllegalArgumentException().isThrownBy(() -> new CardTerms(null, day, null, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new CardTerms(null, null, day, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.01"})
    void refusesALimitThatIsNotPositive(String limit) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CardTerms(new BigDecimal(limit), null, null, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.001", "1000", "1000.000"})
    void refusesAnAprOutsideTheDebtPlansBounds(String apr) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new CardTerms(null, null, null, new BigDecimal(apr)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "22.900", "999.999"})
    void acceptsAnAprFromZeroUpToTheBound(String apr) {
        assertThatCode(() -> new CardTerms(null, null, null, new BigDecimal(apr)))
                .doesNotThrowAnyException();
    }

    @Test
    void onlyACardHoldsTerms() {
        Account checking = account(AccountType.CHECKING);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> checking.setCardTerms(new CardTerms(null, null, 28, null)));
        assertThatCode(() -> checking.setCardTerms(CardTerms.NONE)).doesNotThrowAnyException();
    }

    @Test
    void aCardsTermsGoWhenItStopsBeingACard() {
        Account card = account(AccountType.CREDIT_CARD);
        card.setCardTerms(new CardTerms(new BigDecimal("5000"), 3, 28, new BigDecimal("22.9")));

        card.changeTypeTo(AccountType.CREDIT_CARD);
        assertThat(card.cardTerms().dueDay()).isEqualTo(28);

        card.changeTypeTo(AccountType.CHECKING);
        assertThat(card.cardTerms()).isEqualTo(CardTerms.NONE);
    }

    private static Account account(AccountType type) {
        return Account.of(Ids.withId(Household.named("Home", GBP)), "Card", type, Money.zero(GBP));
    }
}
