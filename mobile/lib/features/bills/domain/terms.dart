import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart' show Formats;
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/said.dart';
import 'package:budget_owl/shared/terms_history.dart';

/// One row of a bill's amount history, **oldest first** from the server (ADR-0056).
///
/// [effectiveFrom] is null for the first row, which has always applied and cannot be removed.
final class BillTermsRow {
  const BillTermsRow({
    required this.id,
    required this.effectiveFrom,
    required this.expectedAmount,
    required this.currency,
    required this.amountVaries,
    required this.tolerance,
  });

  factory BillTermsRow.fromJson(JsonMap json) {
    final from = json.stringOrNull('effectiveFrom');
    return BillTermsRow(
      id: json.string('id'),
      effectiveFrom: from == null ? null : CalendarDate.parse(from),
      expectedAmount: json.amount('expectedAmount'),
      currency: json.string('currency'),
      amountVaries: json.boolean('amountVaries'),
      tolerance: json.amountOrNull('tolerance'),
    );
  }

  final String id;
  final CalendarDate? effectiveFrom;
  final String expectedAmount;
  final String currency;
  final bool amountVaries;
  final String? tolerance;
}

/// `GET /api/bills/{id}/terms`: a bare JSON array, oldest first.
List<BillTermsRow> decodeBillTerms(String body) => [
  for (final row in decodeObjectList(body)) BillTermsRow.fromJson(row),
];

/// A bill's amount history as the sheet lists it: **newest first**, each row saying only what
/// changed against the row before it — the web's `billTermsHistory`.
///
/// The server sends the rows oldest first, which is the order the comparison runs in; the list is
/// reversed at the end. The first row says what the bill started as. Nothing here adds or subtracts
/// an amount: figures are shown as the server sent them (ADR-0006).
List<TermsHistoryRow> billTermsHistory(List<BillTermsRow> rows, Formats f) {
  final listed = <TermsHistoryRow>[];
  for (var index = 0; index < rows.length; index++) {
    final row = rows[index];
    final before = index == 0 ? null : rows[index - 1];
    final date = row.effectiveFrom;
    listed.add(
      TermsHistoryRow(
        id: row.id,
        from: termsFrom(f, worded: date == null ? null : f.date(date)),
        changes: before == null ? _startingTerms(row, f) : billChanges(before, row, f),
        // The first row has always applied; the server refuses to remove it, so it has no button.
        removable: index > 0 && date != null,
      ),
    );
  }
  return listed.reversed.toList();
}

List<String> _startingTerms(BillTermsRow row, Formats f) => [
  f.money(row.expectedAmount, row.currency),
  if (row.amountVaries && row.tolerance != null)
    f.message(Said('terms.bill.varies', {'tolerance': f.money(row.tolerance!, row.currency)})),
];

/// The fields that differ between two rows, worded; empty when nothing a bill dates moved.
List<String> billChanges(BillTermsRow before, BillTermsRow row, Formats f) {
  String money(String amount) => f.money(amount, row.currency);
  final items = <String>[];
  if (!sameAmount(before.expectedAmount, row.expectedAmount)) {
    items.add(termsArrow(f, money(before.expectedAmount), money(row.expectedAmount)));
  }
  if (!before.amountVaries && row.amountVaries) {
    items.add(f.message(Said('terms.bill.varies', {'tolerance': money(row.tolerance ?? '')})));
  } else if (before.amountVaries && !row.amountVaries) {
    items.add(f.message(const Said('terms.bill.fixed')));
  } else if (before.amountVaries &&
      row.amountVaries &&
      !sameAmount(before.tolerance ?? '', row.tolerance ?? '')) {
    items.add(
      f.message(
        Said('terms.bill.toleranceChange', {
          'from': money(before.tolerance ?? ''),
          'to': money(row.tolerance ?? ''),
        }),
      ),
    );
  }
  return items;
}

/// Whether a patch carries a change to the fields a bill dates, so it needs "From when?".
bool billPatchChangesAmount(Map<String, Object?> patch) =>
    patch.containsKey('expectedAmount') ||
    patch.containsKey('amountVaries') ||
    patch.containsKey('tolerance');
