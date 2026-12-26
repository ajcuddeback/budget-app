import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:material_ui/material_ui.dart';

/// One month, real beside scenario: income, committed and What's left, each as its own block with
/// **Real**, **Scenario** and **Difference** stacked under its name, because three columns do not fit
/// a phone at large text.
///
/// Every figure is the server's, and the difference is the server's too: **this widget adds and
/// subtracts nothing**. A difference is said in words and a sign (*"+$525.00 more left"*), with a
/// tinted ground and an edge bar as well, so colour is never the only signal. A negative What's
/// left uses the accent text colour, as on Budget, and is never clamped.
class ComparisonCard extends StatefulWidget {
  const ComparisonCard({required this.comparison, required this.monthName, super.key});

  final Comparison comparison;
  final String monthName;

  @override
  State<ComparisonCard> createState() => _ComparisonCardState();
}

class _ComparisonCardState extends State<ComparisonCard> {
  bool _showParts = false;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = widget.comparison;
    return PlanCard(
      title: widget.monthName,
      children: [
        FigureBlock(
          label: l.planner_figures_income,
          real: c.real.income,
          scenario: c.scenario.income,
          difference: c.difference.income,
          currency: c.currency,
        ),
        const Divider(),
        FigureBlock(
          label: l.planner_figures_committed,
          real: c.real.committed,
          scenario: c.scenario.committed,
          difference: c.difference.committed,
          currency: c.currency,
          moreIsGood: false,
        ),
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton.icon(
            onPressed: () => setState(() => _showParts = !_showParts),
            icon: Icon(_showParts ? Icons.expand_less : Icons.expand_more),
            label: Text(_showParts ? l.planner_phone_partsHide : l.planner_phone_parts),
          ),
        ),
        if (_showParts) ...[
          FigureBlock(
            label: l.planner_figures_bills,
            real: c.real.billsExcludingDebts,
            scenario: c.scenario.billsExcludingDebts,
            difference: c.difference.billsExcludingDebts,
            currency: c.currency,
            moreIsGood: false,
            compact: true,
          ),
          FigureBlock(
            label: l.planner_figures_envelopes,
            real: c.real.envelopesAllocated,
            scenario: c.scenario.envelopesAllocated,
            difference: c.difference.envelopesAllocated,
            currency: c.currency,
            moreIsGood: false,
            compact: true,
          ),
          FigureBlock(
            label: l.planner_figures_debt,
            real: c.real.debtPayments,
            scenario: c.scenario.debtPayments,
            difference: c.difference.debtPayments,
            currency: c.currency,
            moreIsGood: false,
            compact: true,
          ),
          FigureBlock(
            label: l.planner_figures_goals,
            real: c.real.goalsSetAside,
            scenario: c.scenario.goalsSetAside,
            difference: c.difference.goalsSetAside,
            currency: c.currency,
            compact: true,
          ),
          // ADR-0064 (#108): two more terms of Committed, absent from an older server.
          if (c.real.overPlan != null &&
              c.scenario.overPlan != null &&
              c.difference.overPlan != null)
            FigureBlock(
              label: l.planner_figures_overPlan,
              real: c.real.overPlan!,
              scenario: c.scenario.overPlan!,
              difference: c.difference.overPlan!,
              currency: c.currency,
              moreIsGood: false,
              compact: true,
            ),
          if (c.real.notInPlan != null &&
              c.scenario.notInPlan != null &&
              c.difference.notInPlan != null)
            FigureBlock(
              label: l.planner_figures_notInPlan,
              real: c.real.notInPlan!,
              scenario: c.scenario.notInPlan!,
              difference: c.difference.notInPlan!,
              currency: c.currency,
              moreIsGood: false,
              compact: true,
            ),
        ],
        const Divider(),
        FigureBlock(
          label: l.planner_figures_left,
          real: c.real.left,
          scenario: c.scenario.left,
          difference: c.difference.left,
          currency: c.currency,
          isLeft: true,
        ),
      ],
    );
  }
}

/// The sentence for a server-computed [difference]: *"+$120.00 more left"*, *"-$50.00 less"*, or
/// *"No change"*. The sign is in the words as well as the figure.
String differenceSaid(
  AppLocalizations l,
  String difference,
  String currency,
  String locale, {
  required bool isLeft,
}) {
  final direction = directionOf(difference);
  if (direction == Direction.same) return l.planner_diff_same;
  final amount = formatMoney(Money.fromWire(magnitudeOfDifference(difference), currency), locale);
  return switch ((direction, isLeft)) {
    (Direction.more, true) => l.planner_diff_moreLeft(amount),
    (Direction.less, true) => l.planner_diff_lessLeft(amount),
    (Direction.more, false) => l.planner_diff_more(amount),
    _ => l.planner_diff_less(amount),
  };
}

/// One figure, real beside scenario, with the server's difference said in words under them.
class FigureBlock extends StatelessWidget {
  const FigureBlock({
    required this.label,
    required this.real,
    required this.scenario,
    required this.difference,
    required this.currency,
    this.isLeft = false,
    this.moreIsGood = true,
    this.compact = false,
    super.key,
  });

  final String label;
  final String real;
  final String scenario;
  final String difference;
  final String currency;
  final bool isLeft;

  /// Whether more of this figure is better for the household: income and What's left, yes;
  /// committed money and its parts, no. It decides only the edge colour, never the words.
  final bool moreIsGood;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final colors = context.colors;
    final direction = directionOf(difference);
    final said = differenceSaid(l, difference, currency, context.localeName, isLeft: isLeft);
    final edge = switch (direction) {
      Direction.more => moreIsGood ? colors.positive : colors.warning,
      Direction.less => moreIsGood ? colors.warning : colors.positive,
      Direction.same => colors.divider,
    };
    Widget amount(String wire, {bool strong = false}) => AmountText(
      Money.fromWire(wire, currency),
      negativeIsBad: isLeft,
      style: strong ? text.titleMedium : text.bodyLarge,
    );
    return MergeSemantics(
      child: Padding(
        padding: EdgeInsetsDirectional.only(
          top: compact ? SpaceTokens.s1 : SpaceTokens.s2,
          bottom: compact ? SpaceTokens.s1 : SpaceTokens.s2,
          start: compact ? SpaceTokens.s4 : 0,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Semantics(
              header: !compact,
              child: Text(label, style: compact ? text.labelLarge : text.titleSmall),
            ),
            FigureLine(label: l.planner_figures_real, figure: amount(real)),
            FigureLine(label: l.planner_figures_scenario, figure: amount(scenario, strong: true)),
            Container(
              margin: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
              padding: const EdgeInsetsDirectional.symmetric(
                horizontal: SpaceTokens.s3,
                vertical: SpaceTokens.s2,
              ),
              decoration: BoxDecoration(
                color: direction == Direction.same
                    ? null
                    : Color.alphaBlend(edge.withAlpha(36), colors.card),
                borderRadius: BorderRadius.circular(RadiusTokens.sm),
                border: BorderDirectional(start: BorderSide(color: edge, width: 4)),
              ),
              child: Wrap(
                alignment: WrapAlignment.spaceBetween,
                crossAxisAlignment: WrapCrossAlignment.center,
                spacing: SpaceTokens.s2,
                children: [
                  Text(
                    l.planner_figures_difference,
                    style: text.bodyMedium?.copyWith(color: colors.muted),
                  ),
                  Text(
                    said,
                    textDirection: context.amountDirection,
                    style: text.bodyMedium?.copyWith(fontWeight: FontWeight.w600),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
