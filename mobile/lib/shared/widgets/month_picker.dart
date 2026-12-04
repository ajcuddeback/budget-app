import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:intl/intl.dart';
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
