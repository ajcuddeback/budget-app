package com.budgetowl.planner.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.service.ChangePayloads.BillAdd;
import com.budgetowl.planner.service.ChangePayloads.BillEdit;
import com.budgetowl.planner.service.ChangePayloads.DebtPlanEdit;
import com.budgetowl.planner.service.ChangePayloads.GoalEdit;
import com.budgetowl.planner.service.ChangePayloads.Nothing;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ChangePayloadsTest {

    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    private static final String MONTHLY = "{\"kind\":\"MONTHLY\",\"dayOfMonth\":10}";

    @Test
    void a_new_bill_binds_with_its_amount_as_a_string() {
        var payload =
                ChangePayloads.parseForWrite(
                        TargetType.BILL,
                        ChangeKind.ADD,
                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":"
                                + MONTHLY
                                + "}",
                        VALIDATOR);

        assertThat(payload).isInstanceOf(BillAdd.class);
        assertThat(((BillAdd) payload).expectedAmount()).isEqualTo("40.00");
    }

    @Test
    void an_amount_that_is_a_json_number_is_refused_and_never_read_through_a_double() {
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.BILL,
                                        ChangeKind.EDIT,
                                        "{\"expectedAmount\":12.5}",
                                        VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void an_unknown_field_is_refused_rather_than_ignored() {
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.BILL,
                                        ChangeKind.EDIT,
                                        "{\"expectedAmount\":\"12.50\",\"householdId\":\"x\"}",
                                        VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void a_negative_or_over_precise_amount_is_refused() {
        for (String amount : new String[] {"-1", "1.00001", "1e3", "", " 5", "1,5"}) {
            assertThatThrownBy(
                            () ->
                                    ChangePayloads.parseForWrite(
                                            TargetType.DEBT_PLAN,
                                            ChangeKind.EDIT,
                                            "{\"extraAmount\":\"" + amount + "\"}",
                                            VALIDATOR))
                    .as(amount)
                    .isInstanceOf(InvalidRequestException.class);
        }
    }

    @Test
    void an_edit_that_changes_nothing_is_refused() {
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.BILL, ChangeKind.EDIT, "{}", VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void a_schedule_the_real_write_would_refuse_is_refused() {
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.BILL,
                                        ChangeKind.EDIT,
                                        "{\"schedule\":{\"kind\":\"MONTHLY\"}}",
                                        VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void a_goal_change_is_an_edit_with_a_month_and_an_amount_string_and_nothing_else() {
        assertThat(ChangePayloads.shapeOf(TargetType.GOAL, ChangeKind.ADD)).isEmpty();
        assertThat(ChangePayloads.shapeOf(TargetType.GOAL, ChangeKind.REMOVE)).isEmpty();
        assertThat(
                        ChangePayloads.parseForWrite(
                                TargetType.GOAL,
                                ChangeKind.EDIT,
                                "{\"fromPeriod\":\"2027-03\",\"monthlyAmount\":\"0\"}",
                                VALIDATOR))
                .isEqualTo(new GoalEdit(java.time.YearMonth.of(2027, 3), "0"));
        for (String payload :
                new String[] {
                    "{}",
                    "{\"fromPeriod\":\"2027-03\"}",
                    "{\"monthlyAmount\":\"5\"}",
                    "{\"fromPeriod\":\"2027-03\",\"monthlyAmount\":5}",
                    "{\"fromPeriod\":\"2027-03\",\"monthlyAmount\":\"-5\"}",
                    "{\"fromPeriod\":\"2027-03\",\"monthlyAmount\":\"5.00001\"}",
                    "{\"fromPeriod\":\"2027-03-01\",\"monthlyAmount\":\"5\"}",
                    "{\"fromPeriod\":[2027,3],\"monthlyAmount\":\"5\"}",
                    "{\"fromPeriod\":\"2027-03\",\"monthlyAmount\":\"5\",\"x\":1}"
                }) {
            assertThatThrownBy(
                            () ->
                                    ChangePayloads.parseForWrite(
                                            TargetType.GOAL, ChangeKind.EDIT, payload, VALIDATOR))
                    .as(payload)
                    .isInstanceOf(InvalidRequestException.class);
        }
    }

    @Test
    void a_removal_needs_nothing_said_and_the_debt_plan_can_only_be_edited() {
        assertThat(
                        ChangePayloads.parseForWrite(
                                TargetType.BILL, ChangeKind.REMOVE, "{}", VALIDATOR))
                .isInstanceOf(Nothing.class);
        assertThat(ChangePayloads.shapeOf(TargetType.DEBT_PLAN, ChangeKind.ADD)).isEmpty();
        assertThat(ChangePayloads.shapeOf(TargetType.DEBT_PLAN, ChangeKind.REMOVE)).isEmpty();
        assertThat(
                        ChangePayloads.parseForWrite(
                                TargetType.DEBT_PLAN,
                                ChangeKind.EDIT,
                                "{\"extraAmount\":\"200\"}",
                                VALIDATOR))
                .isEqualTo(new DebtPlanEdit("200"));
    }

    @Test
    void a_stored_payload_that_no_longer_binds_reads_as_empty_and_is_never_an_exception() {
        assertThat(
                        ChangePayloads.tryRead(
                                TargetType.BILL,
                                ChangeKind.EDIT,
                                "{\"expectedAmount\":\"1.00\",\"fromANewerVersion\":true}",
                                VALIDATOR))
                .isEmpty();
        assertThat(
                        ChangePayloads.tryRead(
                                TargetType.BILL,
                                ChangeKind.EDIT,
                                "{\"expectedAmount\":\"1.00\"}",
                                VALIDATOR))
                .containsInstanceOf(BillEdit.class);
    }

    @Test
    void a_payload_never_prints_its_amounts() {
        var payload = new DebtPlanEdit("123.45");

        assertThat(payload.toString()).doesNotContain("123");
    }

    @Test
    void an_enum_given_as_an_ordinal_is_refused() {
        // Not through a change's own fields (they are strings), but through a schedule's.
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.BILL,
                                        ChangeKind.EDIT,
                                        "{\"schedule\":{\"kind\":0,\"dayOfMonth\":3}}",
                                        VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void a_date_given_as_an_array_is_refused() {
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.INCOME,
                                        ChangeKind.REMOVE,
                                        "{\"endDate\":[2027,1,1]}",
                                        VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.INCOME,
                                        ChangeKind.REMOVE,
                                        "{\"endDate\":1798761600}",
                                        VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void a_bill_edit_takes_a_date_for_its_amount_and_an_end_date() {
        var payload =
                ChangePayloads.parseForWrite(
                        TargetType.BILL,
                        ChangeKind.EDIT,
                        "{\"expectedAmount\":\"1000.00\",\"effectiveFrom\":\"2027-03-01\","
                                + "\"endDate\":\"2027-12-31\"}",
                        VALIDATOR);

        assertThat(payload).isInstanceOf(BillEdit.class);
        assertThat(((BillEdit) payload).effectiveFrom()).hasToString("2027-03-01");
        assertThat(((BillEdit) payload).endDate()).hasToString("2027-12-31");
        assertThat(
                        ChangePayloads.parseForWrite(
                                TargetType.BILL,
                                ChangeKind.EDIT,
                                "{\"endDate\":\"2027-12-31\"}",
                                VALIDATOR))
                .as("an end date alone is a change")
                .isInstanceOf(BillEdit.class);
    }

    @Test
    void a_date_with_no_amount_and_an_end_before_the_start_are_refused() {
        for (String json :
                new String[] {
                    "{\"effectiveFrom\":\"2027-03-01\"}",
                    "{\"startDate\":\"2027-03-01\",\"endDate\":\"2027-02-28\"}",
                    "{\"endDate\":\"+10000-01-01\"}"
                }) {
            assertThatThrownBy(
                            () ->
                                    ChangePayloads.parseForWrite(
                                            TargetType.BILL, ChangeKind.EDIT, json, VALIDATOR))
                    .as(json)
                    .isInstanceOf(InvalidRequestException.class);
        }
        assertThatThrownBy(
                        () ->
                                ChangePayloads.parseForWrite(
                                        TargetType.BILL,
                                        ChangeKind.ADD,
                                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\","
                                                + "\"schedule\":"
                                                + MONTHLY
                                                + ",\"startDate\":\"2027-03-01\","
                                                + "\"endDate\":\"2027-02-01\"}",
                                        VALIDATOR))
                .isInstanceOf(InvalidRequestException.class);
    }
}
