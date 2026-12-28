import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/data/planner_repository.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/domain/requests.dart';
import 'package:budget_owl/features/planner/presentation/apply_sheet.dart';
import 'package:budget_owl/features/planner/presentation/change_list.dart';
import 'package:budget_owl/features/planner/presentation/change_sheet.dart';
import 'package:budget_owl/features/planner/presentation/comparison_card.dart';
import 'package:budget_owl/features/planner/presentation/comparison_lines.dart';
import 'package:budget_owl/features/planner/presentation/comparison_run.dart';
import 'package:budget_owl/features/planner/presentation/planner_screen.dart';
import 'package:budget_owl/features/planner/presentation/side_by_side.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// One scenario, top to bottom (planner.md, Redesign (A)):
///
/// - **The month first** (#91): the picker (this month to 24 months ahead, opening on next month),
///   then *still free*, real beside scenario, with the server's difference. *Every figure for
///   {month}* opens the full figures and every item of the month, marked *Added*, *Changed*,
///   *Removed* or *Needs a look*, each with its Edit, Remove or Undo.
/// - **Next 12 months** (#86): a line for each side, real dashed; *Show as a table* opens a block a
///   month with the server's difference in words.
/// - **Changes**: each change's item, its kind as a chip, one line from its fields, and **Apply to
///   my budget…** (one at a time, confirmed), Edit and Undo. **Add a change** opens every figure.
/// - **Rename, Duplicate and Delete** are in the app bar.
/// - **Every figure and every difference is the server's.** Nothing here adds money up.
/// - **Online only for writes.** Without a connection they say so rather than queueing; the last
///   comparison read stays on screen, labelled with its age.
/// - A `429` on a read keeps the figures and says when to try again.
/// - A `VIEWER` sees every figure and change, and no control that writes.
class ScenarioScreen extends ConsumerStatefulWidget {
  const ScenarioScreen({required this.id, super.key});

  final String id;

  @override
  ConsumerState<ScenarioScreen> createState() => _ScenarioScreenState();
}

/// The debt plan's extra is one line with no id of its own.
const String _debtPlanLine = 'debt-plan';

enum _ScenarioAction { duplicate, delete }

class _ScenarioScreenState extends ConsumerState<ScenarioScreen> {
  /// *Every figure for {month}* is open.
  bool _allOpen = false;
  final GlobalKey _allKey = GlobalKey();
  YearMonth? _month;
  String? _notice;
  AppError? _actionError;

  YearMonth get _thisMonth => YearMonth.of(CalendarDate.of(ref.read(clockProvider)()));

  YearMonth get _chosen => _month ??= defaultMonth(_thisMonth);

  void _begin() => setState(() {
    _notice = null;
    _actionError = null;
  });

  Future<void> _refreshAll() => Future.wait([
    ref.read(scenarioProvider(widget.id).notifier).refresh(),
    ref.read(comparisonProvider(ComparisonQuery(widget.id, _chosen)).notifier).refresh(),
    ref.read(runProvider(widget.id).notifier).refresh(),
  ]);

  ScenarioChange? _findChange(List<ScenarioChange> changes, TargetType type, String? id) {
    for (final change in changes) {
      if (change.targetType == type && (type == TargetType.debtPlan || change.targetId == id)) {
        return change;
      }
    }
    return null;
  }

  bool _offlineRefusal() {
    if (ref.read(reachabilityProvider).canWrite) return false;
    setState(() => _actionError = const AppError.offline());
    return true;
  }

  Future<RealItem?> _readReal(TargetType type, String? id, {YearMonth? month}) async {
    try {
      return await ref.read(realItemReader)(type, id, month ?? _chosen);
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
      return null;
    }
  }

  Future<void> _openSheet(ChangeTarget target) async {
    await openSheet(context, ChangeSheet(scenarioId: widget.id, target: target, month: _chosen));
  }

  Future<void> _add(TargetType type) async {
    if (_offlineRefusal()) return;
    _begin();
    await _openSheet(ChangeTarget(type: type, kind: ChangeKind.add));
  }

  Future<void> _edit(
    List<ScenarioChange> changes,
    TargetType type,
    String? id, {
    ScenarioChange? existing,
    bool retire = false,
  }) async {
    if (_offlineRefusal()) return;
    _begin();
    existing ??= _findChange(changes, type, id);
    if (existing?.kind == ChangeKind.add) {
      // An item the scenario added has no real twin: its form starts from what the change sets.
      await _openSheet(
        ChangeTarget(
          type: type,
          kind: ChangeKind.add,
          targetId: id,
          existing: existing,
          base: addBase(existing!.payload),
        ),
      );
      return;
    }
    // A goal's plan is read for the month its change starts from, so "real" is what is in force then.
    final from = type == TargetType.goal ? YearMonth.tryParse(existing?.payload.fromPeriod) : null;
    final real = await _readReal(type, id, month: from);
    if (real == null || !mounted) return;
    final retiring = retire || existing?.kind == ChangeKind.remove;
    await _openSheet(
      ChangeTarget(
        type: type,
        kind: retiring ? ChangeKind.remove : ChangeKind.edit,
        targetId: id,
        existing: existing,
        base: retiring ? real : editBase(real, existing?.payload),
        real: real,
      ),
    );
  }

  Future<void> _undo(ScenarioChange change) async {
    if (_offlineRefusal()) return;
    _begin();
    await _run(() => ref.read(plannerWriterProvider).removeChange(widget.id, change));
  }

  Future<void> _remove(List<ScenarioChange> changes, TargetType type, ComparisonLine line) async {
    if (_offlineRefusal()) return;
    if (type == TargetType.income) {
      // Retiring income asks for its last pay date.
      await _edit(changes, type, line.id, retire: true);
      return;
    }
    _begin();
    await _run(
      () => ref
          .read(plannerWriterProvider)
          .removeItem(
            widget.id,
            type: type,
            targetId: line.id,
            existing: _findChange(changes, type, line.id),
          ),
    );
  }

  /// A change with no sheet: runs it, and says why if it failed.
  Future<void> _run(Future<void> Function() write) async {
    try {
      await write();
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  Future<void> _apply(ScenarioChange change, String currency) async {
    if (_offlineRefusal()) return;
    _begin();
    final said = await openSheet(
      context,
      ApplySheet(scenarioId: widget.id, change: change, month: _chosen, currency: currency),
    );
    if (said != null && said.isNotEmpty && mounted) setState(() => _notice = said);
  }

  Future<void> _rename(Scenario scenario) async {
    if (_offlineRefusal()) return;
    _begin();
    final l = context.l10n;
    final done = await askScenarioName(
      context,
      title: l.planner_rename_title,
      initial: scenario.name,
      confirm: l.planner_row_rename,
      write: (name) => ref.read(plannerWriterProvider).rename(scenario, name),
    );
    if (done && mounted) setState(() => _notice = l.planner_rename_done);
  }

  Future<void> _duplicate(Scenario scenario) async {
    if (_offlineRefusal()) return;
    _begin();
    final l = context.l10n;
    final router = GoRouter.of(context);
    String? id;
    final made = await askScenarioName(
      context,
      title: l.planner_duplicate_title,
      initial: l.planner_duplicate_name(scenario.name),
      confirm: l.planner_row_duplicate,
      write: (name) async =>
          id = await ref.read(plannerWriterProvider).create(name, copyOf: scenario.id),
    );
    final copy = id;
    if (made && copy != null && mounted) router.go(scenarioPath(copy));
  }

  Future<void> _delete(Scenario scenario) async {
    if (_offlineRefusal()) return;
    _begin();
    final l = context.l10n;
    final router = GoRouter.of(context);
    final confirmed = await confirmAction(
      context,
      heading: l.planner_delete_heading(scenario.name),
      message: l.planner_delete_message,
      action: l.common_delete,
      destructive: true,
    );
    if (!confirmed || !mounted) return;
    try {
      await ref.read(plannerWriterProvider).delete(scenario);
      router.go('/more/planner');
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  /// **Add a change**: every item of the month, where each is edited, removed or added.
  void _openAll() {
    setState(() => _allOpen = true);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final target = _allKey.currentContext;
      if (target != null && target.mounted) Scrollable.ensureVisible(target);
    });
  }

  void _onLine(
    List<ScenarioChange> changes,
    TargetType type,
    ComparisonLine line,
    LineAction action,
  ) {
    final id = line.id == _debtPlanLine ? null : line.id;
    final existing = _findChange(changes, type, id);
    switch (action) {
      case LineAction.edit:
        unawaited(_edit(changes, type, id));
      case LineAction.remove:
        unawaited(_remove(changes, type, line));
      case LineAction.undo || LineAction.putBack:
        if (existing != null) unawaited(_undo(existing));
    }
  }

  void _onChange(
    List<ScenarioChange> changes,
    ScenarioChange change,
    String currency,
    ChangeAction a,
  ) {
    switch (a) {
      case ChangeAction.edit:
        unawaited(_edit(changes, change.targetType, change.targetId, existing: change));
      case ChangeAction.undo:
        unawaited(_undo(change));
      case ChangeAction.apply:
        unawaited(_apply(change, currency));
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final scenario = ref.watch(scenarioProvider(widget.id));
    final comparison = ref.watch(comparisonProvider(ComparisonQuery(widget.id, _chosen)));
    final error = _actionError;
    final base = ref.watch(signedInProvider)?.membership?.baseCurrency ?? '';
    final name = scenario.data?.name;
    return Screen(
      title: name ?? l.planner_title,
      leading: IconButton(
        tooltip: l.planner_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => context.go('/more/planner'),
      ),
      actions: [
        if (canWrite && scenario.data != null)
          IconButton(
            tooltip: l.planner_row_renameNamed(scenario.data!.name),
            icon: const Icon(Icons.edit_outlined),
            onPressed: online ? () => _rename(scenario.data!) : null,
          ),
        if (canWrite && scenario.data != null)
          PopupMenuButton<_ScenarioAction>(
            tooltip: MaterialLocalizations.of(context).showMenuTooltip,
            icon: const Icon(Icons.more_vert),
            enabled: online,
            onSelected: (action) => switch (action) {
              _ScenarioAction.duplicate => unawaited(_duplicate(scenario.data!)),
              _ScenarioAction.delete => unawaited(_delete(scenario.data!)),
            },
            itemBuilder: (_) => [
              PopupMenuItem(
                value: _ScenarioAction.duplicate,
                child: Semantics(
                  label: l.planner_row_duplicateNamed(scenario.data!.name),
                  excludeSemantics: true,
                  child: Text(l.planner_row_duplicate),
                ),
              ),
              PopupMenuItem(
                value: _ScenarioAction.delete,
                child: Semantics(
                  label: l.planner_row_deleteNamed(scenario.data!.name),
                  excludeSemantics: true,
                  child: Text(l.common_delete),
                ),
              ),
            ],
          ),
      ],
      onRefresh: _refreshAll,
      body: _body(context, scenario, comparison, canWrite, online, base, error),
    );
  }

  Widget _body(
    BuildContext context,
    Snapshot<Scenario> scenario,
    Snapshot<Comparison> comparison,
    bool canWrite,
    bool online,
    String baseCurrency,
    AppError? error,
  ) {
    final l = context.l10n;
    if (scenario.data == null && scenario.error?.status == 404) {
      return Gutter(
        child: NoticeBanner(text: l.planner_notFound, icon: Icons.search_off),
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const _Banner(),
        if (!canWrite)
          Gutter(
            child: Padding(
              padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
              child: Sentence(
                l.planner_viewer,
                style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.muted),
              ),
            ),
          ),
        if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
        if (error != null)
          Gutter(
            child: NoticeBanner(
              icon: Icons.error_outline,
              text: writeErrorText(context, ref.watch(reachabilityProvider), error),
            ),
          ),
        _monthTab(context, scenario, comparison, canWrite, online),
        const SizedBox(height: SpaceTokens.s3),
        _runSection(),
        const SizedBox(height: SpaceTokens.s3),
        _ChangesTab(
          scenario: scenario,
          comparison: comparison.data,
          currency: comparison.data?.currency ?? baseCurrency,
          canWrite: canWrite,
          online: online,
          onRetry: () => unawaited(ref.read(scenarioProvider(widget.id).notifier).refresh()),
          onAdd: _openAll,
          onAction: (changes, change, a) =>
              _onChange(changes, change, comparison.data?.currency ?? baseCurrency, a),
        ),
      ],
    );
  }

  /// The next 12 months (#86), under the changes that make them. Kept on screen with its age, or
  /// with when to try again on a `429`, like the month.
  Widget _runSection() {
    final run = ref.watch(runProvider(widget.id));
    return SnapshotView<ComparisonRun>(
      snapshot: run,
      onRetry: () => unawaited(ref.read(runProvider(widget.id).notifier).refresh()),
      builder: (context, data, stale) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (run.error?.status == 429)
            Gutter(
              child: NoticeBanner(
                text: context.errorMessage(run.error!),
                icon: Icons.hourglass_empty,
              ),
            )
          else if (stale != null)
            Gutter(child: stale),
          ComparisonRunCard(run: data),
        ],
      ),
    );
  }

  Widget _monthTab(
    BuildContext context,
    Snapshot<Scenario> scenario,
    Snapshot<Comparison> comparison,
    bool canWrite,
    bool online,
  ) {
    final l = context.l10n;
    final locale = context.localeName;
    final months = monthOptions(_thisMonth);
    final changes = scenario.data?.changes ?? const <ScenarioChange>[];
    final full = changes.length >= maxChanges;
    final writesOn = online && !full;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Gutter(
          child: DropdownButtonFormField<YearMonth>(
            key: ValueKey('month-${_chosen.wire}'),
            initialValue: _chosen,
            isExpanded: true,
            decoration: InputDecoration(
              labelText: l.planner_month_label,
              helperText: l.planner_month_hint,
            ),
            items: [
              for (final month in months)
                DropdownMenuItem(value: month, child: Text(month.long(locale))),
            ],
            onChanged: (picked) {
              if (picked != null) setState(() => _month = picked);
            },
          ),
        ),
        const SizedBox(height: SpaceTokens.s2),
        SnapshotView<Comparison>(
          snapshot: comparison,
          onRetry: () => unawaited(
            ref.read(comparisonProvider(ComparisonQuery(widget.id, _chosen)).notifier).refresh(),
          ),
          builder: (context, data, stale) {
            final limited = comparison.error?.status == 429;
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (limited)
                  Gutter(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        NoticeBanner(
                          text: context.errorMessage(comparison.error!),
                          icon: Icons.hourglass_empty,
                        ),
                        Align(
                          alignment: AlignmentDirectional.centerStart,
                          child: TextButton(
                            onPressed: () => unawaited(
                              ref
                                  .read(
                                    comparisonProvider(ComparisonQuery(widget.id, _chosen))
                                        .notifier,
                                  )
                                  .refresh(),
                            ),
                            child: Text(l.common_retry),
                          ),
                        ),
                      ],
                    ),
                  )
                else if (stale != null)
                  Gutter(child: stale),
                PlanCard(
                  title: _chosen.long(locale),
                  children: [
                    SideBySide(comparison: data),
                    if (data.noteCode == 'paid-off-debts-left-out') ...[
                      const SizedBox(height: SpaceTokens.s2),
                      CardNote(l.planner_note_paid_off_debts_left_out),
                    ],
                    Align(
                      key: _allKey,
                      alignment: AlignmentDirectional.centerStart,
                      child: TextButton.icon(
                        onPressed: () => setState(() => _allOpen = !_allOpen),
                        icon: Icon(_allOpen ? Icons.expand_less : Icons.expand_more),
                        label: Text(l.planner_all(_chosen.long(locale))),
                      ),
                    ),
                  ],
                ),
                if (_allOpen) ...[
                  ComparisonCard(comparison: data, monthName: l.planner_all(_chosen.long(locale))),
                  if (canWrite && full)
                    Gutter(child: CardNote(l.planner_changes_full(maxChanges.toString()))),
                  if (canWrite) const OfflineNote(),
                  LinesSection(
                    title: l.planner_bills_heading,
                    lines: data.bills,
                    currency: data.currency,
                    canWrite: canWrite,
                    writesOn: writesOn,
                    online: online,
                    addLabel: l.planner_bills_add,
                    onAdd: () => _add(TargetType.bill),
                    hasChange: (line) => _findChange(changes, TargetType.bill, line.id) != null,
                    onAction: (line, a) => _onLine(changes, TargetType.bill, line, a),
                  ),
                  LinesSection(
                    title: l.planner_income_heading,
                    lines: data.income,
                    currency: data.currency,
                    canWrite: canWrite,
                    writesOn: writesOn,
                    online: online,
                    addLabel: l.planner_income_add,
                    onAdd: () => _add(TargetType.income),
                    hasChange: (line) => _findChange(changes, TargetType.income, line.id) != null,
                    onAction: (line, a) => _onLine(changes, TargetType.income, line, a),
                  ),
                  LinesSection(
                    title: l.planner_envelopes_heading(_chosen.long(locale)),
                    lines: data.envelopes,
                    currency: data.currency,
                    canWrite: canWrite,
                    writesOn: writesOn,
                    online: online,
                    addLabel: l.planner_envelopes_add,
                    onAdd: () => _add(TargetType.envelope),
                    hasChange: (line) => _findChange(changes, TargetType.envelope, line.id) != null,
                    onAction: (line, a) => _onLine(changes, TargetType.envelope, line, a),
                  ),
                  LinesSection(
                    title: l.planner_goals_heading,
                    hint: l.planner_goals_hint,
                    lines: [
                      for (final line in data.goals)
                        line.withStartsLater(
                          line.pausedFrom == null
                              ? goalChangesAfter(changes, _chosen)[line.id]
                              : null,
                        ),
                    ],
                    currency: data.currency,
                    canWrite: canWrite,
                    writesOn: writesOn,
                    online: online,
                    canRemove: false,
                    hasChange: (line) => _findChange(changes, TargetType.goal, line.id) != null,
                    onAction: (line, a) => _onLine(changes, TargetType.goal, line, a),
                  ),
                  LinesSection(
                    title: l.planner_debt_heading,
                    lines: [
                      ComparisonLine(
                        id: _debtPlanLine,
                        name: l.planner_debtExtra,
                        real: data.debtPlanExtra.real,
                        scenario: data.debtPlanExtra.scenario,
                        mark: data.debtPlanExtra.mark,
                        needsLook: data.debtPlanExtra.needsLook,
                      ),
                    ],
                    currency: data.currency,
                    canWrite: canWrite,
                    writesOn: writesOn,
                    online: online,
                    canRemove: false,
                    hasChange: (_) => _findChange(changes, TargetType.debtPlan, null) != null,
                    onAction: (line, a) => _onLine(changes, TargetType.debtPlan, line, a),
                  ),
                ],
              ],
            );
          },
        ),
      ],
    );
  }
}

/// The Changes segment: the scenario's own list, read from the scenario so it is there before the
/// month's figures are.
class _ChangesTab extends StatelessWidget {
  const _ChangesTab({
    required this.scenario,
    required this.comparison,
    required this.currency,
    required this.canWrite,
    required this.online,
    required this.onRetry,
    required this.onAdd,
    required this.onAction,
  });

  final Snapshot<Scenario> scenario;

  /// The month shown, for an edit's real figure on its change line.
  final Comparison? comparison;
  final String currency;

  /// **Add a change**: opens every item of the month.
  final VoidCallback onAdd;
  final bool canWrite;
  final bool online;
  final VoidCallback onRetry;
  final void Function(List<ScenarioChange> changes, ScenarioChange change, ChangeAction action)
  onAction;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return SnapshotView<Scenario>(
      snapshot: scenario,
      onRetry: onRetry,
      builder: (context, data, stale) {
        final limited = scenario.error?.status == 429;
        return PlanCard(
          title: l.planner_changes_heading,
          children: [
            if (limited)
              NoticeBanner(text: context.errorMessage(scenario.error!), icon: Icons.hourglass_empty)
            else
              ?stale,
            ChangeList(
              changes: data.changes,
              comparison: comparison,
              currency: currency,
              canWrite: canWrite,
              online: online,
              onAction: (change, action) => onAction(data.changes, change, action),
            ),
            if (canWrite && data.changes.length >= maxChanges)
              CardNote(l.planner_changes_full(maxChanges.toString()))
            else if (canWrite)
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: TextButton.icon(
                  onPressed: online ? onAdd : null,
                  icon: const Icon(Icons.add),
                  label: Text(l.planner_change_add),
                ),
              ),
            if (canWrite) const OfflineNote(),
          ],
        );
      },
    );
  }
}

/// *"Scenario: your real budget won't change."*, on the accent ground, above everything.
class _Banner extends StatelessWidget {
  const _Banner();

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Gutter(
      child: Padding(
        padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
        child: Container(
          padding: const EdgeInsets.all(SpaceTokens.s3),
          decoration: BoxDecoration(
            color: c.accentSoft,
            borderRadius: BorderRadius.circular(RadiusTokens.md),
          ),
          child: Row(
            children: [
              Icon(Icons.science_outlined, color: c.accentInk, size: 20),
              const SizedBox(width: SpaceTokens.s2),
              Expanded(
                child: Text(
                  context.l10n.planner_banner,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(color: c.accentInk),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
