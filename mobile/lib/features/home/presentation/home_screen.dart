import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/help_toggle.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/accounts_screen.dart' show accountTitle;
import 'package:budget_owl/features/advice/data/advice_repository.dart';
import 'package:budget_owl/features/advice/presentation/advice_views.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/check_in/data/check_in_repository.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/envelopes/data/envelopes.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart' show EnvelopePage;
import 'package:budget_owl/features/goals/data/goals_repository.dart';
import 'package:budget_owl/features/goals/domain/goal.dart';
import 'package:budget_owl/features/home/domain/home_cards.dart';
import 'package:budget_owl/features/insights/data/reports_repository.dart';
import 'package:budget_owl/features/insights/domain/reports.dart';
import 'package:budget_owl/features/needs_you/data/needs_you_repository.dart';
import 'package:budget_owl/features/needs_you/presentation/needs_you_list.dart';
import 'package:budget_owl/features/whats_new/presentation/whats_new_notice.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/hero_card.dart';
import 'package:budget_owl/shared/widgets/jar.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';

/// Where *Needs you* lives.
const String _needsYou = '/more/needs-you';

/// Home: "how is this month going, and does anything need me?" (dashboard.md, *Redesign (A)*).
///
/// - **Windows onto screens that exist.** Each card reads the endpoint its screen reads, through the
///   same provider and so the same cached copy, restates that endpoint's figures, and opens that
///   screen. No card adds up another's numbers, and nothing is summed across currencies.
/// - **Home answers *Needs you* in place** (ADR-0085): its first three questions, each through the
///   endpoint the page calls. Otherwise Home writes nothing but hiding the matched line. A `VIEWER`
///   sees every card and no answer.
/// - **Cards load and fail on their own.** A failed read says so in that card, with Try again; the
///   check-in line is a convenience and simply stays hidden.
/// - **The month is the phone's own**, as on Bills & income.
/// - **First run** (no open account) shows the three set-up steps instead of the cards.
class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final now = ref.watch(clockProvider)();
    final today = CalendarDate.of(now);
    final period = currentPeriod(now);
    final next = YearMonth.of(comingUpEnd(today)) == period ? null : period.shift(1);
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;

    final summary = ref.watch(periodSummaryProvider(period));
    final bills = ref.watch(billsProvider(BillsQuery(period)));
    final nextBills = next == null ? null : ref.watch(billsProvider(BillsQuery(next)));
    final income = ref.watch(incomeProvider(period));
    final nextIncome = next == null ? null : ref.watch(incomeProvider(next));
    final spending = ref.watch(spendingByCategoryProvider((month: period.wire, tagId: null)));
    final envelopes = ref.watch(envelopesProvider(period.wire));
    final accounts = ref.watch(accountsProvider);
    final goals = ref.watch(goalsProvider);
    final debt = ref.watch(debtPlanProvider);

    Future<void> refresh() => Future.wait([
      ref.read(netWorthProvider.notifier).refresh(),
      ref.read(checkInProvider(null).notifier).refresh(),
      ref.read(periodSummaryProvider(period).notifier).refresh(),
      ref.read(adviceProvider(period).notifier).refresh(),
      if (next != null) ref.read(billsProvider(BillsQuery(next)).notifier).refresh(),
      ref.read(incomeProvider(period).notifier).refresh(),
      if (next != null) ref.read(incomeProvider(next).notifier).refresh(),
      ref.read(spendingByCategoryProvider((month: period.wire, tagId: null)).notifier).refresh(),
      ref.read(envelopesProvider(period.wire).notifier).refresh(),
      ref.read(goalsProvider.notifier).refresh(),
      ref.read(debtPlanProvider.notifier).refresh(),
      // Needs you's reads, which take in this month's bills and the accounts.
      refreshNeedsYou(ref),
    ]);

    final stale = _staleOf([
      summary,
      spending,
      bills,
      ?nextBills,
      envelopes,
      accounts,
      goals,
      debt,
    ]);
    final open = accounts.data == null ? null : openAccounts(accounts.data!);
    final steps = setUpSteps(
      openAccounts: open ?? const [],
      income: income.data,
      bills: bills.data,
      envelopes: envelopes.data,
    );

    return Screen(
      title: l.nav_home,
      onRefresh: refresh,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          const WhatsNewNotice(),
          if (stale != null)
            Gutter(
              child: StaleBanner(fetchedAt: stale.fetchedAt!, error: stale.error!),
            ),
          if (open != null && open.isEmpty)
            _Welcome(steps: steps, canWrite: canWrite)
          else ...[
            _Hero(snapshot: summary, period: period, now: now, canWrite: canWrite),
            if (canWrite && open != null && stepsDone(steps) < 3) _SetUpLine(steps: steps),
            _CheckInLine(canWrite: canWrite),
            HomeMatchedLine(onOpen: () => context.go(_needsYou)),
            // #30, #31: Over by while the month is over plan, and any tip, as on the web. Each hides
            // when it has nothing to say. Home writes nothing, so no Dismiss. Kept on Home by the
            // lead's call (redesign-a.md, decision 10): the card-spending tip warns before the
            // month goes over, and is otherwise two taps away on Bills & income.
            MonthAdvice(period: period, canWrite: canWrite, dismissible: false),
            const _NeedsYouCard(),
            _ComingUpCard(
              bills: _all([bills, ?nextBills]),
              income: [?income.data, ?nextIncome?.data],
              today: today,
              onRetry: () => unawaited(
                Future.wait([
                  ref.read(billsProvider(BillsQuery(period)).notifier).refresh(),
                  if (next != null) ref.read(billsProvider(BillsQuery(next)).notifier).refresh(),
                ]),
              ),
            ),
            _EnvelopesCard(snapshot: envelopes, period: period),
            _SpendingCard(snapshot: spending, period: period),
            _GoalsAndDebtCard(goals: goals, debt: debt),
            _AccountsCard(snapshot: accounts),
          ],
        ],
      ),
    );
  }
}

/// The oldest copy shown that a refresh failed to replace, if any: one label for the screen, not
/// one per card.
Snapshot<Object?>? _staleOf(List<Snapshot<Object?>> parts) {
  Snapshot<Object?>? oldest;
  for (final part in parts) {
    if (!part.isStale) continue;
    if (oldest == null || part.fetchedAt!.isBefore(oldest.fetchedAt!)) oldest = part;
  }
  return oldest;
}

/// This month's bills and next month's, as one read that has data only when both have.
Snapshot<List<BillsPage>> _all(List<Snapshot<BillsPage>> parts) {
  AppError? error;
  for (final part in parts) {
    error ??= part.error;
  }
  return Snapshot(
    data: parts.every((p) => p.hasData) ? [for (final p in parts) p.data!] : null,
    fetchedAt: parts.first.fetchedAt,
    loading: parts.any((p) => p.loading),
    error: error,
  );
}

/// A month's name alone, as the hero says it: "August".
String _monthName(YearMonth period, String locale) =>
    intl.DateFormat.MMMM(locale).format(DateTime.utc(period.year, period.month));

/// [template] with [amount] drawn in its own span, in [amountStyle]: the figure stands out and a
/// screen reader still reads one sentence.
Widget _withAmount(
  String Function(String amount) template,
  String amount, {
  required TextStyle? style,
  required TextStyle amountStyle,
}) {
  const mark = '\u{E000}';
  final parts = template(mark).split(mark);
  return Text.rich(
    TextSpan(
      children: [
        for (var i = 0; i < parts.length; i++) ...[
          if (i > 0) TextSpan(text: amount, style: amountStyle),
          TextSpan(text: parts[i]),
        ],
      ],
    ),
    style: style,
  );
}

/// The hero: the greeting, What's left as one sentence (the page's heading), how many days are
/// left, and the summary's own figures. It never shows another figure and never computes one.
class _Hero extends ConsumerWidget {
  const _Hero({
    required this.snapshot,
    required this.period,
    required this.now,
    required this.canWrite,
  });

  final Snapshot<PeriodSummary> snapshot;
  final YearMonth period;
  final DateTime now;
  final bool canWrite;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final locale = context.localeName;
    final local = now.toLocal();
    final name = firstName(ref.watch(signedInProvider)?.user.displayName ?? '');
    final date = intl.DateFormat.MMMMEEEEd(locale).format(local);
    final greeting = switch (greetingAt(local)) {
      Greeting.morning => l.home_hero_morning(name, date),
      Greeting.afternoon => l.home_hero_afternoon(name, date),
      Greeting.evening => l.home_hero_evening(name, date),
    };
    final month = _monthName(period, locale);
    final sentence = text.headlineMedium?.copyWith(
      fontSize: TypeScaleTokens.heroSentence,
      height: LeadingTokens.tight,
    );
    final s = snapshot.data;
    return Gutter(
      child: HeroCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: SpaceTokens.s3,
          children: [
            Text(greeting, style: text.bodySmall?.copyWith(color: c.ink2)),
            if (s != null)
              ..._summary(context, s, month, sentence)
            else if (snapshot.error != null && !snapshot.loading) ...[
              Semantics(header: true, child: Text(l.home_hero_failed(month), style: sentence)),
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: OutlinedButton(
                  onPressed: () =>
                      unawaited(ref.read(periodSummaryProvider(period).notifier).refresh()),
                  child: Text(l.common_retry),
                ),
              ),
            ] else
              Semantics(
                label: l.common_loading,
                child: Container(
                  height: TypeScaleTokens.heroSentence * 2,
                  decoration: BoxDecoration(
                    color: c.surfaceSunk,
                    borderRadius: BorderRadius.circular(RadiusTokens.sm),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  List<Widget> _summary(BuildContext context, PeriodSummary s, String month, TextStyle? style) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final left = daysLeft(CalendarDate.of(now));
    String money(String wire) => context.money(s.money(wire));
    final which = heroCase(s);
    final sentence = switch (which) {
      HeroCase.covered => _withAmount(
        (amount) => l.home_hero_covered(month, amount),
        money(s.left),
        style: style,
        amountStyle: TextStyle(color: c.brand),
      ),
      HeroCase.over => Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: SpaceTokens.s2,
        children: [
          BoIcon(BoIcons.alert, color: c.negative, size: TypeScaleTokens.heroSentence),
          Expanded(
            child: _withAmount(
              (amount) => l.home_hero_over(month, amount),
              context.money(Money(-s.money(s.left).amount, s.currency)),
              style: style,
              amountStyle: TextStyle(color: c.negative),
            ),
          ),
        ],
      ),
      HeroCase.planned => Text(l.home_hero_planned(month), style: style),
      HeroCase.empty => Text(l.home_hero_empty(month), style: style),
    };
    final line = text.bodyLarge?.copyWith(color: c.ink2);
    return [
      Semantics(header: true, child: sentence),
      if (which == HeroCase.empty && canWrite)
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: FilledButton(
            onPressed: () => context.go('/bills'),
            child: Text(l.home_hero_addPaycheck),
          ),
        ),
      Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (which != HeroCase.empty) Text(l.home_hero_counted, style: line),
          Text(switch (left) {
            0 => l.home_hero_lastDay(month),
            1 => l.home_hero_daysLeftOne,
            _ => l.home_hero_daysLeft(
              intl.NumberFormat.decimalPattern(context.localeName).format(left),
            ),
          }, style: line),
        ],
      ),
      Wrap(
        spacing: SpaceTokens.s6,
        runSpacing: SpaceTokens.s3,
        children: [
          _Figure(label: l.home_hero_comingIn, figure: money(s.income)),
          if (s.committed case final committed?)
            _Figure(label: l.home_hero_plannedOut, figure: money(committed)),
          if ((signOf(s.bills) ?? 0) != 0)
            _Figure(
              label: l.home_hero_billsToPay,
              figure: l.home_hero_billsOf(money(s.billsOutstanding), money(s.bills)),
            ),
        ],
      ),
      HelpToggle(text: l.home_hero_help, label: l.common_helpToggle),
    ];
  }
}

/// One of the hero's figures: its label over it.
class _Figure extends StatelessWidget {
  const _Figure({required this.label, required this.figure});

  final String label;
  final String figure;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return MergeSemantics(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.bodySmall?.copyWith(color: context.colors.ink3)),
          Text(
            figure,
            textDirection: context.amountDirection,
            style: text.titleLarge?.copyWith(
              fontFamily: FontTokens.body,
              fontSize: TypeScaleTokens.title,
              fontWeight: const FontWeight(WeightTokens.bold),
              fontFeatures: const [FontFeature.tabularFigures()],
            ),
          ),
        ],
      ),
    );
  }
}

/// "Set-up: 1 of 3 done" · **Continue**, under the hero until every step is done. A member only.
class _SetUpLine extends StatelessWidget {
  const _SetUpLine({required this.steps});

  final SetUp steps;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final done = intl.NumberFormat.decimalPattern(context.localeName).format(stepsDone(steps));
    return Gutter(
      child: Wrap(
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s2,
        children: [
          Text(l.home_setup_line(done), style: Theme.of(context).textTheme.bodyLarge),
          TextButton(
            onPressed: () => context.go(steps.plan ? '/more/envelopes' : '/bills'),
            child: Text(l.home_setup_continue),
          ),
        ],
      ),
    );
  }
}

/// The check-in line: hidden on a completed week unless something still needs you, and on any
/// failure — a convenience, never a gate.
class _CheckInLine extends ConsumerWidget {
  const _CheckInLine({required this.canWrite});

  final bool canWrite;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final snapshot = ref.watch(checkInProvider(null));
    final billAsks = ref.watch(needsYouProvider).bills?.waiting ?? 0;
    final week = snapshot.data;
    final completed = week?.status == CheckInStatus.completed;
    final fromBank = (week?.stepNamed(StepName.whatsNew)?.bankQuestions ?? 0) + billAsks;
    if (week == null || snapshot.error != null || (completed && fromBank == 0)) {
      return const SizedBox.shrink();
    }
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final step = week.stepNamed(StepName.categorize);
    final uncategorised = completed || step == null ? 0 : step.questions - step.answeredCount;
    final waiting = (uncategorised < 0 ? 0 : uncategorised) + fromBank;
    final count = intl.NumberFormat.decimalPattern(context.localeName).format(waiting);
    final line = waiting <= 0
        ? l.checkIn_prompt_quiet
        // With a bank question among them they are not all waiting on a category.
        : fromBank > 0
        ? l.bank_prompt_waiting(count)
        : waiting == 1
        ? l.checkIn_prompt_waitingOne
        : l.checkIn_prompt_waiting(count);
    final action = !canWrite || completed
        ? l.checkIn_prompt_open
        : week.status == CheckInStatus.draft
        ? l.checkIn_prompt_continue
        : l.checkIn_prompt_start;
    return Gutter(
      child: Container(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        decoration: BoxDecoration(
          color: c.brandSofter,
          borderRadius: BorderRadius.circular(RadiusTokens.lg),
        ),
        child: Wrap(
          crossAxisAlignment: WrapCrossAlignment.center,
          alignment: WrapAlignment.spaceBetween,
          spacing: SpaceTokens.s3,
          runSpacing: SpaceTokens.s2,
          children: [
            Row(
              mainAxisSize: MainAxisSize.min,
              spacing: SpaceTokens.s3,
              children: [
                BoIcon(BoIcons.checkCal, color: c.brandStrong),
                Flexible(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Semantics(
                        header: true,
                        child: Text(
                          completed ? l.home_checkIn_titleDone : l.home_checkIn_title,
                          style: text.titleSmall,
                        ),
                      ),
                      Text(line, style: text.bodyMedium?.copyWith(color: c.ink2)),
                    ],
                  ),
                ),
              ],
            ),
            FilledButton(onPressed: () => context.go(Routes.checkIn), child: Text(action)),
          ],
        ),
      ),
    );
  }
}

/// Needs you's first three with the count and **See all**, then "Everything else is handled."
class _NeedsYouCard extends ConsumerWidget {
  const _NeedsYouCard();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    // The cards listed here, from the same reads; the badges read the server's summary.
    final count = ref.watch(needsYouProvider).count;
    final shown = intl.NumberFormat.decimalPattern(context.localeName).format(count);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsetsDirectional.fromSTEB(
            SpaceTokens.s4,
            SpaceTokens.s4,
            SpaceTokens.s4,
            0,
          ),
          child: Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            children: [
              Row(
                mainAxisSize: MainAxisSize.min,
                spacing: SpaceTokens.s2,
                children: [
                  Semantics(header: true, child: Text(l.needsYou_title, style: text.titleMedium)),
                  if (count > 0)
                    Container(
                      padding: const EdgeInsetsDirectional.symmetric(
                        horizontal: SpaceTokens.s2,
                        vertical: SpaceTokens.s1 / 2,
                      ),
                      decoration: BoxDecoration(
                        color: c.accentSoft,
                        borderRadius: BorderRadius.circular(RadiusTokens.pill),
                      ),
                      child: Text(
                        shown,
                        semanticsLabel: l.needsYou_badge(shown),
                        style: text.labelMedium?.copyWith(color: c.accentInk),
                      ),
                    ),
                ],
              ),
              TextButton(
                onPressed: () => context.go(_needsYou),
                child: Text(l.needsYou_home_seeAll),
              ),
            ],
          ),
        ),
        Gutter(
          child: Text(l.needsYou_home_lede, style: text.bodyMedium?.copyWith(color: c.ink2)),
        ),
        const NeedsYouList(limit: 3),
        const HandledFooter(short: true),
      ],
    );
  }
}

/// A card on Home: its heading, what it shows, and — when it names a screen — a tap anywhere on it
/// that opens that screen. Grows with the text; nothing in it has a fixed height. [trailing] is a
/// short note at the heading's end ("Next 2 weeks").
class _HomeCard extends StatelessWidget {
  const _HomeCard({required this.title, required this.children, this.onOpen, this.trailing});

  final String title;
  final List<Widget> children;
  final VoidCallback? onOpen;
  final String? trailing;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final content = Padding(
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            spacing: SpaceTokens.s2,
            children: [
              Expanded(
                child: Semantics(header: true, child: Text(title, style: text.titleMedium)),
              ),
              if (trailing case final note?)
                Text(note, style: text.bodySmall?.copyWith(color: context.colors.ink3)),
              if (onOpen != null) Icon(Icons.chevron_right, color: context.colors.muted),
            ],
          ),
          const SizedBox(height: SpaceTokens.s2),
          ...children,
        ],
      ),
    );
    final open = onOpen;
    return Padding(
      padding: const EdgeInsetsDirectional.fromSTEB(
        SpaceTokens.s4,
        SpaceTokens.s2,
        SpaceTokens.s4,
        SpaceTokens.s2,
      ),
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        clipBehavior: Clip.antiAlias,
        child: open == null
            ? content
            : Semantics(
                button: true,
                hint: context.l10n.home_openCard(title),
                child: InkWell(onTap: open, child: content),
              ),
      ),
    );
  }
}

/// A card's own read: a spinner while there is nothing yet, *"Couldn't load this."* with Try again
/// when the read failed with no copy to show, else what [builder] makes of the data.
class _Read<T> extends ConsumerWidget {
  const _Read({required this.snapshot, required this.onRetry, required this.builder});

  final Snapshot<T> snapshot;
  final VoidCallback onRetry;
  final List<Widget> Function(T data) builder;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final data = snapshot.data;
    if (data != null) {
      return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: builder(data));
    }
    if (snapshot.error != null && !snapshot.loading) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Sentence(l.home_failed),
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(onPressed: onRetry, child: Text(l.common_retry)),
          ),
        ],
      );
    }
    return Align(
      alignment: AlignmentDirectional.centerStart,
      child: Semantics(
        label: l.common_loading,
        child: const SizedBox.square(dimension: SpaceTokens.s6, child: CircularProgressIndicator()),
      ),
    );
  }
}

/// Spending by category (#142): this month's top-level categories as bars, the figures those of
/// Insights' *Where the month went*. Every amount is the endpoint's; the only arithmetic is the
/// dimensionless ratio that sets a bar's length.
class _SpendingCard extends ConsumerWidget {
  const _SpendingCard({required this.snapshot, required this.period});

  final Snapshot<SpendingByCategory> snapshot;
  final YearMonth period;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final locale = context.localeName;
    final numbers = intl.NumberFormat.decimalPattern(locale);
    final month = period.long(locale);
    return _HomeCard(
      title: l.home_spending_heading,
      onOpen: () => context.go('/more/insights'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(
            ref
                .read(spendingByCategoryProvider((month: period.wire, tagId: null)).notifier)
                .refresh(),
          ),
          builder: (report) {
            final group = spendingGroup(report);
            final rows = group == null ? const <CategorySpending>[] : spendingRows(group);
            if (group == null || (rows.isEmpty && group.uncategorisedCount == 0)) {
              return [Sentence(l.home_spending_empty(month))];
            }
            final others = report.currencies.length - 1;
            return [
              Sentence(
                l.home_spending_soFar(context.money(group.spending), month),
                style: Theme.of(context).textTheme.titleMedium,
              ),
              if (group.comparedSpending.amount.sign != 0)
                CardNote(
                  l.home_spending_lastMonth(
                    period.shift(-1).long(locale),
                    context.money(group.comparedSpending),
                  ),
                ),
              if (rows.isNotEmpty) ...[
                const SizedBox(height: SpaceTokens.s2),
                Semantics(
                  container: true,
                  label: l.home_spending_list(month),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      for (final row in rows.take(spendingLimit))
                        _SpendingRow(row: row, fraction: spendingBarFraction(row, rows.first)),
                    ],
                  ),
                ),
              ],
              if (rows.length > spendingLimit)
                _CardLink(
                  text: l.home_spending_all(numbers.format(rows.length)),
                  onTap: () => context.go('/more/insights'),
                ),
              if (group.uncategorisedCount > 0)
                _CardLink(
                  text: l.home_spending_needsCategory(
                    context.money(group.uncategorisedSpending),
                    numbers.format(group.uncategorisedCount),
                  ),
                  onTap: () => context.go(Routes.transactions),
                ),
              if (others > 0)
                CardNote(
                  others == 1
                      ? l.home_spending_otherCurrencyOne
                      : l.home_spending_otherCurrencies(numbers.format(others)),
                ),
            ];
          },
        ),
      ],
    );
  }
}

/// A category's name, its amount and a bar under them. The bar is drawn only from what the text
/// already says, so it is left out of semantics; colour carries nothing on its own.
class _SpendingRow extends StatelessWidget {
  const _SpendingRow({required this.row, required this.fraction});

  final CategorySpending row;
  final double fraction;

  /// A non-zero bar stays visible: at least this many logical pixels.
  static const double minBar = 2;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    return Padding(
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              Text(row.name, style: text.titleSmall),
              AmountText(row.spending),
            ],
          ),
          const SizedBox(height: SpaceTokens.s1),
          ExcludeSemantics(
            child: ClipRRect(
              borderRadius: BorderRadius.circular(RadiusTokens.sm),
              child: SizedBox(
                height: SpaceTokens.s2,
                child: LayoutBuilder(
                  builder: (context, box) {
                    final width = fraction <= 0
                        ? 0.0
                        : (box.maxWidth * fraction).clamp(minBar, box.maxWidth);
                    return Stack(
                      children: [
                        Positioned.fill(child: ColoredBox(color: c.goalTrack)),
                        PositionedDirectional(
                          start: 0,
                          top: 0,
                          bottom: 0,
                          width: width,
                          child: ColoredBox(key: const Key('spending-bar'), color: c.brand),
                        ),
                      ],
                    );
                  },
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// A line inside a card that opens its own screen, at least a finger tall.
class _CardLink extends StatelessWidget {
  const _CardLink({required this.text, required this.onTap});

  final String text;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    child: InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(RadiusTokens.sm),
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: kMinInteractiveDimension),
        child: Align(
          alignment: AlignmentDirectional.centerStart,
          child: Sentence(
            text,
            style: Theme.of(context).textTheme.bodyMedium
                ?.copyWith(color: context.colors.accentText, decoration: TextDecoration.underline),
          ),
        ),
      ),
    ),
  );
}

/// A row of a card: what it is at the start, its figures at the end — under it at large text.
class _Line extends StatelessWidget {
  const _Line({required this.start, required this.end, this.leading});

  final Widget? leading;
  final List<Widget> start;
  final List<Widget> end;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
    child: Row(
      spacing: SpaceTokens.s3,
      children: [
        ?leading,
        Expanded(
          child: Wrap(
            alignment: WrapAlignment.spaceBetween,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              Column(crossAxisAlignment: CrossAxisAlignment.start, children: start),
              Column(crossAxisAlignment: CrossAxisAlignment.end, children: end),
            ],
          ),
        ),
      ],
    ),
  );
}

/// Coming up: what is overdue, then the bills due and paychecks expected in the next two weeks.
/// The paychecks are a second read: should it fail, the bills still show.
class _ComingUpCard extends StatelessWidget {
  const _ComingUpCard({
    required this.bills,
    required this.income,
    required this.today,
    required this.onRetry,
  });

  final Snapshot<List<BillsPage>> bills;
  final List<IncomeList> income;
  final CalendarDate today;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return _HomeCard(
      title: l.home_comingUp_heading,
      trailing: l.home_comingUp_window,
      onOpen: () => context.go('/bills'),
      children: [
        _Read(
          snapshot: bills,
          onRetry: onRetry,
          builder: (pages) {
            final rows = comingUp(pages, today, income: income);
            if (rows.isEmpty) return [Sentence(l.home_comingUp_empty)];
            return [for (final row in rows) _ComingUpLine(row: row, today: today)];
          },
        ),
      ],
    );
  }
}

class _ComingUpLine extends StatelessWidget {
  const _ComingUpLine({required this.row, required this.today});

  final ComingUpRow row;
  final CalendarDate today;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final days = daysBetween(today, row.date);
    final when = row.overdue
        ? l.home_comingUp_wasDue(context.date(row.date))
        : switch (days) {
            0 => l.home_comingUp_today,
            1 => l.home_comingUp_tomorrow,
            _ => l.home_comingUp_inDays(
              intl.NumberFormat.decimalPattern(context.localeName).format(days),
            ),
          };
    final figure = text.bodyMedium?.copyWith(fontFeatures: const [FontFeature.tabularFigures()]);
    return switch (row) {
      BillDue(:final bill, :final occurrence) => _Line(
        leading: PayeeAvatar(
          name: bill.name,
          category: bill.categoryName,
          parentCategory: bill.categoryParentName,
          size: AvatarSize.sm,
        ),
        start: [
          Text(bill.name, style: text.titleSmall),
          Text(when, style: text.bodySmall?.copyWith(color: context.colors.ink3)),
        ],
        end: [
          Text(
            '\u2212${context.money(bill.money(occurrence.expectedAmount))}',
            textDirection: context.amountDirection,
            style: figure,
          ),
          if (occurrence.overdue)
            StatusChip(tone: ChipTone.negative, label: l.home_comingUp_overdue),
        ],
      ),
      PaycheckDue(:final source, :final paycheck) => _Line(
        leading: PayeeAvatar(name: source.name, icon: BoIcons.briefcase, size: AvatarSize.sm),
        start: [
          Text(source.name, style: text.titleSmall),
          Text(
            source.accountName == null ? when : l.home_comingUp_into(when, source.accountName!),
            style: text.bodySmall?.copyWith(color: context.colors.ink3),
          ),
        ],
        end: [
          Text(
            '+${context.money(Money.fromWire(paycheck.plannedAmount, source.currency))}',
            textDirection: context.amountDirection,
            style: figure?.copyWith(fontWeight: const FontWeight(WeightTokens.bold)),
          ),
        ],
      ),
    };
  }
}

/// Envelopes: the four with least left for their size, each a small jar, two by two.
class _EnvelopesCard extends ConsumerWidget {
  const _EnvelopesCard({required this.snapshot, required this.period});

  final Snapshot<EnvelopePage> snapshot;
  final YearMonth period;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final all = snapshot.data == null ? null : openEnvelopes(snapshot.data!);
    return _HomeCard(
      title: l.home_envelopes_heading,
      trailing: all == null || all.isEmpty
          ? null
          : l.home_envelopes_all(
              intl.NumberFormat.decimalPattern(context.localeName).format(all.length),
            ),
      onOpen: () => context.go('/more/envelopes'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(envelopesProvider(period.wire).notifier).refresh()),
          builder: (page) {
            if (openEnvelopes(page).isEmpty) {
              return [Sentence(l.home_envelopes_empty(period.long(context.localeName)))];
            }
            return [
              LayoutBuilder(
                builder: (context, box) => Wrap(
                  spacing: SpaceTokens.s3,
                  runSpacing: SpaceTokens.s3,
                  children: [
                    for (final e in leastLeft(page))
                      SizedBox(
                        width: (box.maxWidth - SpaceTokens.s3) / 2,
                        child: Row(
                          spacing: SpaceTokens.s2,
                          children: [
                            Jar(
                              remaining: e.remaining.amount.toStringAsFixed(4),
                              amount: e.amount.amount.toStringAsFixed(4),
                              size: JarSize.sm,
                            ),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(e.name, style: text.titleSmall),
                                  Text(
                                    e.overspent
                                        ? l.home_envelopes_overBy(
                                            context.money(
                                              Money(e.remaining.amount.abs(), e.currency),
                                            ),
                                          )
                                        : l.home_envelopes_left(context.money(e.remaining)),
                                    style: text.bodySmall?.copyWith(
                                      color: e.overspent ? c.negative : c.ink2,
                                      fontFeatures: const [FontFeature.tabularFigures()],
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ),
                      ),
                  ],
                ),
              ),
            ];
          },
        ),
      ],
    );
  }
}

/// Goals and debt, one card: three goals, not reached first, each opening its page, then the debt
/// plan's one row.
class _GoalsAndDebtCard extends ConsumerWidget {
  const _GoalsAndDebtCard({required this.goals, required this.debt});

  final Snapshot<GoalPage> goals;
  final Snapshot<Plan> debt;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final plan = debt.data;
    return _HomeCard(
      title: l.home_goalsDebt_heading,
      children: [
        _Read(
          snapshot: goals,
          onRetry: () => unawaited(ref.read(goalsProvider.notifier).refresh()),
          builder: (page) {
            final open = openGoals(page);
            return [
              if (open.isEmpty) Sentence(l.home_goals_empty),
              for (final goal in open.take(goalLimit)) _GoalRow(goal: goal),
            ];
          },
        ),
        if (plan != null && plan.debtCount > 0) _DebtRow(plan: plan),
      ],
    );
  }
}

/// A row inside a card that opens its own page, at least a finger tall.
class _RowLink extends StatelessWidget {
  const _RowLink({required this.hint, required this.onTap, required this.child});

  final String hint;
  final VoidCallback onTap;
  final Widget child;

  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    hint: hint,
    child: InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(RadiusTokens.sm),
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: SizeTokens.touch),
        child: Padding(
          padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
          child: child,
        ),
      ),
    ),
  );
}

class _GoalRow extends StatelessWidget {
  const _GoalRow({required this.goal});

  final Goal goal;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    String money(String wire) => context.money(Money.fromWire(wire, goal.currency));
    final month = goal.targetMonth;
    final fraction = (amountFraction(goal.saved, goal.targetAmount) ?? 0).clamp(0.0, 1.0);
    return _RowLink(
      hint: l.goals_openNamed(goal.name),
      onTap: () => context.go('/more/goals/${Uri.encodeComponent(goal.id)}'),
      child: Row(
        spacing: SpaceTokens.s3,
        children: [
          PayeeAvatar(name: goal.name, icon: BoIcons.target, size: AvatarSize.sm),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: SpaceTokens.s1,
              children: [
                Wrap(
                  spacing: SpaceTokens.s2,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    Text(goal.name, style: text.titleSmall),
                    if (goal.reached)
                      StatusChip(tone: ChipTone.positive, label: l.home_goalsDebt_reached),
                  ],
                ),
                Text(
                  month == null
                      ? l.home_goalsDebt_goal(money(goal.saved), money(goal.targetAmount))
                      : l.home_goalsDebt_goalBy(
                          money(goal.saved),
                          money(goal.targetAmount),
                          monthText(month, context.localeName),
                        ),
                  style: text.bodySmall?.copyWith(color: c.ink2),
                ),
                ExcludeSemantics(
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(RadiusTokens.pill),
                    child: LinearProgressIndicator(
                      value: fraction,
                      minHeight: SizeTokens.barH,
                      backgroundColor: c.barTrack,
                      color: c.jarFill,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// "Debt-free April 2029" · "$26,480.00 owed across 3 debts": the plan currency's group.
class _DebtRow extends StatelessWidget {
  const _DebtRow({required this.plan});

  final Plan plan;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final group = plan.planGroup;
    if (group == null) return const SizedBox.shrink();
    final month = group.selected.debtFreeMonth;
    final owed = context.money(group.money(group.owed));
    return _RowLink(
      hint: l.home_openCard(l.nav_debtPlan),
      onTap: () => context.go('/more/debt-plan'),
      child: Row(
        spacing: SpaceTokens.s3,
        children: [
          const PayeeAvatar(name: '', icon: BoIcons.trendDown, size: AvatarSize.sm),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  month == null
                      ? l.home_debt_seePlan
                      : l.home_goalsDebt_debtFree(monthText(month, context.localeName)),
                  style: text.titleSmall,
                ),
                Text(
                  plan.debtCount == 1
                      ? l.home_goalsDebt_owedOne(owed)
                      : l.home_goalsDebt_owed(
                          owed,
                          intl.NumberFormat.decimalPattern(context.localeName)
                              .format(plan.debtCount),
                        ),
                  style: text.bodySmall?.copyWith(color: context.colors.ink2),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Accounts: up to six, each with where its figures come from, balances as the server sent them
/// and **never totalled**; then net worth, once the household records an asset.
class _AccountsCard extends ConsumerWidget {
  const _AccountsCard({required this.snapshot});

  final Snapshot<AccountList> snapshot;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final base = ref.watch(signedInProvider)?.membership?.baseCurrency;
    final worth = ref.watch(netWorthProvider).data;
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    String time(DateTime at) => intl.DateFormat.jm(context.localeName).format(at.toLocal());
    return _HomeCard(
      title: l.home_accounts_heading,
      onOpen: () => context.go('/accounts'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(accountsProvider.notifier).refresh()),
          builder: (list) {
            final open = openAccounts(list);
            if (open.isEmpty) return [Sentence(l.home_accounts_empty)];
            return [
              for (final account in open.take(accountLimit))
                _Line(
                  leading: PayeeAvatar(
                    name: account.name,
                    icon: account.type == 'CREDIT_CARD' ? BoIcons.card : BoIcons.wallet,
                    size: AvatarSize.sm,
                  ),
                  start: [
                    Text(accountTitle(context, account), style: text.titleSmall),
                    if (account.bank case final bank?)
                      StatusChip(
                        tone: ChipTone.bank,
                        label: bank.lastSyncedAt == null
                            ? l.home_accounts_bank
                            : l.home_accounts_bankAt(time(bank.lastSyncedAt!)),
                      )
                    else
                      StatusChip(tone: ChipTone.byHand, label: l.home_accounts_byHand),
                  ],
                  end: [
                    Text(
                      account.currency == base
                          ? context.money(account.balance)
                          : '${context.money(account.balance)} ${account.currency}',
                      textDirection: context.amountDirection,
                      style: text.titleSmall?.copyWith(
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                    ),
                  ],
                ),
              CardNote(l.home_accounts_all(numbers.format(open.length))),
              if (worth != null && worth.assetCount > 0)
                _RowLink(
                  hint: l.home_openCard(l.home_netWorth_heading),
                  onTap: () => context.go('/more/net-worth'),
                  child: Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    spacing: SpaceTokens.s2,
                    children: [
                      Text(l.home_netWorth_heading, style: text.titleSmall),
                      Text(
                        context.money(Money.fromWire(worth.netWorth, worth.currency)),
                        textDirection: context.amountDirection,
                        style: text.titleSmall?.copyWith(
                          fontWeight: const FontWeight(WeightTokens.bold),
                          fontFeatures: const [FontFeature.tabularFigures()],
                        ),
                      ),
                    ],
                  ),
                ),
            ];
          },
        ),
      ],
    );
  }
}

/// First run (no open account): the welcome and three steps, each ticked once its read has
/// something, in place of the cards. A viewer is told the household is being set up, with no
/// buttons.
class _Welcome extends ConsumerWidget {
  const _Welcome({required this.steps, required this.canWrite});

  final SetUp steps;
  final bool canWrite;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final name = firstName(ref.watch(signedInProvider)?.user.displayName ?? '');
    final banks = ref.watch(bankStatusProvider).data?.listed ?? false;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Gutter(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: SpaceTokens.s1,
            children: [
              Semantics(
                header: true,
                child: Text(l.home_welcome_title(name), style: text.headlineMedium),
              ),
              if (canWrite) ...[
                Text(l.home_welcome_lede, style: text.bodyLarge),
                Text(l.home_welcome_hint, style: text.bodyMedium?.copyWith(color: c.ink2)),
              ] else
                Text(l.home_welcome_viewer, style: text.bodyLarge),
            ],
          ),
        ),
        _Step(
          number: 1,
          done: steps.accounts,
          title: l.home_welcome_accountsTitle,
          detail: l.home_welcome_accountsDetail,
          note: l.home_welcome_accountsNote,
          actions: [
            if (canWrite) ...[
              (l.home_welcome_addAccount, '/accounts'),
              if (banks) (l.home_welcome_linkBank, '/more/bank'),
            ],
          ],
        ),
        _Step(
          number: 2,
          done: steps.plan,
          title: l.home_welcome_planTitle,
          detail: l.home_welcome_planDetail,
          actions: [
            if (canWrite) ...[
              (l.home_welcome_addPaycheck, '/bills'),
              (l.home_welcome_addBill, '/bills'),
            ],
          ],
        ),
        _Step(
          number: 3,
          done: steps.envelopes,
          title: l.home_welcome_envelopeTitle,
          detail: l.home_welcome_envelopeDetail,
          actions: [if (canWrite) (l.home_welcome_addEnvelope, '/more/envelopes')],
        ),
        Gutter(
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: SpaceTokens.s3,
            children: [
              BoIcon(BoIcons.lock, color: c.ink2),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(l.home_welcome_private, style: text.titleSmall),
                    Text(
                      l.home_welcome_privateDetail,
                      style: text.bodySmall?.copyWith(color: c.ink2),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

/// One numbered set-up step: done or its number, what it is, and where to do it.
class _Step extends StatelessWidget {
  const _Step({
    required this.number,
    required this.done,
    required this.title,
    required this.detail,
    required this.actions,
    this.note,
  });

  final int number;
  final bool done;
  final String title;
  final String detail;
  final String? note;

  /// Each button's label and the place it opens.
  final List<(String, String)> actions;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final step = intl.NumberFormat.decimalPattern(context.localeName).format(number);
    return Gutter(
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s2,
            children: [
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: done
                    ? StatusChip(tone: ChipTone.positive, label: l.home_welcome_stepDone)
                    : Text(
                        l.home_welcome_step(step),
                        style: text.labelMedium?.copyWith(color: c.ink3),
                      ),
              ),
              Semantics(header: true, child: Text(title, style: text.titleMedium)),
              Text(detail, style: text.bodyMedium?.copyWith(color: c.ink2)),
              if (actions.isNotEmpty)
                Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s2,
                  children: [
                    for (final (i, (label, place)) in actions.indexed)
                      if (i == 0)
                        FilledButton(onPressed: () => context.go(place), child: Text(label))
                      else
                        OutlinedButton(onPressed: () => context.go(place), child: Text(label)),
                  ],
                ),
              if (note case final line?) CardNote(line),
            ],
          ),
        ),
      ),
    );
  }
}
