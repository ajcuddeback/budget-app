import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/net_worth_history.dart';
import 'package:budget_owl/features/assets/presentation/net_worth_history_card.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/hero_card.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat;
import 'package:material_ui/material_ui.dart';

/// "1 vehicle, 2 metals and 1 other": the kinds owned and how many of each, from the server's
/// `assetsByKind`, in its order. Counts it was given; nothing is added up here.
String kindsText(AppLocalizations l, List<KindTotal> kinds) {
  final parts = [
    for (final k in kinds)
      if (k.count > 0) _kindCount(l, k.kind, k.count),
  ];
  if (parts.length < 2) return parts.firstOrNull ?? '';
  return l.netWorth_list(parts.sublist(0, parts.length - 1).join(', '), parts.last);
}

String _kindCount(AppLocalizations l, String kind, int count) {
  final n = '$count';
  final one = count == 1;
  return switch (kind) {
    'PROPERTY' =>
      one ? l.netWorth_kindCount_PROPERTY_one(n) : l.netWorth_kindCount_PROPERTY_other(n),
    'VEHICLE' => one ? l.netWorth_kindCount_VEHICLE_one(n) : l.netWorth_kindCount_VEHICLE_other(n),
    'PRECIOUS_METAL' =>
      one
          ? l.netWorth_kindCount_PRECIOUS_METAL_one(n)
          : l.netWorth_kindCount_PRECIOUS_METAL_other(n),
    'INVESTMENT' =>
      one ? l.netWorth_kindCount_INVESTMENT_one(n) : l.netWorth_kindCount_INVESTMENT_other(n),
    _ => one ? l.netWorth_kindCount_OTHER_one(n) : l.netWorth_kindCount_OTHER_other(n),
  };
}

/// Net worth (net-worth-history.md, assets.md): what the household has, minus what it owes, in its
/// base currency. The hero is today's figure (`GET /api/net-worth`), where the line started and the
/// line (`GET /api/net-worth/history`), its points a list on request; then the three parts, each
/// opening its screen, and a note for each thing another currency leaves out. Every figure is the
/// server's; nothing here adds anything up. The web's `/net-worth`.
class NetWorthScreen extends ConsumerStatefulWidget {
  const NetWorthScreen({super.key});

  @override
  ConsumerState<NetWorthScreen> createState() => _NetWorthScreenState();
}

class _NetWorthScreenState extends ConsumerState<NetWorthScreen> {
  HistoryRange _range = HistoryRange.oneYear;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final worth = ref.watch(netWorthProvider);
    final names = {
      HistoryRange.threeMonths: l.netWorth_history_range_threeMonths,
      HistoryRange.oneYear: l.netWorth_history_range_oneYear,
      HistoryRange.all: l.netWorth_history_range_all,
    };
    return Screen(
      title: l.netWorth_title,
      onRefresh: () {
        ref.invalidate(netWorthHistoryProvider);
        return ref.read(netWorthProvider.notifier).refresh();
      },
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.netWorth_lede),
          Gutter(
            child: Semantics(
              label: l.netWorth_history_range_label,
              container: true,
              // Chips that wrap, as the metals' range does: three segments clip at a large text size.
              child: Wrap(
                spacing: SpaceTokens.s2,
                runSpacing: SpaceTokens.s1,
                children: [
                  for (final range in HistoryRange.values)
                    ChoiceChip(
                      label: Text(names[range]!),
                      selected: range == _range,
                      onSelected: (_) => setState(() => _range = range),
                    ),
                ],
              ),
            ),
          ),
          SnapshotView<NetWorth>(
            snapshot: worth,
            onRetry: () => unawaited(ref.read(netWorthProvider.notifier).refresh()),
            builder: (context, w, stale) => _NetWorthBody(worth: w, range: _range, stale: stale),
          ),
        ],
      ),
    );
  }
}

class _NetWorthBody extends ConsumerWidget {
  const _NetWorthBody({required this.worth, required this.range, required this.stale});

  final NetWorth worth;
  final HistoryRange range;
  final Widget? stale;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final w = worth;
    final debts = Money.fromWire(w.debts, w.currency);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (stale != null) Gutter(child: stale!),
        Padding(
          padding: const EdgeInsetsDirectional.symmetric(
            horizontal: SpaceTokens.s4,
            vertical: SpaceTokens.s2,
          ),
          child: HeroCard(
            mascot: null,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Semantics(
                  header: true,
                  child: Text(
                    l.netWorth_today(w.currency),
                    style: text.titleSmall?.copyWith(color: c.ink2),
                  ),
                ),
                // A figure never breaks across lines: it shrinks to fit a large text size instead.
                FittedBox(
                  fit: BoxFit.scaleDown,
                  alignment: AlignmentDirectional.centerStart,
                  child: AmountText(
                    Money.fromWire(w.netWorth, w.currency),
                    style: text.displayLarge,
                    negativeIsBad: true,
                  ),
                ),
                _HeroHistory(range: range),
              ],
            ),
          ),
        ),
        _PartCard(
          icon: BoIcons.bank,
          title: l.netWorth_inAccounts,
          amount: Money.fromWire(w.accounts, w.currency),
          onTap: () => context.go('/accounts'),
        ),
        _PartCard(
          icon: BoIcons.gem,
          title: l.netWorth_thingsYouOwn,
          amount: Money.fromWire(w.assets, w.currency),
          meta: kindsText(l, w.byKind),
          onTap: () => context.go('/more/assets'),
        ),
        _PartCard(
          icon: BoIcons.trendDown,
          title: l.netWorth_whatYouOwe,
          // What is owed, said as the minus it takes off: a sign, not a sum.
          amount: debts.isNegative || debts.amount.sign == 0
              ? debts
              : Money(-debts.amount, debts.currency),
          onTap: () => context.go('/more/debt-plan'),
        ),
        for (final n in w.notInTotal)
          _NotInTotalNote(
            title: l.netWorth_notIn(n.name),
            body: l.netWorth_notInWhy(
              context.money(Money.fromWire(n.amount, n.currency)),
              n.currency,
            ),
          ),
      ],
    );
  }
}

/// The hero's lower half: where the line started, the line, and its points as a list on request.
/// A server a release behind has no history (404): then nothing, and no error.
class _HeroHistory extends ConsumerStatefulWidget {
  const _HeroHistory({required this.range});

  final HistoryRange range;

  @override
  ConsumerState<_HeroHistory> createState() => _HeroHistoryState();
}

class _HeroHistoryState extends ConsumerState<_HeroHistory> {
  bool _table = false;

  @override
  Widget build(BuildContext context) {
    final snapshot = ref.watch(netWorthHistoryProvider(widget.range));
    if (historyUnsupported(snapshot)) return const SizedBox.shrink();
    final year = CalendarDate.of(ref.watch(clockProvider)()).year;
    return SnapshotView<NetWorthHistory>(
      snapshot: snapshot,
      onRetry: () => ref.read(netWorthHistoryProvider(widget.range).notifier).refresh(),
      builder: (context, history, stale) => _body(context, history, stale, year),
    );
  }

  Widget _body(BuildContext context, NetWorthHistory history, Widget? stale, int year) {
    final l = context.l10n;
    final c = context.colors;
    final small = Theme.of(context).textTheme.bodySmall?.copyWith(color: c.ink2);
    final line = history.isEmpty ? l.netWorth_history_empty : startText(context, history, year);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        ?stale,
        if (line != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
            child: Text(line, style: small),
          ),
        if (!history.isEmpty) ...[
          const SizedBox(height: SpaceTokens.s3),
          // The picture is for the eye; the list below is what it says, for everyone.
          ExcludeSemantics(
            child: MonthsLineChart(
              label: l.netWorth_history_heading,
              series: [
                netWorthSeries(context, history, name: l.netWorth_history_line, color: c.chart1),
              ],
              scale: ChartScale.fit,
              // One line, named by the hero above it: no key.
              showKey: false,
              yFormat: (wire) => context.money(Money.fromWire(wire, history.currency)),
              unavailable: l.netWorth_history_empty,
            ),
          ),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              onPressed: () => setState(() => _table = !_table),
              child: Semantics(
                expanded: _table,
                child: Text(_table ? l.netWorth_hideTable : l.netWorth_showTable),
              ),
            ),
          ),
          if (_table)
            for (final p in history.monthEnds)
              Container(
                decoration: BoxDecoration(
                  border: Border(bottom: BorderSide(color: c.line)),
                ),
                child: FigureLine(
                  label: monthText(p.month, context.localeName),
                  figure: AmountText(Money.fromWire(p.netWorth, history.currency)),
                ),
              ),
        ],
      ],
    );
  }
}

/// "On September 1 it was $6,444.82." or, once the server sends `change`, "Up $2,140.30 since
/// September". A day or month of another year than [year] carries its year.
String? startText(BuildContext context, NetWorthHistory history, int year) {
  final l = context.l10n;
  final line = heroLine(history);
  if (line == null) return null;
  final locale = context.localeName;
  final day = CalendarDate.parse(line.day);
  final thisYear = day.year == year;
  final at = DateTime.utc(day.year, day.month, day.day);
  final amount = context.money(Money.fromWire(line.amount, history.currency));
  return switch (line.kind) {
    HeroLineKind.was => l.netWorth_wasOn(
      (thisYear ? DateFormat.MMMMd(locale) : DateFormat.yMMMMd(locale)).format(at),
      amount,
    ),
    HeroLineKind.up => l.netWorth_upSince(
      amount,
      (thisYear ? DateFormat.MMMM(locale) : DateFormat.yMMMM(locale)).format(at),
    ),
    HeroLineKind.down => l.netWorth_downSince(
      amount,
      (thisYear ? DateFormat.MMMM(locale) : DateFormat.yMMMM(locale)).format(at),
    ),
  };
}

/// One of the three parts: its icon, its name, the server's figure, and the screen it opens.
class _PartCard extends StatelessWidget {
  const _PartCard({
    required this.icon,
    required this.title,
    required this.amount,
    required this.onTap,
    this.meta,
  });

  final BoIcons icon;
  final String title;
  final Money amount;
  final String? meta;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(RadiusTokens.lg),
          child: Padding(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Container(
                      width: SizeTokens.avatarMd,
                      height: SizeTokens.avatarMd,
                      decoration: BoxDecoration(
                        color: c.brandSoft,
                        borderRadius: BorderRadius.circular(RadiusTokens.sm),
                      ),
                      alignment: Alignment.center,
                      child: BoIcon(icon, size: TypeScaleTokens.heading, color: c.brand),
                    ),
                    const SizedBox(width: SpaceTokens.s3),
                    Expanded(child: Text(title, style: text.titleSmall)),
                  ],
                ),
                const SizedBox(height: SpaceTokens.s2),
                AmountText(amount, style: text.headlineMedium),
                if (meta case final said? when said.isNotEmpty)
                  Text(said, style: text.bodySmall?.copyWith(color: c.ink2)),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// "Berlin Savings isn't in this total." on the information ground, with why.
class _NotInTotalNote extends StatelessWidget {
  const _NotInTotalNote({required this.title, required this.body});

  final String title;
  final String body;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: c.infoSoft,
          borderRadius: BorderRadius.circular(RadiusTokens.lg),
        ),
        child: Padding(
          padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              BoIcon(BoIcons.globe, size: TypeScaleTokens.heading, color: c.info),
              const SizedBox(width: SpaceTokens.s3),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(title, style: text.titleSmall?.copyWith(color: c.ink)),
                    Text(body, style: text.bodyMedium?.copyWith(color: c.ink)),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
