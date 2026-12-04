package com.budgetowl.checkin.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.checkin.service.CheckInPictures.Expected;
import com.budgetowl.common.Money;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.PaycheckView;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The order of step 1's paycheck lines (decision 7). Ids are random, so a tie broken on the id
 * alone put two same-day paychecks in a different order on every install.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PaycheckOrderTest {

    private static final LocalDate AUG_1 = LocalDate.of(2026, 8, 1);
    private static final LocalDate AUG_8 = LocalDate.of(2026, 8, 8);

    @Test
    void the_earlier_pay_date_comes_first_whatever_the_name() {
        Expected tutoring = paycheck(id(1), "Tutoring", AUG_1);
        Expected freelance = paycheck(id(2), "Freelance", AUG_8);

        assertThat(sorted(freelance, tutoring)).containsExactly(tutoring, freelance);
    }

    @Test
    void paychecks_on_one_day_read_by_source_name_whatever_their_ids() {
        // Tutoring's id sorts first, so an id tiebreak would put it first.
        Expected tutoring = paycheck(id(1), "Tutoring", AUG_1);
        Expected freelance = paycheck(id(2), "Freelance", AUG_1);

        assertThat(sorted(tutoring, freelance)).containsExactly(freelance, tutoring);
        assertThat(sorted(freelance, tutoring)).containsExactly(freelance, tutoring);
    }

    @Test
    void the_name_is_compared_without_case() {
        Expected lower = paycheck(id(1), "tutoring", AUG_1);
        Expected upper = paycheck(id(2), "Freelance", AUG_1);

        assertThat(sorted(lower, upper)).containsExactly(upper, lower);
    }

    @Test
    void two_sources_with_one_name_fall_back_to_the_id() {
        Expected second = paycheck(id(2), "Salary", AUG_1);
        Expected first = paycheck(id(1), "salary", AUG_1);

        assertThat(sorted(second, first)).containsExactly(first, second);
    }

    private static List<Expected> sorted(Expected... arrivals) {
        List<Expected> list = new ArrayList<>(List.of(arrivals));
        list.sort(Expected.ORDER);
        return list;
    }

    private static UUID id(int n) {
        return new UUID(0L, n);
    }

    private static Expected paycheck(UUID sourceId, String name, LocalDate payDate) {
        Money planned = Money.of("100.00", "USD");
        IncomeView source =
                new IncomeView(
                        sourceId,
                        name,
                        planned,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        true,
                        null,
                        null,
                        List.of(payDate),
                        List.of(),
                        planned,
                        null,
                        null,
                        0L);
        return new Expected(
                source, new PaycheckView(sourceId, payDate, planned, null, null, false, false));
    }
}
