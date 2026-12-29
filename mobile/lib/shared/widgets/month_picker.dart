import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:intl/intl.dart' hide TextDirection;
import 'package:material_ui/material_ui.dart';

/// The earliest month the server accepts for a dated change of terms (ADR-0056).
final YearMonth earliestTermsMonth = YearMonth(1900, 1);

/// A month chosen from a month and a year — the web's month input, from 1900 on. Returns the month
/// chosen, or null when the dialog was dismissed. [title] is the question being answered.
Future<YearMonth?> pickTermsMonth(
  BuildContext context, {
  required YearMonth initial,
  required YearMonth now,
  required String title,
}) {
  final lastYear = initial.year > now.year + 30 ? initial.year : now.year + 30;
  return showDialog<YearMonth>(
    context: context,
    builder: (dialogContext) {
      var month = initial.month;
      var year = initial.year;
      final l = dialogContext.l10n;
      final locale = dialogContext.localeName;
      return StatefulBuilder(
        builder: (context, setState) => AlertDialog(
          title: Text(title),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                DropdownButtonFormField<int>(
                  initialValue: month,
                  isExpanded: true,
                  decoration: InputDecoration(labelText: l.bills_month),
                  items: [
                    for (var m = 1; m <= 12; m++)
                      DropdownMenuItem(
                        value: m,
                        child: Text(DateFormat.MMMM(locale).format(DateTime.utc(2026, m))),
                      ),
                  ],
                  onChanged: (m) => setState(() => month = m ?? month),
                ),
                const SizedBox(height: SpaceTokens.s3),
                DropdownButtonFormField<int>(
                  initialValue: year,
                  isExpanded: true,
                  decoration: InputDecoration(labelText: l.terms_year),
                  items: [
                    for (var y = earliestTermsMonth.year; y <= lastYear; y++)
                      DropdownMenuItem(
                        value: y,
                        child: Text(DateFormat.y(locale).format(DateTime.utc(y))),
                      ),
                  ],
                  onChanged: (y) => setState(() => year = y ?? year),
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(dialogContext).pop(),
              child: Text(l.common_cancel),
            ),
            FilledButton(
              onPressed: () => Navigator.of(dialogContext).pop(YearMonth(year, month)),
              child: Text(l.common_done),
            ),
          ],
        ),
      );
    },
  );
}

/// The month a screen is showing, with a step back and forward: a pill, two named buttons and the
/// month between them in the display face. The month is a live region, so a screen reader hears the
/// new month after a step. The screen owns the month and answers [onChanged]. The web's
/// `app-month-switcher`.
class MonthSwitcher extends StatelessWidget {
  const MonthSwitcher({required this.month, required this.onChanged, super.key});

  final YearMonth month;
  final ValueChanged<YearMonth> onChanged;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final l = context.l10n;
    // The chevrons point the way the month moves, so they swap sides with the reading direction.
    final rtl = Directionality.of(context) == TextDirection.rtl;
    return DecoratedBox(
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.pill),
      ),
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s1),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          spacing: SpaceTokens.s1,
          children: [
            IconButton(
              tooltip: l.common_previousMonth,
              color: c.ink2,
              onPressed: () => onChanged(month.shift(-1)),
              icon: BoIcon(rtl ? BoIcons.chevR : BoIcons.chevL, size: TypeScaleTokens.bodyLg),
            ),
            Flexible(
              child: Semantics(
                liveRegion: true,
                child: Padding(
                  padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s2),
                  child: Text(
                    month.long(context.localeName),
                    textAlign: TextAlign.center,
                    style: Theme.of(context).textTheme.titleLarge,
                  ),
                ),
              ),
            ),
            IconButton(
              tooltip: l.common_nextMonth,
              color: c.ink2,
              onPressed: () => onChanged(month.shift(1)),
              icon: BoIcon(rtl ? BoIcons.chevL : BoIcons.chevR, size: TypeScaleTokens.bodyLg),
            ),
          ],
        ),
      ),
    );
  }
}
