import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/year_month.dart' show monthText;
import 'package:material_ui/material_ui.dart';

/// What a person can do to one line of the month, in this scenario.
enum LineAction { edit, remove, undo, putBack }

/// One section of the month: its bills, income, envelopes or the debt plan's extra. Each row has
/// the item's name, a word for what the scenario did to it (*Added*, *Changed*, *Removed*, *Needs a
/// look*), the real and scenario amounts, and the actions that make sense for it.
///
/// A row's word is text, never only a colour. Controls are built only for a member who can write
/// (the API refuses anyone else regardless), and are disabled with the offline note when writes are
/// off.
class LinesSection extends StatelessWidget {
  const LinesSection({
    required this.title,
    required this.lines,
    required this.currency,
    required this.canWrite,
    required this.writesOn,
    required this.online,
    required this.hasChange,
    required this.onAction,
    this.addLabel,
    this.onAdd,
    this.canRemove = true,
    this.hint,
    this.needsLook = const {},
    super.key,
  });

  final String title;
  final List<ComparisonLine> lines;
  final String currency;
  final bool canWrite;

  /// Writes are on: online, and under the 100-change limit for an edit or a removal.
  final bool writesOn;

  /// Online, whatever the change count: an undo is allowed at the limit.
  final bool online;

  /// Whether the scenario already holds a change for this line.
  final bool Function(ComparisonLine line) hasChange;
  final void Function(ComparisonLine line, LineAction action) onAction;
  final String? addLabel;
  final VoidCallback? onAdd;

  /// The debt plan's extra can be changed and undone, never removed. A goal likewise.
  final bool canRemove;

  /// A line under the title, e.g. that a goal's plan moves no money.
  final String? hint;

  /// Ids of the lines whose change needs a look (its status is not `APPLIES`). Such a line says
  /// *Needs a look*, the word the Changes list uses, rather than *Changed* (#91).
  final Set<String> needsLook;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return PlanCard(
      title: title,
      action: canWrite && onAdd != null && addLabel != null
          ? TextButton(onPressed: writesOn ? onAdd : null, child: Text(addLabel!))
          : null,
      children: [
        if (hint != null) CardNote(hint!),
        if (lines.isEmpty) CardNote(l.planner_line_none),
        for (final line in lines)
          _LineRow(
            line: line,
            currency: currency,
            canWrite: canWrite,
            writesOn: writesOn,
            online: online,
            hasChange: hasChange(line),
            needsLook: needsLook.contains(line.id),
            canRemove: canRemove,
            onAction: (action) => onAction(line, action),
          ),
      ],
    );
  }
}

String markText(BuildContext context, LineMark mark) => switch (mark) {
  LineMark.added => context.l10n.planner_mark_ADDED,
  LineMark.edited => context.l10n.planner_mark_EDITED,
  LineMark.removed => context.l10n.planner_mark_REMOVED,
  LineMark.stale => context.l10n.planner_mark_STALE,
};

class _LineRow extends StatelessWidget {
  const _LineRow({
    required this.line,
    required this.currency,
    required this.canWrite,
    required this.writesOn,
    required this.online,
    required this.hasChange,
    required this.needsLook,
    required this.canRemove,
    required this.onAction,
  });

  final ComparisonLine line;
  final String currency;
  final bool canWrite;
  final bool writesOn;

  /// Online, whatever the change count: an undo is allowed at the limit.
  final bool online;
  final bool hasChange;
  final bool needsLook;
  final bool canRemove;
  final void Function(LineAction action) onAction;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final mark = line.mark;
    final removed = mark == LineMark.removed;
    final name = line.name;
    String amount(String? wire) =>
        wire == null ? l.planner_line_noAmount : context.money(Money.fromWire(wire, currency));
    Widget action(String label, String named, LineAction a, {bool needsWrites = true}) =>
        TextButton(
          onPressed: !(needsWrites ? writesOn : online) ? null : () => onAction(a),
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
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              Text(name, style: text.titleSmall),
              if (needsLook)
                Tag(l.planner_mark_STALE, strong: true)
              else if (mark != null)
                Tag(markText(context, mark), strong: mark == LineMark.stale),
            ],
          ),
          FigureLine(
            label: l.planner_line_real,
            figure: Text(
              amount(line.real),
              textDirection: context.amountDirection,
              style: text.bodyMedium,
            ),
          ),
          FigureLine(
            label: l.planner_line_scenario,
            figure: Text(
              amount(line.scenario),
              textDirection: context.amountDirection,
              style: text.bodyMedium?.copyWith(
                fontWeight: FontWeight.w600,
                decoration: removed ? TextDecoration.lineThrough : null,
              ),
            ),
          ),
          if (line.debtRemoved != null) CardNote(l.planner_line_debtGoesToo),
          if (line.startsLater case final ahead?)
            CardNote(
              ahead.pauses
                  ? l.planner_line_pausesFrom(
                      monthText(ahead.fromPeriod, Localizations.localeOf(context).toString()),
                    )
                  : l.planner_line_changesFrom(
                      amount(ahead.monthlyAmount),
                      monthText(ahead.fromPeriod, Localizations.localeOf(context).toString()),
                    ),
            ),
          if (line.pausedFrom != null)
            CardNote(
              l.planner_line_pausedFrom(
                monthText(line.pausedFrom, Localizations.localeOf(context).toString()),
              ),
            ),
          if (canWrite)
            Wrap(
              children: [
                if (!removed && mark != LineMark.stale)
                  action(l.common_edit, l.planner_line_editNamed(name), LineAction.edit),
                if (removed)
                  action(
                    l.planner_line_putBack,
                    l.planner_line_putBackNamed(name),
                    LineAction.putBack,
                    needsWrites: false,
                  )
                else if (hasChange)
                  action(
                    l.planner_line_undo,
                    l.planner_line_undoNamed(name),
                    LineAction.undo,
                    needsWrites: false,
                  )
                else if (canRemove)
                  action(
                    l.planner_line_remove,
                    l.planner_line_removeNamed(name),
                    LineAction.remove,
                  ),
              ],
            ),
        ],
      ),
    );
  }
}
