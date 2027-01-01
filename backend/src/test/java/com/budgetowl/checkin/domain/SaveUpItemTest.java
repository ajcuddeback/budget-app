package com.budgetowl.checkin.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The check-in's saving-up item (#212, D14): its key, its two answers, and the amount only
 * completion writes.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SaveUpItemTest {

    private static final UUID BILL = UUID.fromString("00000000-0000-0000-0000-00000000000d");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID ADA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final YearMonth MARCH = YearMonth.of(2026, 3);

    @Test
    void the_key_names_the_bill_and_the_month_and_nothing_else_parses() {
        String key = ItemKeys.saveUp(BILL, MARCH);
        assertThat(key).isEqualTo("save." + BILL + ".2026-03");
        ItemKeys.Parsed parsed = ItemKeys.parse(key).orElseThrow();
        assertThat(parsed.kind()).isEqualTo(ItemKind.SAVE_UP);
        assertThat(parsed.billId()).isEqualTo(BILL);
        assertThat(parsed.dueDate()).isEqualTo(LocalDate.of(2026, 3, 1));

        assertThat(ItemKeys.parse("save." + BILL + ".2026-13")).isEmpty();
        assertThat(ItemKeys.parse("save." + BILL + ".2026-03-01")).isEmpty();
        assertThat(ItemKeys.parse("save." + BILL.toString().toUpperCase() + ".2026-03")).isEmpty();
        assertThat(ItemKeys.parse("save.not-a-uuid.2026-03")).isEmpty();
    }

    @Test
    void set_aside_takes_an_account_and_leave_takes_none() {
        CheckInAnswer answer = CheckInAnswer.aboutSaveUp(checkIn(), BILL, MARCH);
        answer.record(AnswerChoice.SET_ASIDE, AnswerShape.saveUp(ACCOUNT), null, ADA);
        assertThat(answer.itemKey()).isEqualTo(ItemKeys.saveUp(BILL, MARCH));
        assertThat(answer.accountId()).contains(ACCOUNT);
        assertThat(answer.billId()).contains(BILL);
        assertThat(answer.amount()).isEmpty();

        answer.record(AnswerChoice.LEAVE, AnswerShape.none(), null, ADA);
        assertThat(answer.accountId()).isEmpty();
        // The subject stays: the bill and the month.
        assertThat(answer.billId()).contains(BILL);

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> answer.record(AnswerChoice.SET_ASIDE, AnswerShape.none(), null, ADA));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                answer.record(
                                        AnswerChoice.LEAVE,
                                        AnswerShape.saveUp(ACCOUNT),
                                        null,
                                        ADA));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () ->
                                answer.record(
                                        AnswerChoice.SET_ASIDE,
                                        AnswerShape.allocation(null, null, BigDecimal.TEN, ACCOUNT),
                                        null,
                                        ADA));
    }

    @Test
    void only_completion_writes_what_was_set_aside() {
        CheckInAnswer answer = CheckInAnswer.aboutSaveUp(checkIn(), BILL, MARCH);
        answer.record(AnswerChoice.LEAVE, AnswerShape.none(), null, ADA);
        assertThatIllegalStateException()
                .isThrownBy(() -> answer.setAsideRecorded(new BigDecimal("100")));

        answer.record(AnswerChoice.SET_ASIDE, AnswerShape.saveUp(ACCOUNT), null, ADA);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> answer.setAsideRecorded(BigDecimal.ZERO));
        answer.setAsideRecorded(new BigDecimal("100"));
        assertThat(answer.amount()).contains(new BigDecimal("100"));
    }

    @Test
    void no_other_kind_takes_an_account_for_set_aside() {
        assertThat(ItemKind.SAVE_UP.accepts(AnswerChoice.SET_ASIDE)).isTrue();
        assertThat(ItemKind.SAVE_UP.accepts(AnswerChoice.LEAVE)).isTrue();
        assertThat(ItemKind.SAVE_UP.accepts(AnswerChoice.MARK_PAID)).isFalse();
        assertThat(ItemKind.ALLOCATION.accepts(AnswerChoice.SET_ASIDE)).isFalse();
    }

    private static CheckIn checkIn() {
        Household household =
                Ids.withId(
                        Household.named("Ada and Grace", Currency.getInstance("GBP")),
                        UUID.fromString("00000000-0000-0000-0000-00000000000a"));
        LocalDate monday = LocalDate.of(2026, 3, 2);
        return Ids.withId(
                CheckIn.start(
                        household,
                        IsoWeek.startingOn(monday),
                        monday,
                        ADA,
                        Instant.parse("2026-03-08T18:00:00Z")),
                UUID.fromString("00000000-0000-0000-0000-00000000000b"));
    }
}
