package com.budgetowl.billmatch.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.billmatch.domain.StatementMatch.Decision;
import com.budgetowl.billmatch.domain.StatementMatch.MatchedBill;
import com.budgetowl.billmatch.domain.StatementMatch.Names;
import com.budgetowl.billmatch.domain.StatementMatch.OpenDate;
import com.budgetowl.checkin.domain.RuleMatchKind;
import com.budgetowl.rule.domain.RuleMatcher;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class StatementMatchTest {

    private static final UUID VOLTA = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID GAS = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-4000-8000-0000000000c1");
    private static final UUID SAVINGS = UUID.fromString("00000000-0000-4000-8000-0000000000c2");
    private static final LocalDate DUE = LocalDate.of(2026, 11, 1);

    private static OpenDate fixed(LocalDate due, String amount) {
        return new OpenDate(due, new BigDecimal(amount), null, false);
    }

    private static OpenDate varies(LocalDate due, String amount, String giveOrTake) {
        return new OpenDate(due, new BigDecimal(amount), new BigDecimal(giveOrTake), false);
    }

    private static Candidate name(UUID id, RuleMatchKind kind, String text, UUID account) {
        return new Candidate(id, kind, RuleMatcher.fold(text), account, null, null, null, null);
    }

    @Nested
    class TheNamePicksTheBill {

        private final UUID contains = UUID.randomUUID();
        private final UUID starts = UUID.randomUUID();
        private final UUID exactly = UUID.randomUUID();
        private final UUID onlyInSavings = UUID.randomUUID();

        private final Names names =
                Names.of(
                        List.of(
                                name(contains, RuleMatchKind.CONTAINS, "volta", null),
                                name(starts, RuleMatchKind.STARTS_WITH, "Mapleton Elec", null),
                                name(exactly, RuleMatchKind.EXACT, "PIONEER GAS", null),
                                name(onlyInSavings, RuleMatchKind.CONTAINS, "gas co", SAVINGS)),
                        Map.of(contains, VOLTA, starts, VOLTA, exactly, GAS, onlyInSavings, GAS));

        @Test
        void contains_ignores_case_and_where_the_text_falls() {
            assertThat(names.billsFor("Pmt VOLTA Pioneer 1103", CHECKING)).containsExactly(VOLTA);
            assertThat(names.billsFor("vOlTa", CHECKING)).containsExactly(VOLTA);
        }

        @Test
        void starts_with_needs_the_start() {
            assertThat(names.billsFor("MAPLETON ELECTRIC CO", CHECKING)).containsExactly(VOLTA);
            assertThat(names.billsFor("PMT MAPLETON ELECTRIC", CHECKING)).isEmpty();
        }

        @Test
        void is_exactly_needs_the_whole_name_trimmed() {
            assertThat(names.billsFor("  pioneer gas ", CHECKING)).containsExactly(GAS);
            assertThat(names.billsFor("PIONEER GAS 1103", CHECKING)).isEmpty();
        }

        @Test
        void a_name_limited_to_an_account_matches_only_there() {
            assertThat(names.billsFor("Metro Gas Co", SAVINGS)).containsExactly(GAS);
            assertThat(names.billsFor("Metro Gas Co", CHECKING)).isEmpty();
        }

        @Test
        void two_names_of_one_bill_are_one_bill_and_a_row_both_bills_name_is_both() {
            assertThat(names.billsFor("MAPLETON ELECTRIC VOLTA", CHECKING)).containsExactly(VOLTA);
            assertThat(names.billsFor("VOLTA PIONEER GAS", CHECKING)).containsExactly(VOLTA);
            assertThat(names.billsFor("PIONEER GAS", CHECKING)).containsExactly(GAS);
            Names shared =
                    Names.of(
                            List.of(
                                    name(contains, RuleMatchKind.CONTAINS, "volta", null),
                                    name(exactly, RuleMatchKind.CONTAINS, "volta", null)),
                            Map.of(contains, VOLTA, exactly, GAS));
            assertThat(shared.billsFor("VOLTA", CHECKING)).containsExactly(VOLTA, GAS);
        }

        @Test
        void no_payee_and_no_name_match_nothing() {
            assertThat(names.billsFor(null, CHECKING)).isEmpty();
            assertThat(names.billsFor("  ", CHECKING)).isEmpty();
            assertThat(names.billsFor("ENT", CHECKING))
                    .as("never the amount, never a guess")
                    .isEmpty();
            assertThat(Names.of(List.of(), Map.of()).billsFor("VOLTA", CHECKING)).isEmpty();
        }

        @Test
        void a_name_with_no_bill_is_skipped() {
            Names orphan =
                    Names.of(
                            List.of(name(contains, RuleMatchKind.CONTAINS, "volta", null)),
                            Map.of());
            assertThat(orphan.billsFor("VOLTA", CHECKING)).isEmpty();
        }
    }

    @Nested
    class TheBillsOwnAccount {

        @Test
        void a_bill_paid_from_another_account_is_not_this_rows() {
            assertThat(StatementMatch.eligible(List.of(new MatchedBill(VOLTA, SAVINGS)), CHECKING))
                    .isEmpty();
        }

        @Test
        void a_bill_paid_from_this_account_or_none_is() {
            assertThat(
                            StatementMatch.eligible(
                                    List.of(
                                            new MatchedBill(VOLTA, CHECKING),
                                            new MatchedBill(GAS, null)),
                                    CHECKING))
                    .containsExactly(VOLTA, GAS);
        }

        @Test
        void the_same_bill_twice_is_one() {
            assertThat(
                            StatementMatch.eligible(
                                    List.of(
                                            new MatchedBill(VOLTA, null),
                                            new MatchedBill(VOLTA, null)),
                                    CHECKING))
                    .containsExactly(VOLTA);
        }

        @Test
        void a_bill_needs_an_id() {
            assertThatThrownBy(() -> new MatchedBill(null, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    class TheWindow {

        @Test
        void a_due_date_up_to_ten_days_before_the_row_is_in_and_eleven_is_out() {
            assertThat(StatementMatch.inWindow(DUE, DUE.plusDays(10))).isTrue();
            assertThat(StatementMatch.inWindow(DUE, DUE.plusDays(11))).isFalse();
        }

        @Test
        void a_due_date_up_to_five_days_after_the_row_is_in_and_six_is_out() {
            assertThat(StatementMatch.inWindow(DUE, DUE.minusDays(5))).isTrue();
            assertThat(StatementMatch.inWindow(DUE, DUE.minusDays(6))).isFalse();
        }

        @Test
        void the_due_date_itself_is_in() {
            assertThat(StatementMatch.inWindow(DUE, DUE)).isTrue();
        }
    }

    @Nested
    class Deciding {

        @Test
        void one_date_and_the_exact_amount_is_a_mark() {
            OpenDate only = fixed(DUE, "65.00");
            Decision decision =
                    StatementMatch.decide(
                            VOLTA, List.of(only), DUE.plusDays(2), new BigDecimal("-65.00"));
            assertThat(decision).isEqualTo(new Decision.Mark(VOLTA, only));
        }

        @Test
        void a_fixed_amount_a_cent_off_either_way_is_asked() {
            List<OpenDate> open = List.of(fixed(DUE, "65.00"));
            assertThat(StatementMatch.decide(VOLTA, open, DUE, new BigDecimal("-65.01")))
                    .isEqualTo(new Decision.Ask(AskReason.OUT_OF_RANGE, VOLTA, DUE));
            assertThat(StatementMatch.decide(VOLTA, open, DUE, new BigDecimal("-64.99")))
                    .isEqualTo(new Decision.Ask(AskReason.OUT_OF_RANGE, VOLTA, DUE));
        }

        @Test
        void an_amount_that_varies_is_in_at_both_ends_and_out_past_them() {
            List<OpenDate> open = List.of(varies(DUE, "70.00", "10.00"));
            assertThat(StatementMatch.decide(VOLTA, open, DUE, new BigDecimal("-60.00")))
                    .isInstanceOf(Decision.Mark.class);
            assertThat(StatementMatch.decide(VOLTA, open, DUE, new BigDecimal("-80.00")))
                    .isInstanceOf(Decision.Mark.class);
            assertThat(StatementMatch.decide(VOLTA, open, DUE, new BigDecimal("-59.99")))
                    .isEqualTo(new Decision.Ask(AskReason.OUT_OF_RANGE, VOLTA, DUE));
            assertThat(StatementMatch.decide(VOLTA, open, DUE, new BigDecimal("-80.01")))
                    .isEqualTo(new Decision.Ask(AskReason.OUT_OF_RANGE, VOLTA, DUE));
        }

        @Test
        void the_owners_case_142_on_a_60_to_80_bill_is_asked() {
            List<OpenDate> open = List.of(varies(DUE, "70.00", "10.00"));
            assertThat(
                            StatementMatch.decide(
                                    VOLTA, open, DUE.plusDays(2), new BigDecimal("-142.10")))
                    .isEqualTo(new Decision.Ask(AskReason.OUT_OF_RANGE, VOLTA, DUE));
        }

        @Test
        void two_dates_in_the_window_are_asked_about_the_earlier() {
            List<OpenDate> open = List.of(fixed(DUE.plusDays(7), "20.00"), fixed(DUE, "20.00"));
            assertThat(
                            StatementMatch.decide(
                                    VOLTA, open, DUE.plusDays(4), new BigDecimal("-20.00")))
                    .isEqualTo(new Decision.Ask(AskReason.TWO_DATES, VOLTA, DUE));
        }

        @Test
        void no_date_in_the_window_is_asked_even_with_dates_further_off() {
            List<OpenDate> open =
                    List.of(fixed(DUE.minusMonths(1), "65.00"), fixed(DUE.plusMonths(1), "65.00"));
            assertThat(StatementMatch.decide(VOLTA, open, DUE, new BigDecimal("-65.00")))
                    .isEqualTo(new Decision.Ask(AskReason.NO_DATE, VOLTA, null));
            assertThat(StatementMatch.decide(VOLTA, List.of(), DUE, new BigDecimal("-65.00")))
                    .isEqualTo(new Decision.Ask(AskReason.NO_DATE, VOLTA, null));
        }

        @Test
        void a_monthly_bill_has_one_date_in_the_window_whatever_the_day() {
            for (int day = 0; day < 31; day++) {
                LocalDate row = DUE.plusDays(day - 15);
                List<OpenDate> open =
                        List.of(
                                fixed(DUE.minusMonths(1), "65.00"),
                                fixed(DUE, "65.00"),
                                fixed(DUE.plusMonths(1), "65.00"));
                assertThat(StatementMatch.decide(VOLTA, open, row, new BigDecimal("-65.00")))
                        .as("row on %s", row)
                        .isNotEqualTo(
                                new Decision.Ask(AskReason.TWO_DATES, VOLTA, DUE.minusMonths(1)))
                        .isNotEqualTo(new Decision.Ask(AskReason.TWO_DATES, VOLTA, DUE));
            }
        }
    }

    @Nested
    class TheRange {

        @Test
        void a_fixed_range_is_one_amount() {
            OpenDate date = fixed(DUE, "65.00");
            assertThat(date.low()).isEqualByComparingTo("65.00");
            assertThat(date.high()).isEqualByComparingTo("65.00");
        }

        @Test
        void a_range_never_goes_below_zero() {
            OpenDate date = varies(DUE, "5.00", "10.00");
            assertThat(date.low()).isEqualByComparingTo("0");
            assertThat(date.high()).isEqualByComparingTo("15.00");
        }

        @Test
        void an_open_date_needs_its_date_and_amount() {
            assertThatThrownBy(() -> new OpenDate(null, BigDecimal.ONE, null, false))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> new OpenDate(DUE, null, null, false))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    class TheQuestionsChoice {

        @Test
        void is_the_one_in_the_window_or_the_earliest_there() {
            OpenDate first = fixed(DUE, "20.00");
            OpenDate second = fixed(DUE.plusDays(7), "20.00");
            assertThat(StatementMatch.choiceFor(List.of(second, first), DUE.plusDays(4)))
                    .contains(first);
        }

        @Test
        void else_the_nearest_at_all_and_the_earlier_of_two_as_near() {
            OpenDate before = fixed(DUE.minusDays(20), "65.00");
            OpenDate after = fixed(DUE.plusDays(20), "65.00");
            OpenDate further = fixed(DUE.plusDays(30), "65.00");
            assertThat(StatementMatch.choiceFor(List.of(further, after, before), DUE))
                    .contains(before);
            assertThat(StatementMatch.choiceFor(List.of(further, after), DUE)).contains(after);
        }

        @Test
        void is_nothing_with_no_unpaid_date() {
            assertThat(StatementMatch.choiceFor(List.of(), DUE)).isEmpty();
        }
    }

    /** Several bills by name (0.8.2): the account, then the amount and the date; never a guess. */
    @Nested
    class SeveralBills {

        private final UUID mine = VOLTA;
        private final UUID moms = GAS;

        @Test
        void the_one_tied_to_the_rows_account_is_decided_alone() {
            Decision decision =
                    StatementMatch.decideAmong(
                            List.of(mine, moms),
                            java.util.Set.of(moms),
                            Map.of(
                                    mine, List.of(fixed(DUE, "25.00")),
                                    moms, List.of(fixed(DUE.plusDays(15), "25.00"))),
                            DUE,
                            new BigDecimal("-25.00"));
            // Tied to the row's account, the other line is never marked, even with its date near.
            assertThat(decision).isEqualTo(new Decision.Ask(AskReason.NO_DATE, moms, null));
        }

        @Test
        void the_accounts_bill_out_of_range_with_a_twin_that_fits_asks_about_both() {
            Decision decision =
                    StatementMatch.decideAmong(
                            List.of(mine, moms),
                            java.util.Set.of(mine),
                            Map.of(
                                    mine, List.of(fixed(DUE, "12.45")),
                                    moms, List.of(fixed(DUE, "104.80"))),
                            DUE,
                            new BigDecimal("-104.80"));
            assertThat(decision).isEqualTo(new Decision.Ask(AskReason.SEVERAL_BILLS, mine, null));
        }

        @Test
        void the_amount_picks_the_one_bill_it_fits() {
            Decision decision =
                    StatementMatch.decideAmong(
                            List.of(mine, moms),
                            java.util.Set.of(),
                            Map.of(
                                    mine, List.of(fixed(DUE, "12.45")),
                                    moms, List.of(fixed(DUE, "104.80"))),
                            DUE,
                            new BigDecimal("-104.80"));
            assertThat(decision).isEqualTo(new Decision.Mark(moms, fixed(DUE, "104.80")));
        }

        @Test
        void a_bill_already_paid_near_the_row_leaves_it_to_its_open_twin() {
            Decision decision =
                    StatementMatch.decideAmong(
                            List.of(mine, moms),
                            java.util.Set.of(),
                            Map.of(mine, List.of(), moms, List.of(fixed(DUE, "25.00"))),
                            DUE,
                            new BigDecimal("-25.00"));
            assertThat(decision).isEqualTo(new Decision.Mark(moms, fixed(DUE, "25.00")));
        }

        @Test
        void two_alike_in_everything_or_neither_fitting_are_asked() {
            Map<UUID, List<OpenDate>> both =
                    Map.of(
                            mine, List.of(fixed(DUE, "25.00")),
                            moms, List.of(fixed(DUE.plusDays(2), "25.00")));
            assertThat(
                            StatementMatch.decideAmong(
                                    List.of(mine, moms),
                                    java.util.Set.of(),
                                    both,
                                    DUE,
                                    new BigDecimal("-25.00")))
                    .isEqualTo(new Decision.Ask(AskReason.SEVERAL_BILLS, mine, null));
            assertThat(
                            StatementMatch.decideAmong(
                                    List.of(mine, moms),
                                    java.util.Set.of(),
                                    both,
                                    DUE,
                                    new BigDecimal("-99.00")))
                    .isEqualTo(new Decision.Ask(AskReason.SEVERAL_BILLS, mine, null));
        }
    }
}
