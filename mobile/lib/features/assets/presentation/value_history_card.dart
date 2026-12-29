import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/assets/domain/asset_values.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart' show MetalRange;
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:material_ui/material_ui.dart';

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
