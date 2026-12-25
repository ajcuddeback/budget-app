import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/presentation/accounts_screen.dart'
    show accountTitle, groupByCurrency;
import 'package:budget_owl/features/advice/data/advice_repository.dart';
import 'package:budget_owl/features/advice/presentation/advice_views.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/net_worth_history.dart';
import 'package:budget_owl/features/assets/presentation/net_worth_history_card.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/check_in/data/check_in_repository.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/debt/data/debt_repository.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/envelopes/data/envelopes.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart' show EnvelopePage;
import 'package:budget_owl/features/envelopes/presentation/envelope_sheet.dart';
import 'package:budget_owl/features/goals/data/goals_repository.dart';
import 'package:budget_owl/features/goals/domain/goal.dart';
import 'package:budget_owl/features/home/domain/home_cards.dart';
import 'package:budget_owl/features/insights/data/reports_repository.dart';
import 'package:budget_owl/features/insights/domain/reports.dart';
import 'package:budget_owl/features/whats_new/presentation/whats_new_notice.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/goal_progress.dart';
import 'package:budget_owl/shared/widgets/pay_link.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';

/// Home: "how is this month going, and does anything need me?" (dashboard.md).
///
/// - **Seven windows onto screens that exist.** Each card reads the endpoint its screen reads,
///   through the same provider and so the same cached copy, restates that endpoint's figures, and
///   opens that screen. No card adds up another's numbers, and nothing is summed across currencies.
/// - **Home writes nothing** but hiding the bank's "matched" line, which a `VIEWER` is not offered;
///   only the check-in's button reads *Open* rather than *Start now*.
/// - **Cards load and fail on their own.** A failed read says so in that card, with Try again; the
///   check-in card is a convenience and simply stays hidden.
/// - **The month is the phone's own**, as on Bills & income.
class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final now = ref.watch(clockProvider)();
    final today = CalendarDate.of(now);
    final period = currentPeriod(now);
    final end = comingUpEnd(today);
    final next = YearMonth.of(end) == period ? null : period.shift(1);
    final canWrite = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;

    final checkIn = ref.watch(checkInProvider(null));
    final summary = ref.watch(periodSummaryProvider(period));
    final bills = ref.watch(billsProvider(BillsQuery(period)));
    final nextBills = next == null ? null : ref.watch(billsProvider(BillsQuery(next)));
    final spending = ref.watch(spendingByCategoryProvider((month: period.wire, tagId: null)));
    final envelopes = ref.watch(envelopesProvider(period.wire));
    final accounts = ref.watch(accountsProvider);
    final goals = ref.watch(goalsProvider);
    final debt = ref.watch(debtPlanProvider);
    final worth = ref.watch(netWorthProvider);

    Future<void> refresh() => Future.wait([
      ref.read(netWorthProvider.notifier).refresh(),
      if ((worth.data?.assetCount ?? 0) > 0)
        ref.read(netWorthHistoryProvider(HistoryRange.oneYear).notifier).refresh(),
      ref.read(checkInProvider(null).notifier).refresh(),
      ref.read(periodSummaryProvider(period).notifier).refresh(),
      ref.read(adviceProvider(period).notifier).refresh(),
      ref.read(billsProvider(BillsQuery(period)).notifier).refresh(),
      if (next != null) ref.read(billsProvider(BillsQuery(next)).notifier).refresh(),
      ref.read(spendingByCategoryProvider((month: period.wire, tagId: null)).notifier).refresh(),
      ref.read(envelopesProvider(period.wire).notifier).refresh(),
      ref.read(accountsProvider.notifier).refresh(),
      ref.read(goalsProvider.notifier).refresh(),
      ref.read(debtPlanProvider.notifier).refresh(),
    ]);

    final locale = context.localeName;
    final numbers = intl.NumberFormat.decimalPattern(locale);
    final daysInMonth = DateTime.utc(period.year, period.month + 1, 0).day;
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

    return Screen(
      title: l.nav_home,
      onRefresh: refresh,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(
            l.home_heading(
              period.long(locale),
              numbers.format(today.day),
              numbers.format(daysInMonth),
            ),
          ),
          const WhatsNewNotice(),
          if (stale != null)
            Gutter(
              child: StaleBanner(fetchedAt: stale.fetchedAt!, error: stale.error!),
            ),
          if (canWrite)
            // The one quick action: it opens the envelope sheet, which writes; Home itself does not.
            Gutter(
              child: OutlinedButton.icon(
                onPressed: () => unawaited(
                  showEnvelopeSheet(
                    context,
                    period: period.wire,
                    currency: ref.read(signedInProvider)?.membership?.baseCurrency ?? '',
                    categories: ref.read(categoriesProvider).data ?? const [],
                    quick: true,
                  ),
                ),
                icon: const Icon(Icons.add),
                label: Text(l.envelopes_addToThisMonth),
              ),
            ),
          _CheckInCard(
            snapshot: checkIn,
            canWrite: canWrite,
            billAsks: ref.watch(billMatchesProvider).data?.asksTotal ?? 0,
          ),
          // One quiet line for what was matched on its own: the bank's transfers and card payments
          // (bank-connections.md rule 28c) and bills marked paid (#163). Only when there is some.
          HomeBankLines(onOpen: () => context.go('/more/bank')),
          _LeftCard(snapshot: summary, period: period),
          // #30, #31: Home writes nothing, so its tips offer Pay and no Dismiss.
          MonthAdvice(period: period, canWrite: canWrite, dismissible: false),
          _SpendingCard(snapshot: spending, period: period),
          _ComingUpCard(
            snapshot: next == null || nextBills == null
                ? _pages([bills])
                : _pages([bills, nextBills]),
            today: today,
            onRetry: () => unawaited(
              Future.wait([
                ref.read(billsProvider(BillsQuery(period)).notifier).refresh(),
                if (next != null) ref.read(billsProvider(BillsQuery(next)).notifier).refresh(),
              ]),
            ),
          ),
          _EnvelopesCard(snapshot: envelopes, period: period),
          _AccountsCard(snapshot: accounts),
          _GoalsCard(snapshot: goals),
          _DebtCard(snapshot: debt),
          _NetWorthCard(snapshot: worth),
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
Snapshot<List<BillsPage>> _pages(List<Snapshot<BillsPage>> parts) {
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

/// A card on Home: its heading, what it shows, and — when it names a screen — a tap anywhere on it
/// that opens that screen. Grows with the text; nothing in it has a fixed height.
class _HomeCard extends StatelessWidget {
  const _HomeCard({required this.title, required this.children, this.onOpen});

  final String title;
  final List<Widget> children;
  final VoidCallback? onOpen;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final content = Padding(
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(
                child: Semantics(header: true, child: Text(title, style: text.titleMedium)),
              ),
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

/// 1. Check-in: the prompt that used to sit above the ledger. Hidden on a completed week, unless
/// something still needs you (bank and bill questions, #163: Home's one count of the one Needs you
/// list), and on any failure — a convenience, never a gate.
class _CheckInCard extends StatelessWidget {
  const _CheckInCard({required this.snapshot, required this.canWrite, this.billAsks = 0});

  final Snapshot<Week> snapshot;
  final bool canWrite;
  final int billAsks;

  @override
  Widget build(BuildContext context) {
    final week = snapshot.data;
    final completed = week?.status == CheckInStatus.completed;
    final fromBank = (week?.stepNamed(StepName.whatsNew)?.bankQuestions ?? 0) + billAsks;
    if (week == null || snapshot.error != null || (completed && fromBank == 0)) {
      return const SizedBox.shrink();
    }
    final l = context.l10n;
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
        ? l.debt_open
        : week.status == CheckInStatus.draft
        ? l.checkIn_prompt_continue
        : l.checkIn_prompt_start;
    return _HomeCard(
      title: l.checkIn_prompt_label,
      children: [
        Sentence(completed ? line : '${l.checkIn_prompt_due} $line'),
        const SizedBox(height: SpaceTokens.s3),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: FilledButton(onPressed: () => context.go(Routes.checkIn), child: Text(action)),
        ),
      ],
    );
  }
}

/// 2. What's left: the summary's own figure, negative when the month does not add up.
class _LeftCard extends ConsumerWidget {
  const _LeftCard({required this.snapshot, required this.period});

  final Snapshot<PeriodSummary> snapshot;
  final YearMonth period;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return _HomeCard(
      title: l.bills_leftHeading,
      onOpen: () => context.go('/bills'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(periodSummaryProvider(period).notifier).refresh()),
          builder: (s) {
            if (nothingPlanned(s)) {
              return [Sentence(l.home_left_empty(period.long(context.localeName)))];
            }
            final short = isNegativeWire(s.left);
            String money(String wire) => context.money(s.money(wire));
            return [
              Wrap(
                crossAxisAlignment: WrapCrossAlignment.end,
                spacing: SpaceTokens.s2,
                children: [
                  AmountText(s.money(s.left), negativeIsBad: true, style: text.headlineMedium),
                  Padding(
                    padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s1),
                    child: Text(
                      short ? l.bills_short : l.bills_left,
                      style: text.bodyMedium?.copyWith(color: context.colors.muted),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: SpaceTokens.s2),
              if (s.committed != null)
                Sentence(l.bills_committed_leftIs(money(s.income), money(s.committed!))),
              Sentence(l.bills_stillToPayOf(money(s.billsOutstanding), money(s.bills))),
            ];
          },
        ),
      ],
    );
  }
}

/// 3. Spending by category (#142): this month's top-level categories as bars, the figures those of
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
                          child: ColoredBox(key: const Key('spending-bar'), color: c.accent),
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

/// 4. Coming up: what is overdue, then what falls due in the next two weeks.
class _ComingUpCard extends StatelessWidget {
  const _ComingUpCard({required this.snapshot, required this.today, required this.onRetry});

  final Snapshot<List<BillsPage>> snapshot;
  final CalendarDate today;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return _HomeCard(
      title: l.home_comingUp_heading,
      onOpen: () => context.go('/bills'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: onRetry,
          builder: (pages) {
            final rows = comingUp(pages, today);
            if (rows.isEmpty) return [Sentence(l.home_comingUp_empty)];
            return [for (final row in rows) _DueRow(row: row, today: today)];
          },
        ),
      ],
    );
  }
}

class _DueRow extends StatelessWidget {
  const _DueRow({required this.row, required this.today});

  final DueRow row;
  final CalendarDate today;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final o = row.occurrence;
    final days = daysBetween(today, o.dueDate);
    final when = o.overdue
        ? context.date(o.dueDate)
        : days == 0
        ? l.home_comingUp_dueToday
        : days == 1
        ? l.home_comingUp_dueTomorrow
        : l.home_comingUp_inDays(intl.NumberFormat.decimalPattern(context.localeName).format(days));
    return _Line(
      start: [
        Text(row.bill.name, style: text.titleSmall),
        Text(when, style: text.bodySmall?.copyWith(color: context.colors.muted)),
        if (row.bill.payAtUrl != null) PayLink(url: row.bill.payAtUrl, host: row.bill.payAtHost),
      ],
      end: [
        AmountText(row.bill.money(o.expectedAmount)),
        if (o.overdue) Tag(l.bills_overdueLabel, strong: true),
      ],
    );
  }
}

/// A row of a card: what it is at the start, its figures at the end — under it at large text.
class _Line extends StatelessWidget {
  const _Line({required this.start, required this.end});

  final List<Widget> start;
  final List<Widget> end;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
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
  );
}

/// 4. Envelopes: the three with least left for their size.
class _EnvelopesCard extends ConsumerWidget {
  const _EnvelopesCard({required this.snapshot, required this.period});

  final Snapshot<EnvelopePage> snapshot;
  final YearMonth period;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    return _HomeCard(
      title: l.nav_envelopes,
      onOpen: () => context.go('/more/envelopes'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(envelopesProvider(period.wire).notifier).refresh()),
          builder: (page) {
            final all = openEnvelopes(page);
            if (all.isEmpty) {
              return [Sentence(l.home_envelopes_empty(period.long(context.localeName)))];
            }
            return [
              for (final e in leastLeft(page))
                _Line(
                  start: [Text(e.name, style: text.titleSmall)],
                  end: [
                    Text(
                      e.overspent
                          ? l.home_envelopes_overBy(
                              context.money(Money(e.remaining.amount.abs(), e.currency)),
                            )
                          : l.home_envelopes_leftOf(
                              context.money(e.remaining),
                              context.money(e.amount),
                            ),
                      textDirection: context.amountDirection,
                      style: text.bodyMedium?.copyWith(
                        color: e.overspent ? context.colors.accentText : null,
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                    ),
                  ],
                ),
              CardNote(l.home_envelopes_all(numbers.format(all.length))),
            ];
          },
        ),
      ],
    );
  }
}

/// 5. Accounts: balances as the server sends them, grouped by currency when there are two, and
/// **never totalled**.
class _AccountsCard extends ConsumerWidget {
  const _AccountsCard({required this.snapshot});

  final Snapshot<AccountList> snapshot;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    return _HomeCard(
      title: l.nav_accounts,
      onOpen: () => context.go('/accounts'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(accountsProvider.notifier).refresh()),
          builder: (list) {
            final open = openAccounts(list);
            if (open.isEmpty) return [Sentence(l.home_accounts_empty)];
            final groups = groupByCurrency(open.take(accountLimit).toList());
            return [
              for (final group in groups) ...[
                if (groups.length > 1)
                  Padding(
                    padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
                    child: Text(
                      group.key,
                      style: text.labelSmall?.copyWith(color: context.colors.muted),
                    ),
                  ),
                for (final account in group.value)
                  _Line(
                    start: [Text(accountTitle(context, account), style: text.titleSmall)],
                    end: [AmountText(account.balance)],
                  ),
              ],
              CardNote(l.home_accounts_all(numbers.format(open.length))),
            ];
          },
        ),
      ],
    );
  }
}

/// 6. Goals: three, not-reached first, each opening its own page.
class _GoalsCard extends ConsumerWidget {
  const _GoalsCard({required this.snapshot});

  final Snapshot<GoalPage> snapshot;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    return _HomeCard(
      title: l.nav_goals,
      onOpen: () => context.go('/more/goals'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(goalsProvider.notifier).refresh()),
          builder: (page) {
            final open = openGoals(page);
            if (open.isEmpty) return [Sentence(l.home_goals_empty)];
            return [
              for (final goal in open.take(goalLimit)) _GoalRow(goal: goal),
              CardNote(l.home_goals_all(numbers.format(open.length))),
            ];
          },
        ),
      ],
    );
  }
}

class _GoalRow extends StatelessWidget {
  const _GoalRow({required this.goal});

  final Goal goal;

  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    hint: context.l10n.goals_openNamed(goal.name),
    child: InkWell(
      onTap: () => context.go('/more/goals/${Uri.encodeComponent(goal.id)}'),
      borderRadius: BorderRadius.circular(RadiusTokens.sm),
      child: Padding(
        padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
        child: GoalProgress(
          name: goal.name,
          targetMonth: goal.targetMonth,
          saved: goal.saved,
          target: goal.targetAmount,
          currency: goal.currency,
        ),
      ),
    ),
  );
}

/// 8. Net worth, restated from `GET /api/net-worth`. Shown only once the household has an asset,
/// and never while unknown: a household that records no assets sees Home as it was.
class _NetWorthCard extends ConsumerWidget {
  const _NetWorthCard({required this.snapshot});

  final Snapshot<NetWorth> snapshot;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final w = snapshot.data;
    if (w == null || w.assetCount == 0) return const SizedBox.shrink();
    final l = context.l10n;
    String m(String wire) => context.money(Money.fromWire(wire, w.currency));
    // Asked only while the card shows. Any failure — a server a release behind (404) included —
    // leaves the sparkline out without a word: the card's figures do not depend on it.
    final history = ref.watch(netWorthHistoryProvider(HistoryRange.oneYear));
    final line = history.error == null ? history.data : null;
    return _HomeCard(
      title: l.home_netWorth_heading,
      onOpen: () => context.go('/more/net-worth'),
      children: [
        Sentence(m(w.netWorth), style: Theme.of(context).textTheme.titleMedium),
        CardNote(l.home_netWorth_parts(m(w.assets), m(w.accounts), m(w.debts))),
        if (line != null && !line.isEmpty) NetWorthSparkline(history: line),
      ],
    );
  }
}

/// 7. Debt: the plan currency's group — what is owed, how many debts, and when they clear.
/// Hidden when there is no debt.
class _DebtCard extends ConsumerWidget {
  const _DebtCard({required this.snapshot});

  final Snapshot<Plan> snapshot;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final plan = snapshot.data;
    if (plan != null && plan.debtCount == 0) return const SizedBox.shrink();
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    return _HomeCard(
      title: l.nav_debtPlan,
      onOpen: () => context.go('/more/debt-plan'),
      children: [
        _Read(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(debtPlanProvider.notifier).refresh()),
          builder: (plan) {
            final group = plan.planGroup;
            if (group == null) return const [];
            final month = group.selected.debtFreeMonth;
            final others = plan.currencies.length - 1;
            return [
              Sentence(
                l.home_debt_owedAmount(context.money(group.money(group.owed))),
                style: text.titleMedium,
              ),
              CardNote(
                plan.debtCount == 1
                    ? l.home_debt_countOne
                    : l.home_debt_count(numbers.format(plan.debtCount)),
              ),
              const SizedBox(height: SpaceTokens.s2),
              Sentence(
                month == null
                    ? l.home_debt_seePlan
                    : l.debt_card_debtFree(monthText(month, context.localeName)),
              ),
              if (plan.mixedCurrency && others > 0)
                CardNote(
                  others == 1
                      ? l.home_debt_otherCurrencyOne
                      : l.home_debt_otherCurrencies(numbers.format(others)),
                ),
            ];
          },
        ),
      ],
    );
  }
}
