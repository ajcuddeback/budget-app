package com.budgetowl.income.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class IncomeTermsTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency JPY = Currency.getInstance("JPY");
    private static final Recurrence WEEKLY = Recurrence.weekly(DayOfWeek.FRIDAY);

    @Test
    void anHourlyPaycheckIsTheRateTimesTheLowEndOfTheHours() {
        IncomeTerms terms = hourly(null, "18.50", "20", "40", USD);

        assertThat(terms.paycheck(WEEKLY, USD).amount()).isEqualByComparingTo("370.00");
        assertThat(terms.maxPaycheck(WEEKLY, USD).orElseThrow().amount())
                .isEqualByComparingTo("740.00");
    }

    @Test
    void aPaycheckCoversTheWeeksItsScheduleDoes() {
        IncomeTerms terms = hourly(null, "10.00", "30", "30", USD);

        assertThat(
                        terms.paycheck(
                                        Recurrence.fortnightly(
                                                DayOfWeek.FRIDAY, LocalDate.of(2099, 1, 2)),
                                        USD)
                                .amount())
                .isEqualByComparingTo("600.00");
        assertThat(terms.paycheck(Recurrence.monthly(28), USD).amount())
                .isEqualByComparingTo("1300.00");
        assertThat(terms.paycheck(Recurrence.yearly(12, 20), USD).amount())
                .isEqualByComparingTo("15600.00");
    }

    @Test
    void aPaycheckEveryFewMonthsCoversThatManyMonthsOfWeeks() {
        IncomeTerms terms = hourly(null, "10.00", "30", "30", USD);
        LocalDate first = LocalDate.of(2099, 1, 31);

        // 300 a week × 52 × N ÷ 12: a quarter is three months' 1,300, half a year six.
        assertThat(terms.paycheck(Recurrence.everyFewMonths(3, first), USD).amount())
                .isEqualByComparingTo("3900.00");
        assertThat(terms.paycheck(Recurrence.everyFewMonths(6, first), USD).amount())
                .isEqualByComparingTo("7800.00");
        // 17.33 × 21.5 = 372.595 a week; × 104 ÷ 12 = 3,229.1566…, rounded to the cent.
        assertThat(
                        hourly(null, "17.33", "21.5", "30", USD)
                                .paycheck(Recurrence.everyFewMonths(2, first), USD)
                                .amount())
                .isEqualByComparingTo("3229.16");
    }

    @Test
    void anHourlyPaycheckIsRoundedToAnAmountAPaycheckCouldBe() {
        // 17.33 × 21.5 = 372.595, a cent that no bank pays out.
        assertThat(hourly(null, "17.33", "21.5", "30", USD).paycheck(WEEKLY, USD).amount())
                .isEqualByComparingTo("372.60");
        // 13.1 × 20 × 52 / 12 = 1135.333…
        assertThat(
                        hourly(null, "13.10", "20", "30", USD)
                                .paycheck(Recurrence.monthly(1), USD)
                                .amount())
                .isEqualByComparingTo("1135.33");
        assertThat(hourly(null, "1001.5", "1", "2", JPY).paycheck(WEEKLY, JPY).amount())
                .isEqualByComparingTo("1002");
    }

    @Test
    void aFixedAmountIsItselfWhateverTheSchedule() {
        IncomeTerms terms = fixed(null, "2400.00");

        assertThat(terms.paycheck(Recurrence.monthly(28), USD).amount())
                .isEqualByComparingTo("2400.00");
        assertThat(terms.maxPaycheck(Recurrence.monthly(28), USD)).isEmpty();
    }

    @Test
    void eachDateUsesTheLatestTermsThatStartedOnOrBeforeIt() {
        IncomeTerms always = fixed(null, "500.00");
        IncomeTerms raise = fixed(LocalDate.of(2099, 3, 13), "600.00");
        IncomeTerms later = fixed(LocalDate.of(2099, 6, 1), "700.00");
        List<IncomeTerms> all = List.of(later, always, raise);

        assertThat(IncomeTerms.inEffectOn(all, LocalDate.of(1990, 1, 1))).isSameAs(always);
        assertThat(IncomeTerms.inEffectOn(all, LocalDate.of(2099, 3, 12))).isSameAs(always);
        assertThat(IncomeTerms.inEffectOn(all, LocalDate.of(2099, 3, 13))).isSameAs(raise);
        assertThat(IncomeTerms.inEffectOn(all, LocalDate.of(2099, 7, 1))).isSameAs(later);
        assertThat(IncomeTerms.latest(all)).isSameAs(later);
    }

    @Test
    void hoursAreARangeWithinAWeek() {
        assertThatIllegalArgumentException().isThrownBy(() -> hourly(null, "10", "30", "20", USD));
        assertThatIllegalArgumentException().isThrownBy(() -> hourly(null, "10", "0", "0", USD));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> hourly(null, "10", "1", "168.5", USD));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> hourly(null, "10", "1", "2.125", USD));
        assertThat(hourly(null, "10", "0", "168", USD).paycheck(WEEKLY, USD).amount())
                .isEqualByComparingTo("0");
    }

    private static IncomeTerms fixed(LocalDate from, String amount) {
        return IncomeTerms.fixed(source(), from, Money.of(amount, "USD"), USD);
    }

    private static IncomeTerms hourly(
            LocalDate from, String rate, String min, String max, Currency currency) {
        return IncomeTerms.hourly(
                source(),
                from,
                Money.of(new BigDecimal(rate), currency),
                new BigDecimal(min),
                new BigDecimal(max),
                currency);
    }

    private static IncomeSource source() {
        Household household = Ids.withId(Household.named("Ada and Grace", USD));
        return Ids.withId(IncomeSource.of(household, "Wages", Money.of("0", "USD"), WEEKLY, USD));
    }
}
