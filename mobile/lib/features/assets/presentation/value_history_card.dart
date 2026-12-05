import 'dart:async';

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/data/asset_values_repository.dart';
import 'package:budget_owl/features/assets/domain/asset_values.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart' show MetalRange;
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "Value over time" on a Property, Vehicles or Other tab (assets.md, *Value history (#102)*): one
/// step line per asset of the kind, on one fitted scale, with the range switch the metals have.
///
/// A server a release behind has no such route (404), and then the card is simply absent. Every
/// figure is the server's string; nothing here is added up.
class ValueHistoryCard extends ConsumerStatefulWidget {
  const ValueHistoryCard({required this.kind, super.key});

  final String kind;

  @override
  ConsumerState<ValueHistoryCard> createState() => _ValueHistoryCardState();
}

class _ValueHistoryCardState extends ConsumerState<ValueHistoryCard> {
  MetalRange _range = MetalRange.month;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final args = (kind: widget.kind, range: _range);
    final snapshot = ref.watch(kindValueHistoryProvider(args));
    if (valuesUnsupported(snapshot)) return const SizedBox.shrink();
    return PlanCard(
      title: l.assets_values_heading,
      children: [
        ValueRangeChips(range: _range, onChanged: (range) => setState(() => _range = range)),
        SnapshotView<KindValueHistory>(
          snapshot: snapshot,
          onRetry: () => unawaited(ref.read(kindValueHistoryProvider(args).notifier).refresh()),
          builder: (context, history, stale) => _KindBody(history: history, stale: stale),
        ),
      ],
    );
  }
}

/// The time range switch, as the metals card has it: chips that wrap at large text.
class ValueRangeChips extends StatelessWidget {
  const ValueRangeChips({required this.range, required this.onChanged, super.key});

  final MetalRange range;
  final ValueChanged<MetalRange> onChanged;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return Semantics(
      label: l.assets_history_range_label,
      container: true,
      child: Wrap(
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s1,
        children: [
          for (final r in MetalRange.values)
            ChoiceChip(
              label: Text(rangeName(l, r)),
              selected: r == range,
              onSelected: (_) => onChanged(r),
            ),
        ],
      ),
    );
  }
}

String rangeName(AppLocalizations l, MetalRange range) => switch (range) {
  MetalRange.week => l.assets_history_range_1w,
  MetalRange.month => l.assets_history_range_1m,
  MetalRange.threeMonths => l.assets_history_range_3m,
  MetalRange.year => l.assets_history_range_1y,
  MetalRange.all => l.assets_history_range_all,
};

/// One asset's step line. [index] picks how it is drawn (plain, second accent, dashed, finer
/// dashes) so lines stay apart in greyscale; the name is always in the key.
ChartSeries valueLine(
  BuildContext context,
  AssetValueSeries line, {
  required int index,
  required String currency,
}) {
  final l = context.l10n;
  String money(String wire) => context.money(Money.fromWire(wire, currency));
  String day(String iso) => context.date(CalendarDate.parse(iso));
  final first = line.points.first;
  final last = line.points.last;
  return ChartSeries(
    id: line.assetId,
    name: line.name,
    said: l.assets_values_said(
      line.name,
      money(first.value),
      day(first.day),
      money(last.value),
      day(last.day),
    ),
    points: [
      for (final p in stepPoints(line.points))
        ChartPoint(p.day.substring(0, 7), p.value, day: p.day),
    ],
    compared: index % 4 == 2,
    baseline: index % 4 == 3,
    accent2: index % 4 == 1,
  );
}

class _KindBody extends StatelessWidget {
  const _KindBody({required this.history, required this.stale});

  final KindValueHistory history;
  final Widget? stale;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    // One scale means one currency: an asset in another is named, never drawn beside the rest.
    final inBase = [
      for (final s in history.series)
        if (s.currency == history.currency && s.points.isNotEmpty) s,
    ];
    final others = [
      for (final s in history.series)
        if (s.currency != history.currency) s,
    ];
    final drawn = [
      for (final s in inBase)
        if (stepPoints(s.points).length >= 2) s,
    ];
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
          CardNote(inBase.isEmpty ? l.assets_values_empty : l.assets_values_onePoint)
        else ...[
          // More than one asset in the household's currency: their total, on its own scale.
          if (inBase.length > 1 && history.total.length >= 2)
            _Panel(
              heading: l.assets_values_total,
              now: money(history.total.last.value),
              chart: MonthsLineChart(
                label: l.assets_values_chartLabel(l.assets_values_total),
                series: [
                  valueLine(
                    context,
                    AssetValueSeries(
                      assetId: 'total',
                      name: l.assets_values_total,
                      kind: history.kind,
                      currency: history.currency,
                      points: history.total,
                    ),
                    index: 0,
                    currency: history.currency,
                  ),
                ],
                scale: ChartScale.fit,
                showKey: false,
                yFormat: money,
                unavailable: l.assets_values_empty,
              ),
            ),
          // Each asset on its own fitted scale, so a cheap one is not flattened by a dear one.
          for (var i = 0; i < drawn.length; i++)
            _Panel(
              heading: drawn[i].name,
              now: money(drawn[i].points.last.value),
              chart: MonthsLineChart(
                label: l.assets_values_chartLabel(drawn[i].name),
                series: [valueLine(context, drawn[i], index: i, currency: history.currency)],
                scale: ChartScale.fit,
                showKey: false,
                yFormat: money,
                unavailable: l.assets_values_empty,
              ),
            ),
          CardNote('${l.assets_values_steps} ${l.assets_history_currency(history.currency)}'),
        ],
        for (final s in others) CardNote(l.assets_values_notDrawn(s.name, s.currency)),
      ],
    );
  }
}

/// One chart under a heading that names it and says what it is worth now.
class _Panel extends StatelessWidget {
  const _Panel({required this.heading, required this.now, required this.chart});

  final String heading;
  final String now;
  final Widget chart;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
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
                Text(heading, style: text.titleSmall),
                Text(now, textDirection: context.amountDirection, style: text.bodyMedium),
              ],
            ),
          ),
          const SizedBox(height: SpaceTokens.s2),
          chart,
        ],
      ),
    );
  }
}
