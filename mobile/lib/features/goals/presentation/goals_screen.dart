import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/debt/presentation/debt_formats.dart';
import 'package:budget_owl/features/goals/data/goals_repository.dart';
import 'package:budget_owl/features/goals/domain/card.dart';
import 'package:budget_owl/features/goals/domain/goal.dart';
import 'package:budget_owl/features/goals/domain/requests.dart';
import 'package:budget_owl/features/goals/presentation/contribution_sheet.dart';
import 'package:budget_owl/features/goals/presentation/goal_sheet.dart';
import 'package:budget_owl/features/transactions/presentation/transactions_screen.dart'
    show canWriteNowFrom;
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/said.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// Goals — what the household is saving for, as one card per goal (goals.md, *Redesign (A)*).
///
/// - **Grouped by currency only when there is more than one**, and **never totalled**: a sum of
///   savings goals is a number with nothing to act on.
/// - **Each card says one fact a line**, from the server's figures; the chip compares two months.
///   The full projection sentence is on the goal's page.
/// - **Set money aside and Take some out** open the goal page's own sheet, which sends the same
///   body (CLAUDE.md #13: a set-aside from an account records the transfer).
/// - **The empty state says what a goal is for**, never a $0 of $0 bar.
/// - **Finished (archived) goals sit behind a toggle** that counts them.
/// - **A `VIEWER` sees every figure and no control.**
class GoalsScreen extends ConsumerStatefulWidget {
  const GoalsScreen({super.key});

  @override
  ConsumerState<GoalsScreen> createState() => _GoalsScreenState();
}

class _GoalsScreenState extends ConsumerState<GoalsScreen> {
  bool _showArchived = false;
  bool _busy = false;
  String? _notice;
  AppError? _actionError;

  bool _offline() {
    if (canWriteNowFrom(ref)) return false;
    setState(() {
      _actionError = const AppError.offline();
      _notice = null;
    });
    return true;
  }

  Future<void> _sheet(Widget sheet) async {
    if (_offline()) return;
    setState(() {
      _notice = null;
      _actionError = null;
    });
    final said = await openSheet(context, sheet);
    if (said != null && mounted) setState(() => _notice = said);
  }

  Future<void> _add() {
    final base = ref.read(signedInProvider)?.membership?.baseCurrency ?? '';
    return _sheet(
      GoalSheet(accounts: ref.read(accountsProvider).data ?? const [], baseCurrency: base),
    );
  }

  /// *Mark as done* archives the goal, after asking: its history stays, and it joins the finished.
  Future<void> _markDone(Goal goal) async {
    final l = context.l10n;
    if (_offline()) return;
    final confirmed = await confirmAction(
      context,
      heading: l.goals_done_heading(goal.name),
      message: l.goals_archive_body,
      action: l.goals_done_action,
    );
    if (!confirmed || !mounted) return;
    setState(() {
      _busy = true;
      _actionError = null;
      _notice = null;
    });
    try {
      await ref.read(goalsWriterProvider).archive(goal);
      if (mounted) setState(() => _notice = l.goals_done_done);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _actionError = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final goals = ref.watch(goalsProvider);
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    final names = {for (final a in accounts) a.id: a.name};
    final error = _actionError;
    _GoalCard card(Goal goal) => _GoalCard(
      goal: goal,
      accountName: goal.accountId == null ? null : names[goal.accountId],
      canWrite: canWrite && !_busy,
      onSetAside: () =>
          _sheet(ContributionSheet(goal: goal, direction: ContributionDirection.into)),
      onTakeOut: () => _sheet(ContributionSheet(goal: goal, direction: ContributionDirection.out)),
      onMarkDone: () => _markDone(goal),
    );
    return Screen(
      title: l.goals_title,
      onRefresh: () => ref.read(goalsProvider.notifier).refresh(),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.goals_lede),
          if (_notice != null) Gutter(child: NoticeBanner(text: _notice!, success: true)),
          if (error != null)
            Gutter(
              child: NoticeBanner(
                icon: Icons.error_outline,
                text: writeErrorText(context, ref.watch(reachabilityProvider), error),
              ),
            ),
          SnapshotView<GoalPage>(
            snapshot: goals,
            onRetry: () => unawaited(ref.read(goalsProvider.notifier).refresh()),
            builder: (context, page, stale) {
              final active = page.content.where((g) => !g.archived).toList();
              final archived = page.content.where((g) => g.archived).toList();
              final groups = <String, List<Goal>>{};
              for (final g in active) {
                groups.putIfAbsent(g.currency, () => []).add(g);
              }
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  if (active.isEmpty)
                    _EmptyGoals(canWrite: canWrite, onAdd: _add)
                  else ...[
                    if (canWrite)
                      Gutter(
                        child: Align(
                          alignment: AlignmentDirectional.centerStart,
                          child: FilledButton(onPressed: _add, child: Text(l.goals_new)),
                        ),
                      ),
                    for (final MapEntry(key: currency, value: rows) in groups.entries) ...[
                      // One group gets no heading: a currency over an all-one-currency list is noise.
                      if (groups.length > 1) _GroupTitle(l.goals_currencyGroup(currency)),
                      for (final goal in rows) card(goal),
                    ],
                    const _MovesNote(),
                    Gutter(child: CardNote(l.goals_countsTowardsLeft)),
                  ],
                  if (archived.isNotEmpty) ...[
                    Gutter(
                      child: Align(
                        alignment: AlignmentDirectional.centerStart,
                        child: TextButton(
                          onPressed: () => setState(() => _showArchived = !_showArchived),
                          child: Text(
                            _showArchived
                                ? l.goals_archived_hide
                                : archived.length == 1
                                ? l.goals_archived_showOne
                                : l.goals_archived_show(formatsOf(context).count(archived.length)),
                          ),
                        ),
                      ),
                    ),
                    if (_showArchived) ...[
                      _GroupTitle(l.goals_archived_heading),
                      Gutter(child: CardNote(l.goals_archived_body)),
                      for (final goal in archived) card(goal),
                    ],
                  ],
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

class _GroupTitle extends StatelessWidget {
  const _GroupTitle(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.fromSTEB(
      SpaceTokens.s4,
      SpaceTokens.s4,
      SpaceTokens.s4,
      SpaceTokens.s1,
    ),
    child: Semantics(
      header: true,
      child: Text(text, style: Theme.of(context).textTheme.titleLarge),
    ),
  );
}

/// One goal: its name (which opens its page), the meta line, the chip, saved of target, the bar,
/// one fact a line, and its buttons.
class _GoalCard extends StatelessWidget {
  const _GoalCard({
    required this.goal,
    required this.accountName,
    required this.canWrite,
    required this.onSetAside,
    required this.onTakeOut,
    required this.onMarkDone,
  });

  final Goal goal;
  final String? accountName;
  final bool canWrite;
  final VoidCallback onSetAside;
  final VoidCallback onTakeOut;
  final VoidCallback onMarkDone;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final f = formatsOf(context);
    final chip = goalChip(goal, count: f.count);
    final lines = goalLines(goal, money: f.money, month: f.month);
    final fraction = amountFraction(goal.saved, goal.targetAmount) ?? 0;
    final filled = fraction <= 0 ? 0.0 : (fraction > 1 ? 1.0 : fraction);
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s4,
        SpaceTokens.s2,
      ),
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        color: goal.archived ? c.surfaceSunk : null,
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s5),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  PayeeAvatar(name: goal.name, category: goal.name),
                  const SizedBox(width: SpaceTokens.s3),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Semantics(
                          header: true,
                          link: true,
                          label: l.goals_openNamed(goal.name),
                          excludeSemantics: true,
                          child: InkWell(
                            onTap: () => context.go('/more/goals/${Uri.encodeComponent(goal.id)}'),
                            child: Text(goal.name, style: text.titleLarge),
                          ),
                        ),
                        Text(
                          context.said(goalMeta(goal, accountName, month: f.month)),
                          style: text.bodySmall?.copyWith(color: c.ink3),
                        ),
                        if (chip != null) ...[
                          const SizedBox(height: SpaceTokens.s2),
                          StatusChip(
                            label: context.said(chip.said),
                            tone: switch (chip.tone) {
                              GoalChipTone.positive => ChipTone.positive,
                              GoalChipTone.warning => ChipTone.warning,
                              GoalChipTone.negative => ChipTone.negative,
                            },
                          ),
                        ],
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: SpaceTokens.s3),
              // The language's direction for the figures, at the layout's start.
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: Text.rich(
                  TextSpan(
                    children: [
                      TextSpan(
                        text: context.money(Money.fromWire(goal.saved, goal.currency)),
                        style: text.headlineMedium?.copyWith(
                          color: isNegativeWire(goal.saved) ? c.negative : null,
                        ),
                      ),
                      const TextSpan(text: ' '),
                      TextSpan(
                        text: l.goals_card_of(
                          context.money(Money.fromWire(goal.targetAmount, goal.currency)),
                        ),
                        style: text.bodyMedium?.copyWith(color: c.ink2),
                      ),
                    ],
                  ),
                  textDirection: context.amountDirection,
                ),
              ),
              const SizedBox(height: SpaceTokens.s2),
              ExcludeSemantics(
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(RadiusTokens.pill),
                  child: SizedBox(
                    height: SizeTokens.barH,
                    child: Stack(
                      children: [
                        Positioned.fill(child: ColoredBox(color: c.barTrack)),
                        FractionallySizedBox(
                          alignment: AlignmentDirectional.centerStart,
                          widthFactor: filled,
                          heightFactor: 1,
                          child: ColoredBox(color: c.jarFill),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              for (final said in lines)
                Padding(
                  padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
                  child: Sentence(
                    context.said(said),
                    style: text.bodyMedium?.copyWith(color: c.ink2),
                  ),
                ),
              if (canWrite && !goal.archived) ...[
                const SizedBox(height: SpaceTokens.s3),
                Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s1,
                  children: [
                    if (goal.reached)
                      FilledButton(onPressed: onMarkDone, child: Text(l.goals_done_action))
                    else
                      FilledButton(onPressed: onSetAside, child: Text(l.goals_setAside)),
                    TextButton(onPressed: onTakeOut, child: Text(l.goals_takeOut)),
                  ],
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

/// CLAUDE.md #13, said once for the page: a set-aside moves money.
class _MovesNote extends StatelessWidget {
  const _MovesNote();

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s3,
        SpaceTokens.s4,
        SpaceTokens.s1,
      ),
      child: Container(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        decoration: BoxDecoration(
          color: c.infoSoft,
          borderRadius: BorderRadius.circular(RadiusTokens.lg),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Sentence(l.goals_moves_heading, style: text.labelLarge?.copyWith(color: c.info)),
            Sentence(l.goals_moves_body, style: text.bodyMedium?.copyWith(color: c.ink2)),
          ],
        ),
      ),
    );
  }
}

/// No goals yet: the happy mascot, what a goal is for, and New goal. Never a $0 of $0 bar.
class _EmptyGoals extends StatelessWidget {
  const _EmptyGoals({required this.canWrite, required this.onAdd});

  final bool canWrite;
  final VoidCallback onAdd;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s4,
        SpaceTokens.s2,
      ),
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s6),
          child: Column(
            children: [
              const BoIcon(BoIcons.mascotHappy, size: SizeTokens.mascotLg),
              const SizedBox(height: SpaceTokens.s3),
              Semantics(
                header: true,
                child: Text(
                  l.goals_empty_heading,
                  style: text.titleLarge,
                  textAlign: TextAlign.center,
                ),
              ),
              const SizedBox(height: SpaceTokens.s1),
              Text(l.goals_empty_body, style: text.bodyMedium, textAlign: TextAlign.center),
              const SizedBox(height: SpaceTokens.s4),
              if (canWrite)
                FilledButton(onPressed: onAdd, child: Text(l.goals_new))
              else
                Text(
                  l.goals_emptyReadOnly,
                  style: text.bodySmall?.copyWith(color: context.colors.ink2),
                  textAlign: TextAlign.center,
                ),
            ],
          ),
        ),
      ),
    );
  }
}
