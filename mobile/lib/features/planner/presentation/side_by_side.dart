import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:material_ui/material_ui.dart';

/// One month's *still free*, real beside scenario, and the server's difference between them: the
/// web's `app-side-by-side`. The difference is the comparison's own `difference.left`; nothing here
/// subtracts. Its sign is a character and a word, never colour alone.
class SideBySide extends StatelessWidget {
  const SideBySide({required this.comparison, super.key});

  final Comparison comparison;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    String money(String wire) => formatMoney(Money.fromWire(wire, comparison.currency), locale);
    final left = comparison.difference.left;
    final direction = directionOf(left);
    final amount = money(magnitudeOfDifference(left));
    final (figure, note) = switch (direction) {
      Direction.more => (l.planner_side_differenceMore(amount), l.planner_side_moreFree),
      Direction.less => (l.planner_side_differenceLess(amount), l.planner_side_lessFree),
      Direction.same => (l.planner_side_differenceSame(amount), l.planner_side_sameFree),
    };
    final tiles = [
      _Tile(
        label: l.planner_side_real,
        figure: money(comparison.real.left),
        note: l.planner_side_stillFree,
      ),
      _Tile(
        label: l.planner_side_scenario,
        figure: money(comparison.scenario.left),
        note: l.planner_side_stillFree,
      ),
      _Tile(
        label: l.planner_side_difference,
        figure: figure,
        note: note,
        better: direction == Direction.more,
      ),
    ];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        // Real and scenario share a row; the difference reads under them at full width.
        IntrinsicHeight(
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Expanded(child: tiles[0]),
              const SizedBox(width: SpaceTokens.s3),
              Expanded(child: tiles[1]),
            ],
          ),
        ),
        const SizedBox(height: SpaceTokens.s3),
        tiles[2],
      ],
    );
  }
}

class _Tile extends StatelessWidget {
  const _Tile({required this.label, required this.figure, required this.note, this.better = false});

  final String label;
  final String figure;
  final String note;
  final bool better;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final ink = better ? c.positive : c.ink;
    final quiet = better ? c.positive : c.ink2;
    return MergeSemantics(
      child: Container(
        padding: const EdgeInsets.all(SpaceTokens.s4),
        decoration: BoxDecoration(
          color: better ? c.positiveSoft : c.surfaceSunk,
          borderRadius: BorderRadius.circular(RadiusTokens.md),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: text.titleSmall?.copyWith(color: c.ink2)),
            const SizedBox(height: SpaceTokens.s1),
            Text(figure, style: text.headlineMedium?.copyWith(color: ink)),
            const SizedBox(height: SpaceTokens.s1),
            Text(note, style: text.bodySmall?.copyWith(color: quiet)),
          ],
        ),
      ),
    );
  }
}
