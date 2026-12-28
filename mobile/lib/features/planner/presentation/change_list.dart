import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/domain/requests.dart' show pausesGoal;
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:budget_owl/shared/year_month.dart' show monthText;
import 'package:material_ui/material_ui.dart';

/// What a person can do to one change.
enum ChangeAction { edit, undo, apply }

/// The scenario's changes: what each does, what it is about, its status in words, and **Edit**,
/// **Undo change** and **Apply to my budget…**.
///
/// A change whose target moved in the real plan says so and offers *Use real value* (which undoes
/// it); one whose target is gone, or that a newer version of the app made, is shown with the reason
/// and can only be removed. Apply is offered only where the server would accept it.
class ChangeList extends StatelessWidget {
  const ChangeList({
    required this.changes,
    required this.currency,
    required this.canWrite,
    required this.online,
    required this.onAction,
    this.comparison,
    super.key,
  });

  final List<ScenarioChange> changes;
  final String currency;

  /// The month shown, for an edit's real figure beside its own: *"$1,450.00 → $1,500.00"*.
  final Comparison? comparison;
  final bool canWrite;
  final bool online;
  final void Function(ScenarioChange change, ChangeAction action) onAction;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    if (changes.isEmpty) return Sentence(l.planner_change_none);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final change in changes)
          _ChangeRow(
            change: change,
            currency: currency,
            line: changeLine(context, change, comparison, currency),
            canWrite: canWrite,
            online: online,
            onAction: (action) => onAction(change, action),
          ),
      ],
    );
  }
}

/// *"Change income Salary"*: the web's sentence for the kind and the target, said with the name.
String changeTitle(BuildContext context, ScenarioChange change) {
  final l = context.l10n;
  if (change.targetType == TargetType.debtPlan) return l.planner_kind_EDIT_DEBT_PLAN;
  if (pausesGoal(change)) {
    return context.message('planner.kind.PAUSE.GOAL', {'name': change.subject});
  }
  return context.message('planner.kind.${change.kind.wire}.${change.targetType.wire}', {
    'name': change.subject,
  });
}

/// The item a change is about, by name: the debt plan's extra has none of its own.
String changeName(BuildContext context, ScenarioChange change) =>
    change.targetType == TargetType.debtPlan ? context.l10n.planner_debtExtra : change.subject;

/// What the real plan has for a change's item in the month shown, from the comparison.
String? _realAmount(ScenarioChange change, Comparison? comparison) {
  if (comparison == null) return null;
  final lines = switch (change.targetType) {
    TargetType.debtPlan => null,
    TargetType.bill => comparison.bills,
    TargetType.income => comparison.income,
    TargetType.envelope => comparison.envelopes,
    TargetType.goal => comparison.goals,
  };
  if (lines == null) return comparison.debtPlanExtra.real;
  for (final line in lines) {
    if (line.id == change.targetId) return line.real;
  }
  return null;
}

/// One line from a change's own fields, the web's `changeLine`: *"$1,450.00 → $1,250.00 from
/// 1 Oct 2026"*, *"$600.00 once, in September 2026"*, *"Left out of this scenario"*. For an edit
/// the real figure is the server's, from the month shown. Nothing is worked out. `null` when the
/// change sets no amount (a renamed bill).
String? changeLine(
  BuildContext context,
  ScenarioChange change,
  Comparison? comparison,
  String currency,
) {
  final l = context.l10n;
  final locale = Localizations.localeOf(context).toString();
  final payload = change.payload;
  if (change.kind == ChangeKind.remove) {
    final end = payload.endDate;
    return change.targetType == TargetType.income && end != null
        ? l.planner_change_line_lastPay(_dateOf(context, end))
        : l.planner_change_line_leftOut;
  }
  if (pausesGoal(change) && payload.fromPeriod != null) {
    return l.planner_change_line_pause(monthText(payload.fromPeriod, locale));
  }
  final amount = payload.anyAmount;
  if (amount == null) return null;
  String money(String wire) => formatMoney(Money.fromWire(wire, currency), context.localeName);
  final from = payload.effectiveFrom ?? payload.startDate;
  final when = change.targetType == TargetType.envelope && payload.month != null
      ? monthText(payload.month, locale)
      : change.targetType == TargetType.goal && payload.fromPeriod != null
      ? monthText(payload.fromPeriod, locale)
      : from != null
      ? _dateOf(context, from)
      : null;
  final within = change.targetType == TargetType.envelope;
  final real = change.kind == ChangeKind.edit ? _realAmount(change, comparison) : null;
  if (real != null) {
    if (when == null) return l.planner_change_line_fromTo(money(real), money(amount));
    return within
        ? l.planner_change_line_fromToIn(money(real), money(amount), when)
        : l.planner_change_line_fromToFrom(money(real), money(amount), when);
  }
  if (when == null) return l.planner_change_line_amount(money(amount));
  return within
      ? l.planner_change_line_amountIn(money(amount), when)
      : l.planner_change_line_amountFrom(money(amount), when);
}

class _ChangeRow extends StatelessWidget {
  const _ChangeRow({
    required this.change,
    required this.currency,
    required this.line,
    required this.canWrite,
    required this.online,
    required this.onAction,
  });

  final ScenarioChange change;
  final String currency;
  final String? line;
  final bool canWrite;
  final bool online;
  final void Function(ChangeAction action) onAction;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.muted);
    final name = change.subject;
    final shown = changeName(context, change);
    final status = switch (change.status) {
      ChangeStatus.applies => null,
      ChangeStatus.targetChanged => l.planner_status_TARGET_CHANGED(name),
      ChangeStatus.targetGone => l.planner_status_TARGET_GONE(name),
      ChangeStatus.unreadable => l.planner_status_UNREADABLE,
    };
    // A change that can no longer be edited or applied can only be taken out.
    final live = change.status.canApply;
    // A removal of a bill or an envelope is one tap with nothing to edit; retiring income has a date.
    final editable =
        live && !(change.kind == ChangeKind.remove && change.targetType != TargetType.income);
    Widget button(String label, String named, ChangeAction a, {bool enabled = true}) => TextButton(
      onPressed: enabled && online ? () => onAction(a) : null,
      child: Semantics(label: named, excludeSemantics: true, child: Text(label)),
    );
    final kind = switch (change.kind) {
      ChangeKind.add => l.planner_mark_ADDED,
      ChangeKind.edit => l.planner_mark_EDITED,
      ChangeKind.remove => l.planner_mark_REMOVED,
    };
    final said = line;
    return Container(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: context.colors.divider)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          PayeeAvatar(
            name: shown,
            category: change.targetType == TargetType.debtPlan ? null : shown,
            icon: change.targetType == TargetType.debtPlan ? BoIcons.card : null,
            size: AvatarSize.sm,
          ),
          const SizedBox(width: SpaceTokens.s3),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s1,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    Text(shown, style: text.titleSmall),
                    StatusChip(tone: ChipTone.brand, label: kind),
                    if (status != null)
                      StatusChip(tone: ChipTone.warning, label: l.planner_mark_STALE),
                  ],
                ),
                if (said != null) _SubLine(said, muted),
                if (change.targetType == TargetType.bill && change.payload.endDate != null)
                  _SubLine(l.bills_endsOnLine(_dateOf(context, change.payload.endDate!)), muted),
                if (status != null) _SubLine(status, muted),
                if (canWrite)
                  Wrap(
                    children: [
                      if (editable)
                        button(l.common_edit, l.planner_change_editNamed(shown), ChangeAction.edit),
                      if (live)
                        button(
                          l.planner_change_apply,
                          l.planner_change_applyNamed(shown),
                          ChangeAction.apply,
                        ),
                      button(
                        switch (change.status) {
                          ChangeStatus.targetChanged => l.planner_change_useReal,
                          ChangeStatus.targetGone ||
                          ChangeStatus.unreadable => l.planner_change_remove,
                          ChangeStatus.applies => l.planner_change_undo,
                        },
                        l.planner_change_undoNamed(shown),
                        ChangeAction.undo,
                      ),
                    ],
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// A payload's date as the household reads it; one that no longer parses is shown as stored.
String _dateOf(BuildContext context, String iso) {
  try {
    return context.date(CalendarDate.parse(iso));
  } on FormatException {
    return iso;
  }
}

/// One more line under a change, in the muted style the others use.
class _SubLine extends StatelessWidget {
  const _SubLine(this.text, this.style);

  final String text;
  final TextStyle? style;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
    child: Text(text, style: style),
  );
}
