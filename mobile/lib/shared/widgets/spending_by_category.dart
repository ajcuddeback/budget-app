import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/routing/router.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/home/domain/home_cards.dart';
import 'package:nightjar/features/insights/domain/reports.dart';
import 'package:nightjar/shared/widgets/parts_bar.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/year_month.dart';

/// Spending by category (#142): [period]'s top-level categories as bars, the figures those of
/// Insights' *Where the month went*. Home's card and Budget's both draw it; each frames it with its
/// own heading and its own read. Every amount is the endpoint's; the only arithmetic is the
/// dimensionless ratio that sets a bar's length.
class SpendingByCategoryView extends StatelessWidget {
  const SpendingByCategoryView({required this.report, required this.period, super.key});

  final SpendingByCategory report;
  final YearMonth period;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final locale = context.localeName;
    final numbers = intl.NumberFormat.decimalPattern(locale);
    final month = period.long(locale);
    final group = spendingGroup(report);
    final rows = group == null ? const <CategorySpending>[] : spendingRows(group);
    if (group == null || (rows.isEmpty && group.uncategorisedCount == 0)) {
      // Empty tracks where the bars will be: the card says what will fill it, not a blank.
      final ghost = Container(
        height: SpaceTokens.s3,
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(RadiusTokens.pill),
          border: Border.all(color: context.colors.lineStrong),
        ),
      );
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s4,
        children: [
          ExcludeSemantics(
            child: Column(spacing: SpaceTokens.s4, children: [ghost, ghost]),
          ),
          Sentence(l.home_spending_empty(month)),
        ],
      );
    }
    final others = report.currencies.length - 1;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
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
        if (spendingVersus(group) case final versus?)
          // This month by its name alone, as on the web, so it never repeats a page's month title.
          _Versus(
            versus: versus,
            month: intl.DateFormat.MMMM(locale).format(DateTime.utc(period.year, period.month)),
            lastMonth: period.shift(-1).long(locale),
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
                  SpendingRow(row: row, fraction: spendingBarFraction(row, rows.first)),
              ],
            ),
          ),
        ],
        if (rows.length > spendingLimit)
          CardLink(
            text: l.home_spending_all(numbers.format(rows.length)),
            onTap: () => context.go('/more/insights'),
          ),
        if (group.uncategorisedCount > 0)
          CardLink(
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
      ],
    );
  }
}

/// *This month against last* (0.9.1): this month so far (`--chart-2`) and all of last month
/// (`--chart-4`, a pair the dataviz validator passes in both themes), two bars on one scale ([spendingVersus]), each beside its month's name. The
/// sentences above carry both figures, so the drawing is left out of semantics rather than read
/// twice.
class _Versus extends StatelessWidget {
  const _Versus({required this.versus, required this.month, required this.lastMonth});

  final ({double now, double before}) versus;
  final String month;
  final String lastMonth;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final style = Theme.of(context).textTheme.bodySmall?.copyWith(color: c.ink2);
    Widget bar(String name, double share, Color color, Key key) => Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s1,
        children: [
          Text(name, style: style),
          PartsBar(parts: [(share: share, color: color, key: key)]),
        ],
      ),
    );
    return ExcludeSemantics(
      key: const Key('spending-versus'),
      child: Padding(
        padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1, bottom: SpaceTokens.s2),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            bar(month, versus.now, c.chart2, const Key('versus-this')),
            bar(lastMonth, versus.before, c.chart4, const Key('versus-last')),
          ],
        ),
      ),
    );
  }
}

/// A category's name, its amount and a bar under them. The bar is drawn only from what the text
/// already says, so it is left out of semantics; colour carries nothing on its own.
class SpendingRow extends StatelessWidget {
  const SpendingRow({required this.row, required this.fraction, super.key});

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
                        Positioned.fill(child: ColoredBox(color: c.barTrack)),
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
class CardLink extends StatelessWidget {
  const CardLink({required this.text, required this.onTap, super.key});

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
                ?.copyWith(color: context.colors.brand, decoration: TextDecoration.underline),
          ),
        ),
      ),
    ),
  );
}
