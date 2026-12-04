package com.budgetowl.goal.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.goal.service.GoalInputs.GoalRow;
import com.budgetowl.goal.service.GoalViews.SetAside;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** The compute half of the goals term, from {@link GoalInputs} alone (ADR-0061). */
public final class GoalPlan {

    private GoalPlan() {}

    /**
     * What the month's goals set aside in all, goal by goal, with every goal left out or counting
     * zero listed with the reason (ADR-0049).
     */
    public static SetAside setAside(GoalInputs inputs, YearMonth period) {
        List<GoalRow> counted = new ArrayList<>();
        List<MonthTerm.NotCounted> notCounted = new ArrayList<>();
        for (GoalRow goal : inputs.goals()) {
            if (goal.archived()) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                goal.id(), goal.name(), MonthTerm.Reason.ARCHIVED));
            } else if (!goal.currency().equals(inputs.base())) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                goal.id(), goal.name(), MonthTerm.Reason.OTHER_CURRENCY));
            } else {
                counted.add(goal);
            }
        }
        Money total = Money.zero(inputs.base());
        List<MonthTerm.Item> items = new ArrayList<>();
        for (GoalRow goal : counted) {
            Money share = goal.ledger().monthContribution(period);
            total = total.plus(share);
            if (share.isZero()) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                goal.id(), goal.name(), MonthTerm.Reason.NOTHING_THIS_MONTH));
            } else {
                items.add(new MonthTerm.Item(goal.id(), goal.name(), share));
            }
        }
        return new SetAside(total, counted.size(), new MonthTerm(total, items, notCounted));
    }
}
