import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/presentation/schedule_fields.dart' show scheduleSaid;
import 'package:budget_owl/features/planner/data/planner_repository.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/domain/requests.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// *Apply to my budget…*: what will be written to the **real** plan, each field's real value and
/// then the new one, and one button (planner.md, "Apply one change back").
///
/// - **One change, each confirmed.** There is no apply-all.
/// - **The confirmation is read from the real item now**, and the apply carries its `version`. A
///   `409 stale-version` re-reads the item and asks again; a `422` or a `404` on the read says the
///   item is gone and disables Apply; a `404` on the apply means it was already applied, so a retry
///   cannot write twice.
/// - **The sheet pops with the sentence to show**, or null when nothing was applied.
class ApplySheet extends ConsumerStatefulWidget {
  const ApplySheet({
    required this.scenarioId,
    required this.change,
    required this.month,
    required this.currency,
    super.key,
  });

  final String scenarioId;
  final ScenarioChange change;
  final YearMonth month;
  final String currency;

  @override
  ConsumerState<ApplySheet> createState() => _ApplySheetState();
}

class _ApplySheetState extends ConsumerState<ApplySheet> {
  RealItem? _live;
  bool _loading = true;
  bool _canConfirm = true;
  bool _stale = false;
  bool _gone = false;
  AppError? _error;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    unawaited(_read());
  }

  /// Reads the real item the change is about. An add has none to read.
  Future<void> _read({bool afterStale = false}) async {
    final change = widget.change;
    if (!change.needsVersion) {
      setState(() => _loading = false);
      return;
    }
    try {
      // A goal's plan is read for the month its change starts from.
      final readMonth = change.targetType == TargetType.goal
          ? (YearMonth.tryParse(change.payload.fromPeriod) ?? widget.month)
          : widget.month;
      final live = await ref.read(realItemReader)(change.targetType, change.targetId, readMonth);
      if (!mounted) return;
      setState(() {
        _live = live;
        _loading = false;
        _stale = afterStale;
        _canConfirm = true;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        if (error.status == 404) {
          _gone = true;
          _canConfirm = false;
        } else {
          _error = error;
          _canConfirm = false;
        }
      });
    }
  }

  Future<void> _confirm() async {
    if (_busy || !_canConfirm) return;
    final l = context.l10n;
    final change = widget.change;
    final today = CalendarDate.of(ref.read(clockProvider)());
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(plannerWriterProvider).apply(widget.scenarioId, change, _live, today);
      if (!mounted) return;
      final amount = change.payload.anyAmount;
      final from = monthText(change.payload.fromPeriod, context.localeName);
      final said = change.targetType == TargetType.goal
          ? (pausesGoal(change)
                ? l.planner_apply_donePause(_subject(l), from)
                : l.planner_apply_doneGoal(
                    _subject(l),
                    context.money(Money.fromWire(amount ?? '0', widget.currency)),
                    from,
                  ))
          : amount == null
          ? l.planner_apply_done(_subject(l))
          : l.planner_apply_doneAmount(
              _subject(l),
              context.money(Money.fromWire(amount, widget.currency)),
            );
      Navigator.of(context).pop(said);
    } on AppError catch (error) {
      if (!mounted) return;
      if (error.status == 409 && error.code == 'stale-version') {
        // The real budget moved since this was shown: show what is there now and ask again.
        setState(() => _loading = true);
        await _read(afterStale: true);
      } else if (error.status == 422 && error.code == 'scenario-change-not-applicable') {
        setState(() {
          _gone = true;
          _canConfirm = false;
        });
      } else if (error.status == 404) {
        // Already applied or removed: a retry must not write twice.
        Navigator.of(context).pop(l.planner_apply_already);
      } else {
        setState(() => _error = error);
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String _subject(AppLocalizations l) =>
      widget.change.targetType == TargetType.debtPlan ? l.planner_debtExtra : widget.change.subject;

  String _summary(AppLocalizations l) {
    final change = widget.change;
    final name = _subject(l);
    final month = widget.month.long(context.localeName);
    final when = change.payload.month == null
        ? month
        : monthText(change.payload.month, context.localeName);
    return switch ((change.kind, change.targetType)) {
      (ChangeKind.add, TargetType.bill) => l.planner_apply_sum_ADD_BILL(name),
      (ChangeKind.add, TargetType.income) => l.planner_apply_sum_ADD_INCOME(name),
      (ChangeKind.add, TargetType.envelope) => l.planner_apply_sum_ADD_ENVELOPE(name, when),
      (ChangeKind.edit, TargetType.bill) => l.planner_apply_sum_EDIT_BILL(name),
      (ChangeKind.edit, TargetType.income) => l.planner_apply_sum_EDIT_INCOME(name),
      (ChangeKind.edit, TargetType.envelope) => l.planner_apply_sum_EDIT_ENVELOPE(name, when),
      (ChangeKind.edit, TargetType.debtPlan) => l.planner_apply_sum_EDIT_DEBT_PLAN,
      (ChangeKind.edit, TargetType.goal) =>
        pausesGoal(change)
            ? l.planner_apply_sum_PAUSE_GOAL(
                name,
                monthText(change.payload.fromPeriod, context.localeName),
              )
            : l.planner_apply_sum_EDIT_GOAL(
                name,
                monthText(change.payload.fromPeriod, context.localeName),
              ),
      (ChangeKind.remove, TargetType.bill) => l.planner_apply_sum_REMOVE_BILL(name),
      (ChangeKind.remove, TargetType.income) => l.planner_apply_sum_REMOVE_INCOME(name),
      (ChangeKind.remove, TargetType.envelope) => l.planner_apply_sum_REMOVE_ENVELOPE(name, when),
      _ => l.planner_apply_heading,
    };
  }

  String _money(String wire) => context.money(Money.fromWire(wire, widget.currency));

  String _date(String iso) {
    try {
      return context.date(CalendarDate.parse(iso));
    } on FormatException {
      return iso;
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    final online = canWriteNow(ref);
    final rows = previewRows(widget.change, _live);
    String label(PreviewField f) => switch (f) {
      PreviewField.name => l.planner_apply_field_name,
      PreviewField.amount => l.planner_apply_field_amount,
      PreviewField.schedule => l.planner_apply_field_schedule,
      PreviewField.startDate => l.planner_apply_field_startDate,
      PreviewField.effectiveFrom => l.planner_apply_field_effectiveFrom,
      PreviewField.endDate => l.planner_apply_field_endDate,
      PreviewField.endsOn => l.planner_apply_field_endsOn,
      PreviewField.month => l.planner_apply_field_month,
      PreviewField.fromPeriod => l.planner_apply_field_fromPeriod,
    };
    (String?, String) values(PreviewRow r) => switch (r.field) {
      PreviewField.amount => (r.from == null ? null : _money(r.from!), _money(r.to)),
      PreviewField.schedule => (
        r.fromSchedule == null ? null : scheduleSaid(l, r.fromSchedule!, locale),
        r.toSchedule == null ? '' : scheduleSaid(l, r.toSchedule!, locale),
      ),
      PreviewField.month || PreviewField.fromPeriod => (null, monthText(r.to, locale)),
      PreviewField.startDate ||
      PreviewField.effectiveFrom ||
      PreviewField.endDate ||
      PreviewField.endsOn => (r.from == null ? null : _date(r.from!), _date(r.to)),
      PreviewField.name => (r.from, r.to),
    };
    final text = Theme.of(context).textTheme;
    return SheetFrame(
      title: l.planner_apply_heading,
      busy: _busy,
      error: _error,
      children: [
        if (_loading)
          Center(
            child: Semantics(label: l.common_loading, child: const CircularProgressIndicator()),
          )
        else ...[
          Sentence(_summary(l), style: text.titleMedium),
          if (_stale) ...[
            fieldGap,
            NoticeBanner(text: l.planner_apply_stale, icon: Icons.info_outline),
          ],
          if (_gone) ...[
            fieldGap,
            NoticeBanner(text: l.planner_apply_gone, icon: Icons.info_outline),
          ],
          if (widget.change.debtRemoved case final debt?) ...[
            fieldGap,
            NoticeBanner(text: l.planner_apply_debtStays(debt.debtName), icon: Icons.info_outline),
          ],
          fieldGap,
          for (final row in rows)
            MergeSemantics(
              child: Padding(
                padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Text(label(row.field), style: text.labelLarge),
                    Builder(
                      builder: (context) {
                        final (from, to) = values(row);
                        return from == null
                            ? Sentence(to)
                            : Sentence('$from  ${l.planner_apply_to}  $to');
                      },
                    ),
                  ],
                ),
              ),
            ),
          fieldGap,
          FilledButton(
            onPressed: _busy || !_canConfirm || !online ? null : _confirm,
            child: Text(l.planner_apply_confirm),
          ),
          const OfflineNote(),
        ],
      ],
    );
  }
}
