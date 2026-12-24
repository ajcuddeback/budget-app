import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/domain/requests.dart' show pausesGoal;
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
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
    super.key,
  });

  final List<ScenarioChange> changes;
  final String currency;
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

class _ChangeRow extends StatelessWidget {
  const _ChangeRow({
    required this.change,
    required this.currency,
    required this.canWrite,
    required this.online,
    required this.onAction,
  });

  final ScenarioChange change;
  final String currency;
  final bool canWrite;
  final bool online;
  final void Function(ChangeAction action) onAction;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final muted = text.bodySmall?.copyWith(color: context.colors.muted);
    final title = changeTitle(context, change);
    final amount = change.payload.anyAmount;
    final name = change.subject;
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
    return Container(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: context.colors.divider)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(title, style: text.titleSmall),
          if (amount != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: AmountText(Money.fromWire(amount, currency)),
            ),
          if (change.targetType == TargetType.goal && change.payload.fromPeriod != null)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              child: Text(
                l.planner_change_fromMonth(
                  monthText(change.payload.fromPeriod, Localizations.localeOf(context).toString()),
                ),
                style: muted,
              ),
            ),
          // A bill's dated amount and its end (#85): when the change starts, so a month before it
          // that looks unchanged reads as it should.
          if (change.targetType == TargetType.bill &&
              change.payload.expectedAmount != null &&
              change.payload.effectiveFrom != null)
            _SubLine(
              l.planner_change_fromDate(_dateOf(context, change.payload.effectiveFrom!)),
              muted,
            ),
          if (change.targetType == TargetType.bill && change.payload.endDate != null)
            _SubLine(l.bills_endsOnLine(_dateOf(context, change.payload.endDate!)), muted),
          if (status != null) ...[
            const SizedBox(height: SpaceTokens.s1),
            Wrap(
              spacing: SpaceTokens.s2,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Tag(l.planner_mark_STALE, strong: true),
                Text(status, style: muted),
              ],
            ),
          ],
          if (canWrite)
            Wrap(
              children: [
                if (editable)
                  button(l.common_edit, l.planner_change_editNamed(name), ChangeAction.edit),
                if (live)
                  button(
                    l.planner_change_apply,
                    l.planner_change_applyNamed(name),
                    ChangeAction.apply,
                  ),
                button(
                  switch (change.status) {
                    ChangeStatus.targetChanged => l.planner_change_useReal,
                    ChangeStatus.targetGone || ChangeStatus.unreadable => l.planner_change_remove,
                    ChangeStatus.applies => l.planner_change_undo,
                  },
                  l.planner_change_undoNamed(name),
                  ChangeAction.undo,
                ),
              ],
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
