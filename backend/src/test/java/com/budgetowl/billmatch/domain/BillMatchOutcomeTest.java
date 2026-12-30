package com.budgetowl.billmatch.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.billmatch.domain.BillMatchOutcome.Kind;
import com.budgetowl.checkin.domain.RuleMatchKind;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BillMatchOutcomeTest {

    private static final UUID HOME = UUID.randomUUID();
    private static final UUID ROW = UUID.randomUUID();
    private static final UUID BILL = UUID.randomUUID();
    private static final UUID ADA = UUID.randomUUID();
    private static final LocalDate DUE = LocalDate.of(2026, 11, 1);
    private static final Instant NOW = Instant.parse("2026-11-03T12:00:00Z");

    @Test
    void a_mark_names_its_bill_and_date_and_what_a_fill_replaced() {
        BillMatchOutcome mark =
                BillMatchOutcome.marked(HOME, ROW, BILL, DUE, new BigDecimal("64.00"), ADA);

        assertThat(mark.kind()).isEqualTo(Kind.MARKED);
        assertThat(mark.householdId()).isEqualTo(HOME);
        assertThat(mark.transactionId()).isEqualTo(ROW);
        assertThat(mark.billId()).contains(BILL);
        assertThat(mark.dueDate()).contains(DUE);
        assertThat(mark.paidBeforeFill()).contains(new BigDecimal("64.00"));
        assertThat(mark.reason()).isEmpty();
        assertThat(mark.reviewedAt()).isEmpty();
        assertThat(mark.toString()).doesNotContain(BILL.toString()).contains("MARKED");
    }

    @Test
    void a_mark_needs_its_bill_and_date() {
        assertThatThrownBy(() -> BillMatchOutcome.marked(HOME, ROW, null, DUE, null, ADA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BillMatchOutcome.marked(HOME, ROW, BILL, null, null, ADA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BillMatchOutcome.marked(null, ROW, BILL, DUE, null, ADA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BillMatchOutcome.marked(HOME, null, BILL, DUE, null, ADA))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void reviewing_a_mark_is_kept_once() {
        BillMatchOutcome mark = BillMatchOutcome.marked(HOME, ROW, BILL, DUE, null, ADA);

        mark.reviewed(NOW);
        mark.reviewed(NOW.plusSeconds(60));

        assertThat(mark.reviewedAt()).contains(NOW);
    }

    @Test
    void only_a_mark_is_reviewed() {
        BillMatchOutcome ask =
                BillMatchOutcome.asked(HOME, ROW, AskReason.NO_DATE, BILL, null, ADA);

        ask.reviewed(NOW);

        assertThat(ask.reviewedAt()).isEmpty();
    }

    @Test
    void undoing_a_mark_refuses_the_row_and_forgets_the_fill() {
        BillMatchOutcome mark =
                BillMatchOutcome.marked(HOME, ROW, BILL, DUE, new BigDecimal("64.00"), ADA);

        mark.refused(ADA);

        assertThat(mark.kind()).isEqualTo(Kind.REFUSED);
        assertThat(mark.paidBeforeFill()).isEmpty();
    }

    @Test
    void a_question_has_its_reason_and_is_settled_or_refused_once() {
        BillMatchOutcome ask =
                BillMatchOutcome.asked(HOME, ROW, AskReason.OUT_OF_RANGE, BILL, DUE, ADA);
        assertThat(ask.kind()).isEqualTo(Kind.ASKED);
        assertThat(ask.reason()).contains(AskReason.OUT_OF_RANGE);

        ask.settled(BILL, DUE.plusDays(7), ADA);

        assertThat(ask.kind()).isEqualTo(Kind.SETTLED);
        assertThat(ask.reason()).isEmpty();
        assertThat(ask.dueDate()).contains(DUE.plusDays(7));
        assertThatThrownBy(() -> ask.settled(BILL, DUE, ADA))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ask.refused(ADA)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void not_this_bill_refuses_a_question() {
        BillMatchOutcome ask =
                BillMatchOutcome.asked(HOME, ROW, AskReason.SEVERAL_BILLS, BILL, null, ADA);

        ask.refused(ADA);

        assertThat(ask.kind()).isEqualTo(Kind.REFUSED);
        assertThat(ask.reason()).isEmpty();
        assertThatThrownBy(() -> ask.refused(ADA)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_question_needs_its_reason_and_settling_needs_a_bill_and_date() {
        assertThatThrownBy(() -> BillMatchOutcome.asked(HOME, ROW, null, BILL, null, ADA))
                .isInstanceOf(NullPointerException.class);
        BillMatchOutcome ask =
                BillMatchOutcome.asked(HOME, ROW, AskReason.NO_DATE, null, null, ADA);
        assertThat(ask.billId()).isEmpty();
        assertThatThrownBy(() -> ask.settled(null, DUE, ADA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ask.settled(BILL, null, ADA))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void a_statement_name_is_made_and_copied_with_its_parts() {
        UUID account = UUID.randomUUID();
        UUID rule = UUID.randomUUID();
        BillStatementName made =
                BillStatementName.of(HOME, BILL, RuleMatchKind.CONTAINS, "VOLTA", account, ADA);
        assertThat(made.householdId()).isEqualTo(HOME);
        assertThat(made.billId()).isEqualTo(BILL);
        assertThat(made.matchKind()).isEqualTo(RuleMatchKind.CONTAINS);
        assertThat(made.matchText()).isEqualTo("VOLTA");
        assertThat(made.accountId()).contains(account);
        assertThat(made.chargeRuleId()).isEmpty();
        assertThat(made.toString()).doesNotContain("VOLTA");

        BillStatementName copy =
                BillStatementName.copyOf(HOME, BILL, "VOLTA PIONEER", account, rule, ADA);
        assertThat(copy.matchKind()).isEqualTo(RuleMatchKind.EXACT);
        assertThat(copy.chargeRuleId()).contains(rule);
        UUID other = UUID.randomUUID();
        copy.moveTo(other);
        assertThat(copy.billId()).isEqualTo(other);
        assertThatThrownBy(() -> copy.moveTo(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BillStatementName.copyOf(HOME, BILL, "x", null, null, ADA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BillStatementName.of(HOME, BILL, null, "x", null, ADA))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(
                        () ->
                                BillStatementName.of(
                                        HOME, BILL, RuleMatchKind.EXACT, null, null, ADA))
                .isInstanceOf(NullPointerException.class);
        assertThat(
                        BillStatementName.of(HOME, BILL, RuleMatchKind.EXACT, "x", null, ADA)
                                .accountId())
                .isEmpty();
    }
}
