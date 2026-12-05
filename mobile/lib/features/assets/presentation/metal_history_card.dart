import 'dart:async';

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/metal_history_repository.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/features/assets/presentation/metal_swatch.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Metals over time" (assets.md, *Value history*): one small chart per metal held, each on its own
/// fitted scale and headed by the metal, its value now and its change over the range; a range
/// switch; the resolution; and a table of each metal and the total.
///
/// Shown only when the household holds a metal (the screen decides). A server a release behind has
/// no history route (404), and then the card is simply absent. Every figure is the server's; the
/// only arithmetic is the difference between two of its points and the sum of those differences.
class MetalHistoryCard extends ConsumerStatefulWidget {
  const MetalHistoryCard({super.key});

  @override
  ConsumerState<MetalHistoryCard> createState() => _MetalHistoryCardState();
}

class _MetalHistoryCardState extends ConsumerState<MetalHistoryCard> {
  MetalRange _range = MetalRange.month;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final snapshot = ref.watch(metalHistoryProvider(_range));
    if (metalHistoryUnsupported(snapshot)) return const SizedBox.shrink();
    return PlanCard(
      title: l.assets_history_heading,
      children: [
        Semantics(
          label: l.assets_history_range_label,
          container: true,
          child: Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s1,
            children: [
              for (final range in MetalRange.values)
                ChoiceChip(
                  label: Text(_rangeName(l, range)),
                  selected: range == _range,
                  onSelected: (_) => setState(() => _range = range),
                ),
            ],
          ),
        ),
        SnapshotView<MetalHistory>(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(metalHistoryProvider(_range).notifier).refresh()),
          builder: (context, history, stale) => _HistoryBody(history: history, stale: stale),
        ),
      ],
    );
  }
}

String _rangeName(AppLocalizations l, MetalRange range) => switch (range) {
  MetalRange.week => l.assets_history_range_1w,
  MetalRange.month => l.assets_history_range_1m,
  MetalRange.threeMonths => l.assets_history_range_3m,
  MetalRange.year => l.assets_history_range_1y,
  MetalRange.all => l.assets_history_range_all,
};

String _resolutionName(AppLocalizations l, MetalResolution resolution) => switch (resolution) {
  MetalResolution.readings => l.assets_history_resolution_readings,
  MetalResolution.fourHourly => l.assets_history_resolution_four_hourly,
  MetalResolution.daily => l.assets_history_resolution_daily,
  MetalResolution.weekly => l.assets_history_resolution_weekly,
  MetalResolution.monthly => l.assets_history_resolution_monthly,
};

/// One metal's chart line. The metals differ in weight and dash as well as colour, so four of them
/// stay apart in greyscale, as on the web.
ChartSeries _line(BuildContext context, MetalHistory history, MetalSeries line) {
  final l = context.l10n;
  final name = metalLabel(l, line.metal);
  final first = line.points.first;
  final last = line.points.last;
  String money(String wire) => context.money(Money.fromWire(wire, history.currency));
  String day(String iso) => context.date(CalendarDate.parse(iso));
  return ChartSeries(
    id: line.metal,
    name: name,
    said: l.assets_history_said(
      name,
      money(first.value),
      day(first.day),
      money(last.value),
      day(last.day),
    ),
    points: [
      for (final p in line.points) ChartPoint(p.day.substring(0, 7), p.value, day: p.day, at: p.at),
    ],
    compared: line.metal == 'PLATINUM',
    baseline: line.metal == 'PALLADIUM',
    accent2: line.metal == 'SILVER',
    color: metalColor(context.colors, line.metal),
  );
}

/// A change with its sign said: a rise gets an explicit plus, so direction never rests on colour.
String _move(BuildContext context, String wire, String currency) {
  final money = Money.fromWire(wire, currency);
  final text = context.money(money);
  return money.amount.sign > 0 ? '+$text' : text;
}

class _HistoryBody extends StatelessWidget {
  const _HistoryBody({required this.history, required this.stale});

  final MetalHistory history;
  final Widget? stale;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final drawn = [
      for (final s in history.series)
        if (s.points.length >= 2) s,
    ];
    final figures = metalFigures(history.series);
    String money(String wire) => context.money(Money.fromWire(wire, history.currency));
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (stale != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
            child: stale,
          ),
        if (drawn.isEmpty)
          CardNote(l.assets_history_empty)
        else ...[
          for (final line in drawn)
            _Panel(
              history: history,
              line: line,
              row: figures.rows.firstWhere((r) => r.metal == line.metal),
            ),
          CardNote(
            '${_resolutionName(l, history.resolution)} · ${l.assets_history_currency(history.currency)}',
          ),
          if (!history.livePrices) CardNote(l.assets_history_liveOff),
          const SizedBox(height: SpaceTokens.s3),
          Semantics(
            container: true,
            label: l.assets_history_heading,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                _TableRow(
                  metal: l.assets_field_metal,
                  now: l.assets_history_now,
                  change: l.assets_history_change,
                  header: true,
                ),
                for (final row in figures.rows)
                  _TableRow(
                    metal: metalLabel(l, row.metal),
                    now: row.now == null ? l.assets_history_noPrice : money(row.now!),
                    change: row.change == null
                        ? '—'
                        : _move(context, row.change!, history.currency),
                    muted: row.now == null,
                  ),
                if (figures.rows.length > 1)
                  _TableRow(
                    metal: l.assets_history_total,
                    now: figures.totalNow == null ? '—' : money(figures.totalNow!),
                    change: figures.totalChange == null
                        ? '—'
                        : _move(context, figures.totalChange!, history.currency),
                    strong: true,
                  ),
              ],
            ),
          ),
        ],
      ],
    );
  }
}

/// One metal: its name, its value now and its change over the range, over its own chart.
class _Panel extends StatelessWidget {
  const _Panel({required this.history, required this.line, required this.row});

  final MetalHistory history;
  final MetalSeries line;
  final MetalChange row;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final name = metalLabel(l, line.metal);
    final now = row.now;
    final change = row.change;
    return Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            header: true,
            child: Wrap(
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: SpaceTokens.s3,
              runSpacing: SpaceTokens.s1,
              children: [
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    MetalSwatch(metal: line.metal),
                    const SizedBox(width: SpaceTokens.s2),
                    Flexible(child: Text(name, style: text.titleSmall)),
                  ],
                ),
                if (now != null) AmountText(Money.fromWire(now, history.currency)),
                if (change != null)
                  Text(
                    _move(context, change, history.currency),
                    textDirection: context.amountDirection,
                    style: text.bodyMedium?.copyWith(color: context.colors.muted),
                  ),
              ],
            ),
          ),
          const SizedBox(height: SpaceTokens.s2),
          MonthsLineChart(
            label: l.assets_history_chartLabel(name),
            series: [_line(context, history, line)],
            scale: ChartScale.fit,
            showKey: false,
            yFormat: (wire) => context.money(Money.fromWire(wire, history.currency)),
            unavailable: l.assets_history_empty,
          ),
        ],
      ),
    );
  }
}

class _TableRow extends StatelessWidget {
  const _TableRow({
    required this.metal,
    required this.now,
    required this.change,
    this.header = false,
    this.strong = false,
    this.muted = false,
  });

  final String metal;
  final String now;
  final String change;
  final bool header;
  final bool strong;
  final bool muted;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final base = Theme.of(context).textTheme.bodyMedium;
    final style = base?.copyWith(
      color: header ? c.muted : null,
      fontWeight: header || strong ? FontWeight.w700 : null,
      fontFeatures: const [FontFeature.tabularFigures()],
    );
    Widget cell(String text, {required int flex, bool end = false, bool dim = false}) => Expanded(
      flex: flex,
      child: Text(
        text,
        style: dim ? style?.copyWith(color: c.muted) : style,
        textAlign: end ? TextAlign.end : TextAlign.start,
        // An amount reads in the language's direction, wherever the layout puts it.
        textDirection: end && !dim ? context.amountDirection : null,
      ),
    );
    return MergeSemantics(
      child: Container(
        padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
        decoration: BoxDecoration(
          border: Border(bottom: BorderSide(color: c.divider)),
        ),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            cell(metal, flex: 3),
            cell(now, flex: 4, end: true, dim: muted),
            const SizedBox(width: SpaceTokens.s2),
            cell(change, flex: 4, end: true),
          ],
        ),
      ),
    );
  }
}
