import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/help_toggle.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/routing/router.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/presentation/accounts_screen.dart' show accountTitle;
import 'package:nightjar/features/advice/data/advice_repository.dart';
import 'package:nightjar/features/advice/presentation/advice_views.dart';
import 'package:nightjar/features/assets/data/assets_repository.dart';
import 'package:nightjar/features/assets/domain/asset.dart' show NetWorth;
import 'package:nightjar/features/assets/domain/net_worth_history.dart';
import 'package:nightjar/features/bank/data/bank_repository.dart';
import 'package:nightjar/features/bank/presentation/bank_pair_inbox.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/check_in/data/check_in_repository.dart';
import 'package:nightjar/features/check_in/domain/check_in.dart';
import 'package:nightjar/features/debt/data/debt_repository.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/features/envelopes/data/envelopes.dart';
import 'package:nightjar/features/envelopes/domain/envelope.dart' show Envelope, EnvelopePage;
import 'package:nightjar/features/goals/data/goals_repository.dart';
import 'package:nightjar/features/goals/domain/goal.dart';
import 'package:nightjar/features/home/domain/home_cards.dart';
import 'package:nightjar/features/home/presentation/home_charts.dart';
import 'package:nightjar/features/insights/data/reports_repository.dart';
import 'package:nightjar/features/insights/domain/reports.dart';
import 'package:nightjar/features/needs_you/data/needs_you_repository.dart';
import 'package:nightjar/features/needs_you/presentation/needs_you_list.dart';
import 'package:nightjar/features/whats_new/presentation/whats_new_notice.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';
import 'package:nightjar/shared/widgets/hero_card.dart';
import 'package:nightjar/shared/widgets/payee_avatar.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/spending_by_category.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';
import 'package:nightjar/shared/year_month.dart';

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

    final hasWorth = (ref.watch(netWorthProvider).data?.assetCount ?? 0) > 0;
    Future<void> refresh() => Future.wait([
      ref.read(netWorthProvider.notifier).refresh(),
      if (hasWorth) ref.read(netWorthHistoryProvider(HistoryRange.all).notifier).refresh(),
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
            _GoalsAndDebtCard(goals: goals, debt: debt),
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

/// The hero: the date, What's left as the headline (the page's heading), the summary's own
/// figures, and the month bar drawn from the same summary. It shows no other figure and computes
/// none.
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
    final month = _monthName(period, locale);
    final left = daysLeft(CalendarDate.of(now));
    final days = switch (left) {
      0 => l.home_hero_lastDay(month),
      1 => l.home_hero_daysLeftOne,
      _ => l.home_hero_daysLeft(intl.NumberFormat.decimalPattern(locale).format(left)),
    };
    final when = l.home_hero_when(intl.DateFormat.MMMMEEEEd(locale).format(local), days);
    final headline = text.headlineMedium?.copyWith(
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
            Text(when, style: text.bodySmall?.copyWith(color: c.ink2)),
            if (s != null)
              ..._summary(context, s, month, headline)
            else if (snapshot.error != null && !snapshot.loading) ...[
              Semantics(header: true, child: Text(l.home_hero_failed(month), style: headline)),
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
                  height: TypeScaleTokens.hero * 1.2,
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
    String money(String wire) => context.money(s.money(wire));
    final which = heroCase(s);
    final amount = TextStyle(fontSize: TypeScaleTokens.hero, color: c.brand);
    final headline = switch (which) {
      HeroCase.covered || HeroCase.planned => _withAmount(
        (figure) => l.home_hero_left(figure, month),
        money(s.left),
        style: style,
        amountStyle: which == HeroCase.covered ? amount : amount.copyWith(color: c.ink),
      ),
      HeroCase.over => Row(
        spacing: SpaceTokens.s2,
        children: [
          BoIcon(BoIcons.alert, color: c.negative, size: TypeScaleTokens.heroSentence),
          Expanded(
            child: _withAmount(
              l.home_hero_overPlan,
              context.money(Money(-s.money(s.left).amount, s.currency)),
              style: style,
              amountStyle: amount.copyWith(color: c.negative),
            ),
          ),
        ],
      ),
      HeroCase.empty => Text(l.home_hero_empty(month), style: style),
    };
    return [
      Semantics(header: true, child: headline),
      if (which != HeroCase.empty)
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
                figure: money(s.billsOutstanding),
                after: l.home_hero_ofBills(money(s.bills)),
              ),
          ],
        ),
      MonthBarView(summary: s, month: month),
      if (which == HeroCase.empty) ...[
        if (canWrite)
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: FilledButton(
              onPressed: () => context.go('/bills'),
              child: Text(l.home_hero_addPaycheck),
            ),
          ),
      ] else
        HelpToggle(text: l.home_hero_help, label: l.common_helpToggle),
    ];
  }
}

/// One of the hero's figures: its label over it.
class _Figure extends StatelessWidget {
  const _Figure({required this.label, required this.figure, this.after});

  final String label;
  final String figure;

  /// A smaller note after the figure: *"of $2,301.10"*.
  final String? after;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return MergeSemantics(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.bodySmall?.copyWith(color: context.colors.ink3)),
          Text.rich(
            TextSpan(
              children: [
                TextSpan(text: figure),
                if (after case final note?)
                  TextSpan(
                    text: ' $note',
                    style: text.bodySmall?.copyWith(color: context.colors.ink2),
                  ),
              ],
            ),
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
              if (onOpen != null) Icon(Icons.chevron_right, color: context.colors.ink2),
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
          builder: (report) => [SpendingByCategoryView(report: report, period: period)],
        ),
      ],
    );
  }
}

/// Coming up: the two weeks ahead as a rail of dates (dashboard.md, *Coming up*). What is overdue
/// first, then each day with something on it: paychecks (money in) above bills (money out), each
/// with its dot, name and signed amount. The paychecks are a second read: should it fail, the bills
/// still show. With nothing due, the empty axis and a line say so.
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
            final stops = comingUpStops(comingUp(pages, today, income: income));
            if (stops.isEmpty) {
              return [
                const SizedBox(height: SpaceTokens.s2),
                EmptyAxis(today: l.home_comingUp_today),
                Sentence(l.home_comingUp_empty),
              ];
            }
            return [
              const _MoneyLegend(),
              for (final stop in stops) _RailStop(stop: stop, today: today),
            ];
          },
        ),
      ],
    );
  }
}

/// "Money in" and "Money out", each by its swatch. Decorative beside the signed amounts.
class _MoneyLegend extends StatelessWidget {
  const _MoneyLegend();

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final style = Theme.of(context).textTheme.bodySmall?.copyWith(color: c.ink2);
    Widget key(Color colour, String label) => Row(
      mainAxisSize: MainAxisSize.min,
      spacing: SpaceTokens.s2,
      children: [
        Container(
          width: SpaceTokens.s3,
          height: SpaceTokens.s3,
          decoration: BoxDecoration(
            color: colour,
            borderRadius: BorderRadius.circular(RadiusTokens.xs),
          ),
        ),
        Text(label, style: style),
      ],
    );
    return ExcludeSemantics(
      child: Padding(
        padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
        child: Wrap(
          spacing: SpaceTokens.s4,
          children: [
            key(c.chart3, l.home_comingUp_moneyIn),
            key(c.chart2, l.home_comingUp_moneyOut),
          ],
        ),
      ),
    );
  }
}

/// One stop of the rail: its date (or *Overdue*) at the start, what falls on it at the end.
class _RailStop extends StatelessWidget {
  const _RailStop({required this.stop, required this.today});

  final ComingUpDay stop;
  final CalendarDate today;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final count = intl.NumberFormat.decimalPattern(context.localeName);
    final date = stop.date;
    final head = date == null
        ? StatusChip(tone: ChipTone.negative, label: l.home_comingUp_overdue)
        : Text(
            date == today
                ? l.home_comingUp_today
                : intl.DateFormat.MMMEd(context.localeName)
                      .format(DateTime.utc(date.year, date.month, date.day)),
            style: text.labelMedium?.copyWith(
              color: context.colors.ink2,
              fontWeight: const FontWeight(WeightTokens.bold),
            ),
          );
    final items = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        for (final row in stop.ins) _RailItem(row: row),
        if (stop.moreIns > 0) CardNote(l.home_comingUp_more(count.format(stop.moreIns))),
        for (final row in stop.outs) _RailItem(row: row),
        if (stop.moreOuts > 0) CardNote(l.home_comingUp_more(count.format(stop.moreOuts))),
      ],
    );
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      child: MergeSemantics(
        child: LayoutBuilder(
          builder: (context, box) {
            // The date beside what falls on it while there is room; at large text, above it.
            if (box.maxWidth / MediaQuery.textScalerOf(context).scale(1) < 300) {
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: SpaceTokens.s2,
                children: [head, items],
              );
            }
            return Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: SpaceTokens.s3,
              children: [
                SizedBox(width: box.maxWidth * 0.32, child: head),
                Expanded(child: items),
              ],
            );
          },
        ),
      ),
    );
  }
}

/// A bill or paycheck on the rail: a dot in its direction's colour, its name, its signed amount.
class _RailItem extends StatelessWidget {
  const _RailItem({required this.row});

  final ComingUpRow row;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final figure = text.bodyMedium?.copyWith(fontFeatures: const [FontFeature.tabularFigures()]);
    final (dot, shown, style) = switch (row) {
      BillDue(:final bill, :final occurrence) => (
        occurrence.overdue ? c.negative : c.chart2,
        '\u2212${context.money(bill.money(occurrence.expectedAmount))}',
        figure,
      ),
      PaycheckDue(:final source, :final paycheck) => (
        c.chart3,
        '+${context.money(Money.fromWire(paycheck.plannedAmount, source.currency))}',
        figure?.copyWith(fontWeight: const FontWeight(WeightTokens.bold)),
      ),
    };
    return Row(
      spacing: SpaceTokens.s3,
      children: [
        Container(
          width: SpaceTokens.s2,
          height: SpaceTokens.s2,
          decoration: BoxDecoration(color: dot, shape: BoxShape.circle),
        ),
        Expanded(child: Text(row.name, style: text.bodyMedium)),
        Text(shown, textDirection: context.amountDirection, style: style),
      ],
    );
  }
}

/// Envelopes: the four with least left for their size, each a bar of what is left (dashboard.md,
/// *Envelopes*): low under a fifth, outlined when over, and *Over by* said in words with the icon.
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
          : l.home_allCount(
              intl.NumberFormat.decimalPattern(context.localeName).format(all.length),
            ),
      onOpen: () => context.go('/more/envelopes'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(envelopesProvider(period.wire).notifier).refresh()),
          builder: (page) {
            if (openEnvelopes(page).isEmpty) {
              return [
                const SizedBox(height: SpaceTokens.s2),
                const ExcludeSemantics(
                  child: Column(
                    spacing: SpaceTokens.s4,
                    children: [GhostTrack(), GhostTrack(), GhostTrack()],
                  ),
                ),
                const SizedBox(height: SpaceTokens.s2),
                Sentence(l.home_envelopes_empty(period.long(context.localeName))),
              ];
            }
            return [
              for (final e in leastLeft(page))
                Padding(
                  padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    spacing: SpaceTokens.s2,
                    children: [
                      MergeSemantics(
                        child: Wrap(
                          alignment: WrapAlignment.spaceBetween,
                          crossAxisAlignment: WrapCrossAlignment.center,
                          spacing: SpaceTokens.s3,
                          children: [
                            Text(e.name, style: text.titleSmall),
                            if (e.overspent)
                              Row(
                                mainAxisSize: MainAxisSize.min,
                                spacing: SpaceTokens.s1,
                                children: [
                                  BoIcon(
                                    BoIcons.alert,
                                    color: c.negative,
                                    size: TypeScaleTokens.small,
                                  ),
                                  Text(
                                    l.home_envelopes_overBy(
                                      context.money(Money(e.remaining.amount.abs(), e.currency)),
                                    ),
                                    style: text.bodySmall?.copyWith(
                                      color: c.negative,
                                      fontWeight: const FontWeight(WeightTokens.bold),
                                      fontFeatures: const [FontFeature.tabularFigures()],
                                    ),
                                  ),
                                ],
                              )
                            else
                              Text(
                                l.home_envelopes_leftOf(
                                  context.money(e.remaining),
                                  context.money(e.amount),
                                ),
                                style: text.bodySmall?.copyWith(
                                  color: c.ink2,
                                  fontFeatures: const [FontFeature.tabularFigures()],
                                ),
                              ),
                          ],
                        ),
                      ),
                      ExcludeSemantics(child: _envelopeBar(context, e)),
                    ],
                  ),
                ),
              CardNote(l.home_envelopes_foot),
            ];
          },
        ),
      ],
    );
  }

  /// What is left as a share of the amount: a ratio, never a figure.
  Widget _envelopeBar(BuildContext context, Envelope e) {
    final c = context.colors;
    if (e.overspent) {
      return Meter(fraction: 1, color: c.jarOver, height: SpaceTokens.s3, outlined: true);
    }
    final share =
        (amountFraction(
                  e.remaining.amount.toStringAsFixed(4),
                  e.amount.amount.toStringAsFixed(4),
                ) ??
                0)
            .clamp(0.0, 1.0);
    return Meter(
      fraction: share,
      color: share < 0.2 ? c.jarLow : c.jarFill,
      height: SpaceTokens.s3,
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
              if (open.isEmpty) ...[
                const SizedBox(height: SpaceTokens.s2),
                const ExcludeSemantics(child: GhostTrack()),
                const SizedBox(height: SpaceTokens.s2),
                Sentence(l.home_goals_empty),
              ],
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

/// "Debt-free April 2029" · "$26,480.00 owed across 3 debts": the plan currency's group, and its
/// balance falling to zero from the `series` the plan already sends, once the plan clears.
class _DebtRow extends StatelessWidget {
  const _DebtRow({required this.plan});

  final Plan plan;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final group = plan.planGroup;
    if (group == null) return const SizedBox.shrink();
    final month = group.selected.debtFreeMonth;
    final owed = context.money(group.money(group.owed));
    final series = group.selected.series;
    final axis = text.labelSmall?.copyWith(color: c.ink3);
    return _RowLink(
      hint: l.home_openCard(l.nav_debtPlan),
      onTap: () => context.go('/more/debt-plan'),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s1,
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
                    intl.NumberFormat.decimalPattern(context.localeName).format(plan.debtCount),
                  ),
            style: text.bodySmall?.copyWith(color: c.ink2),
          ),
          if (month != null && series.length >= 2) ...[
            const SizedBox(height: SpaceTokens.s2),
            Sparkline(
              amounts: [for (final point in series) point.balance],
              color: c.chart2,
              fromZero: true,
              label: l.home_goalsDebt_chart(
                context.money(group.money(series.first.balance)),
                monthText(month, context.localeName),
              ),
            ),
            ExcludeSemantics(
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Text(l.home_goalsDebt_now, style: axis),
                  Text(
                    intl.DateFormat.yMMM(context.localeName).format(
                      DateTime.utc(int.parse(month.substring(0, 4)), int.parse(month.substring(5))),
                    ),
                    style: axis,
                  ),
                ],
              ),
            ),
          ],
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
    final base = ref.watch(signedInProvider)?.membership?.baseCurrency;
    final worth = ref.watch(netWorthProvider).data;
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    String time(DateTime at) => intl.DateFormat.jm(context.localeName).format(at.toLocal());
    final open = snapshot.data == null ? null : openAccounts(snapshot.data!);
    final hasWorth = worth != null && worth.assetCount > 0;
    final history = hasWorth ? ref.watch(netWorthHistoryProvider(HistoryRange.all)).data : null;
    return _HomeCard(
      title: l.home_accounts_heading,
      trailing: open == null || open.isEmpty ? null : l.home_allCount(numbers.format(open.length)),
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
                _AccountRow(account: account, base: base, time: time),
              if (hasWorth)
                _RowLink(
                  hint: l.home_openCard(l.home_netWorth_heading),
                  onTap: () => context.go('/more/net-worth'),
                  child: _NetWorthLine(worth: worth, history: history),
                ),
            ];
          },
        ),
      ],
    );
  }
}

/// One account: its type's mark, name, balance and source chip; a card with a limit adds a bar of
/// what it owes against it, and says so in words when it is past it.
class _AccountRow extends StatelessWidget {
  const _AccountRow({required this.account, required this.base, required this.time});

  final Account account;
  final String? base;
  final String Function(DateTime at) time;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final limit = cardLimit(account);
    String money(String wire) => context.money(Money.fromWire(wire, account.currency));
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: SpaceTokens.s3,
        children: [
          PayeeAvatar(
            name: account.name,
            icon: account.type == 'CREDIT_CARD' ? BoIcons.card : BoIcons.wallet,
            size: AvatarSize.sm,
          ),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: SpaceTokens.s1,
              children: [
                Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: SpaceTokens.s2,
                  children: [
                    Expanded(child: Text(accountTitle(context, account), style: text.titleSmall)),
                    Text(
                      account.currency == base
                          ? context.money(account.balance)
                          : '${context.money(account.balance)} ${account.currency}',
                      textDirection: context.amountDirection,
                      style: text.titleSmall?.copyWith(
                        fontWeight: const FontWeight(WeightTokens.bold),
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                    ),
                  ],
                ),
                if (account.bank case final bank?)
                  StatusChip(
                    tone: ChipTone.bank,
                    label: bank.lastSyncedAt == null
                        ? l.home_accounts_bank
                        : l.home_accounts_bankAt(time(bank.lastSyncedAt!)),
                  )
                else
                  StatusChip(tone: ChipTone.byHand, label: l.home_accounts_byHand),
                if (limit != null) ...[
                  const SizedBox(height: SpaceTokens.s1),
                  ExcludeSemantics(
                    child: Meter(
                      fraction: limit.fraction,
                      color: limit.over ? c.negative : c.chart2,
                    ),
                  ),
                  if (limit.over)
                    Row(
                      mainAxisSize: MainAxisSize.min,
                      spacing: SpaceTokens.s1,
                      children: [
                        BoIcon(BoIcons.alert, color: c.negative, size: TypeScaleTokens.small),
                        Flexible(
                          child: Text(
                            l.home_accounts_overLimit(money(limit.limit)),
                            style: text.bodySmall?.copyWith(
                              color: c.negative,
                              fontWeight: const FontWeight(WeightTokens.bold),
                            ),
                          ),
                        ),
                      ],
                    )
                  else
                    Text(
                      l.home_accounts_limit(money(limit.limit)),
                      style: text.bodySmall?.copyWith(color: c.ink2),
                    ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Net worth under the accounts: the figure, and its line over time once the history answers.
class _NetWorthLine extends StatelessWidget {
  const _NetWorthLine({required this.worth, required this.history});

  final NetWorth worth;
  final NetWorthHistory? history;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final points = history?.points ?? const <HistoryPoint>[];
    final figure = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(l.home_netWorth_heading, style: text.bodySmall?.copyWith(color: c.ink2)),
        Text(
          context.money(Money.fromWire(worth.netWorth, worth.currency)),
          textDirection: context.amountDirection,
          style: text.titleLarge?.copyWith(
            fontFamily: FontTokens.body,
            fontWeight: const FontWeight(WeightTokens.bold),
            fontFeatures: const [FontFeature.tabularFigures()],
          ),
        ),
      ],
    );
    final h = history;
    if (h == null || points.length < 2) return figure;
    String money(String wire) => context.money(Money.fromWire(wire, h.currency));
    final first = points.first;
    final start = DateTime.parse(first.day);
    final axis = text.labelSmall?.copyWith(color: c.ink3);
    final line = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Sparkline(
          amounts: [for (final p in points) p.netWorth],
          color: c.chart1,
          height: SpaceTokens.s10,
          label: l.home_netWorth_chart(
            money(first.netWorth),
            intl.DateFormat.yMMMd(context.localeName).format(start),
            money(points.last.netWorth),
          ),
        ),
        ExcludeSemantics(
          child: Wrap(
            alignment: WrapAlignment.spaceBetween,
            spacing: SpaceTokens.s2,
            children: [
              Text(intl.DateFormat.yMMM(context.localeName).format(start), style: axis),
              Text(l.home_netWorth_today, style: axis),
            ],
          ),
        ),
      ],
    );
    return LayoutBuilder(
      builder: (context, box) {
        // The line beside the figure while there is room; at large text, under it.
        if (box.maxWidth / MediaQuery.textScalerOf(context).scale(1) < 300) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s2,
            children: [figure, line],
          );
        }
        return Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          spacing: SpaceTokens.s5,
          children: [
            figure,
            Expanded(child: line),
          ],
        );
      },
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
