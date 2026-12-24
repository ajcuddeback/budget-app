import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/credit_usage.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:decimal/decimal.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

/// The server's four-place ratio as a whole percentage in the reader's numbers: `0.0637` is "6%".
String percentOfRatio(BuildContext context, String ratio) {
  final whole = (Decimal.parse(ratio) * Decimal.fromInt(100)).round();
  return wholePercent(context, whole.toBigInt().toInt());
}

/// A whole percentage in the reader's numbers: `30` is "30%".
String wholePercent(BuildContext context, int percent) =>
    '${NumberFormat.decimalPattern(context.localeName).format(percent)}%';

/// How much of a credit limit is used: *"34% used · $3,275.00 available"*, a bar, and — at full
/// size — the household's note for the level reached (#64, #31 parts 1–2). The web's
/// `app-credit-usage`, drawn the same way.
///
/// **Shared and presentational**: the card's page, the accounts list and a debt's page all draw
/// usage through this, and anything later that says how full a card is (tips, #31 part 3) should
/// too. Every figure is the server's; only the bar's geometry is worked out here.
///
/// - **The bar is read as one sentence** — *"Credit used, 34% of the limit used"* — so a screen
///   reader hears the figure, not a shape. Over the limit fills it, and the words say by how much.
/// - **Never colour alone**: the fill steps from olive to the accent as it fills, and the note says
///   it in words. [compact] (the accounts list) keeps the figure and drops the note.
class CreditUsageView extends StatelessWidget {
  const CreditUsageView({required this.usage, this.compact = false, this.name, super.key});

  final CreditUsage usage;
  final bool compact;

  /// Names the meter where several share a screen: *"Travel Card: credit used"*.
  final String? name;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final percent = percentOfRatio(context, usage.utilization);
    final fraction =
        amountFraction(usage.owed.amount.toString(), usage.creditLimit.amount.toString()) ?? 0;
    final filled = fraction <= 0 ? 0.0 : (fraction > 1 ? 1.0 : fraction);
    final fill = switch (usage.level) {
      UsageLevel.warning => c.accent,
      UsageLevel.high => c.accentText,
      _ => c.accent2,
    };
    final available = usage.overLimit
        ? l.creditUsage_overBy(
            context.money(Money(-usage.available.amount, usage.available.currency)),
          )
        : l.creditUsage_available(context.money(usage.available));
    final lineStyle = compact
        ? text.bodySmall?.copyWith(color: c.muted)
        : text.bodyMedium?.copyWith(fontWeight: FontWeight.w600);
    final said = name == null ? l.creditUsage_meterLabel : l.creditUsage_meterLabelNamed(name!);
    final note = compact ? null : _note(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      mainAxisSize: MainAxisSize.min,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          spacing: SpaceTokens.s3,
          runSpacing: SpaceTokens.s1,
          children: [
            Text(l.creditUsage_used(percent), style: lineStyle),
            Text(
              available,
              textDirection: context.amountDirection,
              style: (compact ? text.bodySmall : text.bodyMedium)?.copyWith(
                color: usage.overLimit ? c.accentText : (compact ? c.muted : null),
                fontWeight: usage.overLimit ? FontWeight.w600 : null,
                fontFeatures: const [FontFeature.tabularFigures()],
              ),
            ),
          ],
        ),
        const SizedBox(height: SpaceTokens.s1),
        Semantics(
          label: said,
          value: l.creditUsage_meterText(percent),
          excludeSemantics: true,
          child: ClipRRect(
            borderRadius: BorderRadius.circular(RadiusTokens.sm),
            child: SizedBox(
              height: compact ? SpaceTokens.s1 : SpaceTokens.s2,
              child: Stack(
                children: [
                  Positioned.fill(child: ColoredBox(color: c.goalTrack)),
                  FractionallySizedBox(
                    alignment: AlignmentDirectional.centerStart,
                    widthFactor: filled,
                    heightFactor: 1,
                    child: ColoredBox(color: fill),
                  ),
                ],
              ),
            ),
          ),
        ),
        if (note != null) ...[const SizedBox(height: SpaceTokens.s2), note],
      ],
    );
  }

  Widget? _note(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final percent = usage.levelPercent;
    if (usage.level == UsageLevel.none || percent == null) return null;
    final threshold = wholePercent(context, percent);
    final said = switch (usage.level) {
      UsageLevel.high when usage.overLimit => l.creditUsage_overLimit,
      UsageLevel.high => l.creditUsage_high(threshold),
      UsageLevel.warning => l.creditUsage_warning(threshold),
      _ => l.creditUsage_note(threshold),
    };
    if (usage.level == UsageLevel.note) {
      return Text(said, style: text.bodySmall?.copyWith(color: c.muted));
    }
    // A warning is the web's alert: a bordered block tinted with the accent.
    return DecoratedBox(
      decoration: BoxDecoration(
        color: Color.alphaBlend(c.accent.withValues(alpha: 0.14), c.bg),
        borderRadius: BorderRadius.circular(RadiusTokens.md),
        border: Border.all(color: c.accent),
      ),
      child: Padding(
        padding: const EdgeInsetsDirectional.symmetric(
          horizontal: SpaceTokens.s4,
          vertical: SpaceTokens.s3,
        ),
        child: Text(said, style: text.bodyMedium),
      ),
    );
  }
}
