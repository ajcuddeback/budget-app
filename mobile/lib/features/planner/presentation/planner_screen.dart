import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/data/planner_repository.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/presentation/scenario_name_dialog.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

String scenarioPath(String id) => '/more/planner/${Uri.encodeComponent(id)}';

/// Asks for a name and makes the write. Returns the new name's outcome: true when it was made.
Future<bool> askScenarioName(
  BuildContext context, {
  required String title,
  required String initial,
  required String confirm,
  required Future<void> Function(String name) write,
}) async {
  final made = await showDialog<bool>(
    context: context,
    builder: (_) => ScenarioNameDialog(
      title: title,
      initial: initial,
      confirm: confirm,
      submit: (name) async {
        try {
          await write(name);
          return null;
        } on AppError catch (error) {
          return error;
        }
      },
    ),
  );
  return made ?? false;
}

/// Planner — the household's scenarios: *"Try changes without touching your real budget."*
///
/// - **A scenario is shared with the household.** Every member reads every scenario.
/// - **A `VIEWER` sees the list and no New, Duplicate, Rename or Delete.** The API refuses anyway.
/// - **Online only for writes**, as every phone write is: they say *"Needs a connection"* rather
///   than queueing. The list itself reads from the cache and is labelled when stale.
class PlannerScreen extends ConsumerStatefulWidget {
  const PlannerScreen({super.key});

  @override
  ConsumerState<PlannerScreen> createState() => _PlannerScreenState();
}

class _PlannerScreenState extends ConsumerState<PlannerScreen> {
  String? _notice;
  AppError? _actionError;

  void _begin() => setState(() {
    _notice = null;
    _actionError = null;
  });

  bool _checkOnline() {
    if (ref.read(reachabilityProvider).canWrite) return true;
    setState(() => _actionError = const AppError.offline());
    return false;
  }

  Future<void> _create() async {
    if (!_checkOnline()) return;
    _begin();
    final l = context.l10n;
    final router = GoRouter.of(context);
    String? id;
    final made = await askScenarioName(
      context,
      title: l.planner_new_title,
      initial: '',
      confirm: l.planner_new,
      write: (name) async => id = await ref.read(plannerWriterProvider).create(name),
    );
    final created = id;
    if (made && created != null && mounted) router.go(scenarioPath(created));
  }

  Future<void> _duplicate(Scenario scenario) async {
    if (!_checkOnline()) return;
    _begin();
    final l = context.l10n;
    final made = await askScenarioName(
      context,
      title: l.planner_duplicate_title,
      initial: l.planner_duplicate_name(scenario.name),
      confirm: l.planner_row_duplicate,
      write: (name) => ref.read(plannerWriterProvider).create(name, copyOf: scenario.id),
    );
    if (made && mounted) setState(() => _notice = l.planner_duplicate_done);
  }

  Future<void> _rename(Scenario scenario) async {
    if (!_checkOnline()) return;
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

  Future<void> _delete(Scenario scenario) async {
    if (!_checkOnline()) return;
    _begin();
    final l = context.l10n;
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
      if (mounted) setState(() => _notice = l.planner_delete_done);
    } on AppError catch (error) {
      if (mounted) setState(() => _actionError = error);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final scenarios = ref.watch(scenariosProvider);
    final error = _actionError;
    return Screen(
      title: l.planner_title,
      onRefresh: () => ref.read(scenariosProvider.notifier).refresh(),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.planner_lede),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (error != null)
            Gutter(
              child: NoticeBanner(
                icon: Icons.error_outline,
                text: writeErrorText(context, ref.watch(reachabilityProvider), error),
              ),
            ),
          SnapshotView<ScenarioPage>(
            snapshot: scenarios,
            onRetry: () => unawaited(ref.read(scenariosProvider.notifier).refresh()),
            builder: (context, page, stale) {
              final full = page.content.length >= maxScenarios;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  if (!canWrite)
                    Gutter(
                      child: Padding(
                        padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
                        child: Sentence(
                          l.planner_viewer,
                          style: Theme.of(context).textTheme.bodySmall
                              ?.copyWith(color: context.colors.muted),
                        ),
                      ),
                    ),
                  if (canWrite)
                    Gutter(
                      child: Align(
                        alignment: AlignmentDirectional.centerStart,
                        child: FilledButton(
                          onPressed: full ? null : _create,
                          child: Text(l.planner_new),
                        ),
                      ),
                    ),
                  if (canWrite && full)
                    Gutter(child: CardNote(l.planner_limit(page.content.length.toString()))),
                  if (page.content.isEmpty)
                    PlanCard(title: l.planner_heading, children: [Sentence(l.planner_empty)])
                  else
                    PlanCard(
                      title: l.planner_heading,
                      children: [
                        for (final scenario in page.content)
                          _ScenarioRow(
                            scenario: scenario,
                            canWrite: canWrite,
                            onDuplicate: () => _duplicate(scenario),
                            onRename: () => _rename(scenario),
                            onDelete: () => _delete(scenario),
                          ),
                      ],
                    ),
                  const OfflineNote(),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

enum _RowAction { duplicate, rename, delete }

class _ScenarioRow extends StatelessWidget {
  const _ScenarioRow({
    required this.scenario,
    required this.canWrite,
    required this.onDuplicate,
    required this.onRename,
    required this.onDelete,
  });

  final Scenario scenario;
  final bool canWrite;
  final VoidCallback onDuplicate;
  final VoidCallback onRename;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return Container(
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: context.colors.divider)),
      ),
      child: Row(
        children: [
          Expanded(
            child: InkWell(
              onTap: () => context.go(scenarioPath(scenario.id)),
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                child: Padding(
                  padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(scenario.name, style: text.titleSmall),
                      const SizedBox(height: SpaceTokens.s1),
                      Wrap(
                        spacing: SpaceTokens.s2,
                        runSpacing: SpaceTokens.s1,
                        crossAxisAlignment: WrapCrossAlignment.center,
                        children: [
                          Text(
                            l.planner_row_changes(scenario.changeCount.toString()),
                            style: text.bodySmall?.copyWith(color: context.colors.muted),
                          ),
                          if (scenario.needsLookCount > 0)
                            Tag(
                              l.planner_row_needsLook(scenario.needsLookCount.toString()),
                              strong: true,
                            ),
                        ],
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
          if (canWrite)
            PopupMenuButton<_RowAction>(
              tooltip: MaterialLocalizations.of(context).showMenuTooltip,
              icon: const Icon(Icons.more_vert),
              onSelected: (action) => switch (action) {
                _RowAction.duplicate => onDuplicate(),
                _RowAction.rename => onRename(),
                _RowAction.delete => onDelete(),
              },
              itemBuilder: (_) => [
                PopupMenuItem(
                  value: _RowAction.duplicate,
                  child: Semantics(
                    label: l.planner_row_duplicateNamed(scenario.name),
                    excludeSemantics: true,
                    child: Text(l.planner_row_duplicate),
                  ),
                ),
                PopupMenuItem(
                  value: _RowAction.rename,
                  child: Semantics(
                    label: l.planner_row_renameNamed(scenario.name),
                    excludeSemantics: true,
                    child: Text(l.planner_row_rename),
                  ),
                ),
                PopupMenuItem(
                  value: _RowAction.delete,
                  child: Semantics(
                    label: l.planner_row_deleteNamed(scenario.name),
                    excludeSemantics: true,
                    child: Text(l.common_delete),
                  ),
                ),
              ],
            ),
        ],
      ),
    );
  }
}
