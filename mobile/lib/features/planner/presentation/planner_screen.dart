import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/household/data/household_repository.dart';
import 'package:budget_owl/features/household/domain/household.dart';
import 'package:budget_owl/features/planner/data/planner_repository.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/presentation/scenario_name_dialog.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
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

/// What if… — the household's scenarios: *"Try changes to your plan without touching your real
/// budget."* (planner.md, Redesign (A)).
///
/// - **A scenario is shared with the household.** Every member reads every scenario; each row says
///   who made it (from `GET /api/households/current/members`) and how many changes it holds, with
///   a *needs a look* chip when the real plan moved under one. Without the members, the count alone.
/// - **A `VIEWER` sees the list and no New scenario.** Rename, Duplicate and Delete live on the open
///   scenario (its app bar), where a `VIEWER` sees none of them. The API refuses anyway.
/// - **Online only for writes**, as every phone write is: they say *"Needs a connection"* rather
///   than queueing. The list itself reads from the cache and is labelled when stale.
class PlannerScreen extends ConsumerStatefulWidget {
  const PlannerScreen({super.key});

  @override
  ConsumerState<PlannerScreen> createState() => _PlannerScreenState();
}

class _PlannerScreenState extends ConsumerState<PlannerScreen> {
  AppError? _actionError;

  bool _checkOnline() {
    if (ref.read(reachabilityProvider).canWrite) return true;
    setState(() => _actionError = const AppError.offline());
    return false;
  }

  Future<void> _create() async {
    if (!_checkOnline()) return;
    setState(() => _actionError = null);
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

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final scenarios = ref.watch(scenariosProvider);
    // Names only: a failed read leaves the rows with their counts (planner.md, Redesign (A)).
    final members = {
      for (final member in ref.watch(membersProvider).data ?? const <Member>[])
        member.userId: member.displayName,
    };
    final error = _actionError;
    return Screen(
      title: l.planner_title,
      onRefresh: () => Future.wait([
        ref.read(scenariosProvider.notifier).refresh(),
        ref.read(membersProvider.notifier).refresh(),
      ]),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.planner_lede),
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
              final newButton = FilledButton(
                onPressed: full ? null : _create,
                child: Text(l.planner_new),
              );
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
                  if (page.content.isEmpty)
                    PlanCard(
                      title: l.planner_empty_heading,
                      children: [
                        Sentence(l.planner_empty_body),
                        if (canWrite) ...[
                          const SizedBox(height: SpaceTokens.s3),
                          Align(alignment: AlignmentDirectional.centerStart, child: newButton),
                        ],
                      ],
                    )
                  else ...[
                    if (canWrite)
                      Gutter(
                        child: Align(alignment: AlignmentDirectional.centerStart, child: newButton),
                      ),
                    if (canWrite && full)
                      Gutter(child: CardNote(l.planner_limit(page.content.length.toString()))),
                    PlanCard(
                      title: l.planner_heading,
                      children: [
                        for (final scenario in page.content)
                          ScenarioRow(scenario: scenario, maker: members[scenario.createdBy]),
                        const SizedBox(height: SpaceTokens.s3),
                        const _ListNote(),
                      ],
                    ),
                  ],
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

/// One scenario in the list: its name, who made it and how many changes, and a chip when some need
/// a look. The whole row opens it.
class ScenarioRow extends StatelessWidget {
  const ScenarioRow({required this.scenario, required this.maker, super.key});

  final Scenario scenario;

  /// The maker's display name, when the members read reached the server.
  final String? maker;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final count = scenario.changeCount;
    final who = maker;
    final meta = switch ((who, count == 1)) {
      (final String name, true) => l.planner_row_byOne(name),
      (final String name, false) => l.planner_row_by(name, count.toString()),
      (null, true) => l.planner_row_changesOne,
      (null, false) => l.planner_row_changesMany(count.toString()),
    };
    final looks = scenario.needsLookCount;
    return Container(
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: context.colors.divider)),
      ),
      child: InkWell(
        onTap: () => context.go(scenarioPath(scenario.id)),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(scenario.name, style: text.titleSmall),
                      const SizedBox(height: SpaceTokens.s1),
                      Text(meta, style: text.bodySmall?.copyWith(color: context.colors.muted)),
                      if (looks > 0) ...[
                        const SizedBox(height: SpaceTokens.s1),
                        StatusChip(
                          tone: ChipTone.warning,
                          label: looks == 1
                              ? l.planner_row_needsLookChipOne
                              : l.planner_row_needsLookChip(looks.toString()),
                        ),
                      ],
                    ],
                  ),
                ),
                Icon(
                  Directionality.of(context) == TextDirection.rtl
                      ? Icons.chevron_left
                      : Icons.chevron_right,
                  color: context.colors.muted,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// *"Scenarios never change your real budget."* on the info ground.
class _ListNote extends StatelessWidget {
  const _ListNote();

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Semantics(
      container: true,
      child: Container(
        padding: const EdgeInsets.all(SpaceTokens.s3),
        decoration: BoxDecoration(
          color: c.infoSoft,
          borderRadius: BorderRadius.circular(RadiusTokens.md),
        ),
        child: Row(
          children: [
            Icon(Icons.info_outline, color: c.info, size: 20),
            const SizedBox(width: SpaceTokens.s2),
            Expanded(
              child: Text(
                context.l10n.planner_listNote,
                style: Theme.of(context).textTheme.bodySmall?.copyWith(color: c.ink),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
