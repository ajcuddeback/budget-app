import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/domain/net_worth_history.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Net worth over time" (net-worth-history.md, UI): a range switch, where history starts, the line
/// as the server returned it, and each month's last figure beneath it as the readable equivalent.
///
/// A server a release behind has no history endpoint (404), and then the card is simply absent.
/// Every figure is the server's; nothing here adds anything up.
class NetWorthHistoryCard extends ConsumerStatefulWidget {
  const NetWorthHistoryCard({super.key});

  @override
  ConsumerState<NetWorthHistoryCard> createState() => _NetWorthHistoryCardState();
}

class _NetWorthHistoryCardState extends ConsumerState<NetWorthHistoryCard> {
  HistoryRange _range = HistoryRange.oneYear;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(netWorthHistoryProvider(_range));
    if (historyUnsupported(snapshot)) return const SizedBox.shrink();
    final today = CalendarDate.of(ref.watch(clockProvider)());
    final names = {
      HistoryRange.threeMonths: l.netWorth_history_range_threeMonths,
      HistoryRange.oneYear: l.netWorth_history_range_oneYear,
      HistoryRange.all: l.netWorth_history_range_all,
    };
    return PlanCard(
      title: l.netWorth_history_heading,
      children: [
        CardNote(l.netWorth_history_body),
        const SizedBox(height: SpaceTokens.s3),
        Semantics(
          label: l.netWorth_history_range_label,
          container: true,
          child: SegmentedButton<HistoryRange>(
            segments: [
              for (final range in HistoryRange.values)
                ButtonSegment(value: range, label: Text(names[range]!)),
            ],
            selected: {_range},
            showSelectedIcon: false,
            onSelectionChanged: (chosen) => setState(() => _range = chosen.first),
          ),
        ),
        SnapshotView<NetWorthHistory>(
          snapshot: snapshot,
          onRetry: () => ref.read(netWorthHistoryProvider(_range).notifier).refresh(),
          builder: (context, history, stale) =>
              _HistoryBody(history: history, range: _range, today: today, stale: stale),
        ),
      ],
    );
  }
}

class _HistoryBody extends StatelessWidget {
  const _HistoryBody({
    required this.history,
    required this.range,
    required this.today,
    required this.stale,
  });

  final NetWorthHistory history;
  final HistoryRange range;
  final CalendarDate today;
  final Widget? stale;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    final start = history.startsWith;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (stale != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
            child: stale,
          ),
        if (start != null && startsAfterRange(history, range, today))
          CardNote(
            start.isAsset
                ? l.netWorth_history_startsValue(
                    monthText(history.startsOn!.substring(0, 7), locale),
                    start.name,
                  )
                : l.netWorth_history_startsBalance(
                    monthText(history.startsOn!.substring(0, 7), locale),
                    start.name,
                  ),
          ),
        if (history.isEmpty)
          CardNote(l.netWorth_history_empty)
        else ...[
          const SizedBox(height: SpaceTokens.s3),
          MonthsLineChart(
            label: l.netWorth_history_heading,
            series: [netWorthSeries(context, history, name: l.netWorth_history_line)],
            scale: ChartScale.fit,
            yFormat: (wire) => context.money(Money.fromWire(wire, history.currency)),
            unavailable: l.netWorth_history_empty,
          ),
          const SizedBox(height: SpaceTokens.s3),
          Semantics(
            container: true,
            label: l.netWorth_history_heading,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (final p in history.monthEnds)
                  Container(
                    decoration: BoxDecoration(
                      border: Border(bottom: BorderSide(color: context.colors.divider)),
                    ),
                    child: FigureLine(
                      label: monthText(p.month, locale),
                      figure: AmountText(Money.fromWire(p.netWorth, history.currency)),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ],
    );
  }
}

/// The one line net worth draws: every point the server returned, by day, with its two ends said
/// in a sentence — the chart's text alternative.
ChartSeries netWorthSeries(BuildContext context, NetWorthHistory history, {required String name}) {
  final l = context.l10n;
  final locale = context.localeName;
  final first = history.points.first;
  final last = history.points.last;
  String m(String wire) => context.money(Money.fromWire(wire, history.currency));
  return ChartSeries(
    id: 'net-worth',
    name: name,
    said: l.netWorth_history_said(
      m(first.netWorth),
      monthText(first.month, locale),
      m(last.netWorth),
      monthText(last.month, locale),
    ),
    points: [for (final p in history.points) ChartPoint(p.month, p.netWorth, day: p.day)],
    compared: false,
  );
}

/// Home's one-year sparkline: the line alone on a fitted scale, with a dashed zero line where the
/// year crossed it and no labels. Named for a screen reader by its two ends.
class NetWorthSparkline extends StatelessWidget {
  const NetWorthSparkline({required this.history, super.key});

  final NetWorthHistory history;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    final first = history.points.first;
    final last = history.points.last;
    String m(String wire) => context.money(Money.fromWire(wire, history.currency));
    final said = l.home_netWorth_sparkline(
      m(first.netWorth),
      monthText(first.month, locale),
      m(last.netWorth),
      monthText(last.month, locale),
    );
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      child: MonthsLineChart(
        label: said,
        series: [netWorthSeries(context, history, name: l.netWorth_history_line)],
        scale: ChartScale.fit,
        compact: true,
      ),
    );
  }
}
