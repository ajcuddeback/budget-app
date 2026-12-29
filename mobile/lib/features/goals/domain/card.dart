import 'package:budget_owl/features/goals/domain/goal.dart';
import 'package:budget_owl/features/goals/domain/requests.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/said.dart';
import 'package:budget_owl/shared/year_month.dart';

/// A goal card's words (goals.md, *Redesign (A)*), the web's `goal-card.ts`: the meta line, the
/// status chip and one or two lines of one fact each. Every figure is the server's. The chip
/// compares two months, which is date arithmetic; nothing here subtracts two amounts.

enum GoalChipTone { positive, warning, negative }

final class GoalChip {
  const GoalChip(this.said, this.tone);

  final Said said;
  final GoalChipTone tone;
}

/// *Target October 2026 · kept in Everyday Checking*, or the no-date and no-account variants. An
/// account the list cannot name is never called "not kept in an account".
Said goalMeta(Goal goal, String? accountName, {required String Function(String? wire) month}) {
  final target = goal.targetMonth;
  final kept = goal.accountId != null;
  if (target != null) {
    if (!kept) return Said('goals.card.metaNotKept', {'month': month(target)});
    return accountName == null
        ? Said('goals.card.metaTarget', {'month': month(target)})
        : Said('goals.card.metaKept', {'month': month(target), 'account': accountName});
  }
  if (!kept) return const Said('goals.card.metaNoDateNotKept');
  return accountName == null
      ? const Said('goals.card.metaNoDate')
      : Said('goals.card.metaNoDateKept', {'account': accountName});
}

/// *Reached*, *Overdue*, *On track* when the projected month is on or before the target month, and
/// *Behind by 4 months* when after. None without both months, or on an archived goal not reached.
GoalChip? goalChip(Goal goal, {required String Function(int count) count}) {
  if (goal.reached) return const GoalChip(Said('goals.reachedTag'), GoalChipTone.positive);
  if (goal.archived) return null;
  if (goal.overdue) return const GoalChip(Said('goals.overdueTag'), GoalChipTone.negative);
  final target = YearMonth.tryParse(goal.targetMonth);
  final projected = YearMonth.tryParse(goal.projection.projectedMonth);
  if (target == null || projected == null) return null;
  final late = target.monthsUntil(projected);
  if (late <= 0) return const GoalChip(Said('goals.chip.onTrack'), GoalChipTone.positive);
  return late == 1
      ? const GoalChip(Said('goals.chip.behindOne'), GoalChipTone.warning)
      : GoalChip(Said('goals.chip.behind', {'count': count(late)}), GoalChipTone.warning);
}

/// *$174.00 a month gets you there.* and *You're setting aside $175.00.*; with no figure to aim
/// for, *At $135.00 a month, about June 2028.*; reached, *You made it.* A missing figure gets its
/// reason's sentence, never a blank.
List<Said> goalLines(
  Goal goal, {
  required String Function(String wire, String currency) money,
  required String Function(String? wire) month,
}) {
  if (goal.reached) return const [Said('goals.card.madeIt')];
  final projection = goal.projection;
  final monthly = money(goal.monthlyContribution, goal.currency);
  final required = projection.requiredMonthly;
  if (required != null && goal.targetMonth != null) {
    return [
      Said('goals.card.required', {'amount': money(required, goal.currency)}),
      if ((compareWire(goal.monthlyContribution, '0') ?? 0) > 0)
        Said('goals.card.settingAside', {'amount': monthly}),
    ];
  }
  final projected = projection.projectedMonth;
  if (projected != null) {
    return [
      Said('goals.card.about', {'amount': monthly, 'month': month(projected)}),
    ];
  }
  final reason = projection.projectedReason;
  return reason == null
      ? const []
      : [
          Said(projectedReasonKey(reason), {'monthly': monthly}),
        ];
}
