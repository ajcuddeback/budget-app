import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/domain/requests.dart';
import 'package:decimal/decimal.dart';
import 'package:intl/intl.dart' show NumberFormat;
import 'package:material_ui/material_ui.dart';

/// One line of a split as the form holds it. [key] keeps a line's fields its own when another
/// line above it is removed.
final class SplitLineDraft {
  SplitLineDraft({required this.key, this.categoryId, this.categoryName, String amount = ''})
    : amount = TextEditingController(text: amount);

  final int key;
  final TextEditingController amount;
  String? categoryId;

  /// The name the row was filed under, for a category since archived that a picker no longer
  /// offers: shown so an untouched line keeps it.
  final String? categoryName;

  void dispose() => amount.dispose();
}

/// A category a split line may be filed under: its id and how it reads ("Bills › Utilities").
typedef CategoryChoice = ({String id, String label});

/// The lines of a split (transactions.md, UI): each an unsigned amount that takes the form's
/// direction and a category, then **Left to split** — the amount less the lines, live, in
/// [Decimal] — turning to *Adds up* at zero. **Add a line** up to 20, a remove button on each down
/// to two, and **Don't split** to go back to one category.
///
/// Dumb: the sheet holds the lines and decides what Save waits for.
class SplitEditor extends StatelessWidget {
  const SplitEditor({
    required this.lines,
    required this.categories,
    required this.remainder,
    required this.currency,
    required this.onChanged,
    required this.onAdd,
    required this.onRemove,
    required this.onUnsplit,
    super.key,
  });

  final List<SplitLineDraft> lines;
  final List<CategoryChoice> categories;

  /// Null while the amount or a line is not an amount yet.
  final Decimal? remainder;

  /// The account's, for showing what is left; null before an account is chosen.
  final String? currency;
  final VoidCallback onChanged;
  final VoidCallback onAdd;
  final void Function(SplitLineDraft line) onRemove;
  final VoidCallback onUnsplit;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    // Large text: the category moves under its amount rather than squeezing both.
    final stacked = MediaQuery.textScalerOf(context).scale(1) > 1.5;
    final left = remainder;
    final addsUp = left != null && left == Decimal.zero;
    final canRemove = lines.length > minSplitLines;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            Expanded(
              child: Semantics(
                header: true,
                child: Text(l.transactions_splitLegend, style: text.labelLarge),
              ),
            ),
            TextButton(onPressed: onUnsplit, child: Text(l.transactions_splitStop)),
          ],
        ),
        Padding(
          padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
          child: Text(l.transactions_splitHint, style: text.bodySmall?.copyWith(color: c.muted)),
        ),
        for (var i = 0; i < lines.length; i++)
          Padding(
            key: ValueKey('split-line-${lines[i].key}'),
            padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
            child: Semantics(
              container: true,
              child: _line(context, lines[i], i, stacked: stacked, canRemove: canRemove),
            ),
          ),
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: SpaceTokens.s2,
          children: [
            // Said politely as it changes, so a screen reader hears what is left after each line.
            Semantics(
              liveRegion: true,
              child: Text(
                addsUp
                    ? l.transactions_splitAddsUp
                    : left == null || currency == null
                    ? l.transactions_splitUnknown
                    : '${l.transactions_splitLeft} ${leftText(context, left, currency!)}',
                style: text.titleSmall?.copyWith(
                  color: addsUp ? context.palette.incoming : c.accentText,
                  fontFeatures: const [FontFeature.tabularFigures()],
                ),
              ),
            ),
            if (lines.length < maxSplitLines)
              TextButton.icon(
                onPressed: onAdd,
                icon: const Icon(Icons.add),
                label: Text(l.transactions_splitAddLine),
              )
            else
              Text(
                l.transactions_splitMaxLines('$maxSplitLines'),
                style: text.bodySmall?.copyWith(color: c.muted),
              ),
          ],
        ),
      ],
    );
  }

  Widget _line(
    BuildContext context,
    SplitLineDraft line,
    int index, {
    required bool stacked,
    required bool canRemove,
  }) {
    final l = context.l10n;
    final amount = TextFormField(
      controller: line.amount,
      keyboardType: const TextInputType.numberWithOptions(decimal: true),
      autocorrect: false,
      enableSuggestions: false,
      onChanged: (_) => onChanged(),
      decoration: InputDecoration(labelText: l.transactions_splitAmount('${index + 1}')),
      validator: (value) =>
          parseAmountInput(value ?? '') is ValidAmount ? null : l.validation_positiveAmount,
    );
    final known = categories.any((choice) => choice.id == line.categoryId);
    final category = DropdownButtonFormField<String?>(
      initialValue: line.categoryId,
      isExpanded: true,
      decoration: InputDecoration(labelText: l.transactions_splitCategory('${index + 1}')),
      items: [
        DropdownMenuItem<String?>(
          child: Text(l.transactions_needsCategory, maxLines: 1, overflow: TextOverflow.ellipsis),
        ),
        for (final choice in categories)
          DropdownMenuItem<String?>(
            value: choice.id,
            child: Text(choice.label, maxLines: 1, overflow: TextOverflow.ellipsis),
          ),
        if (line.categoryId != null && !known)
          DropdownMenuItem<String?>(
            value: line.categoryId,
            child: Text(line.categoryName ?? '', maxLines: 1, overflow: TextOverflow.ellipsis),
          ),
      ],
      onChanged: (value) {
        line.categoryId = value;
        onChanged();
      },
    );
    final remove = IconButton(
      tooltip: l.transactions_splitRemoveLine('${index + 1}'),
      onPressed: canRemove ? () => onRemove(line) : null,
      icon: const Icon(Icons.remove_circle_outline),
    );
    if (stacked) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(child: amount),
              remove,
            ],
          ),
          const SizedBox(height: SpaceTokens.s2),
          category,
        ],
      );
    }
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(flex: 2, child: amount),
        const SizedBox(width: SpaceTokens.s2),
        Expanded(flex: 3, child: category),
        remove,
      ],
    );
  }
}

/// What is left to split, for reading. Formatted in the currency's own decimals as every amount is,
/// **unless that would round it**: a line may have four places, and a remainder of 0.0001 shown as
/// "€0.00" would be a zero it is not, beside a Save that stays off. Then the exact decimal is shown
/// with the currency's code, as the web shows it.
String leftText(BuildContext context, Decimal left, String currency) {
  final digits =
      NumberFormat.simpleCurrency(locale: context.localeName, name: currency).decimalDigits ?? 2;
  if (left.round(scale: digits) == left) return context.money(Money(left, currency));
  final sign = left.sign < 0 ? minusSign : '';
  return '$sign${left.abs()} $currency';
}
