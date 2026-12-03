import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart' show Formats;
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/said.dart';
import 'package:budget_owl/shared/terms_history.dart';

/// One row of a debt's history of terms, **oldest first** from the server (ADR-0056).
///
/// [effectiveMonth] is `YYYY-MM`, or null for the first row, which has always applied and cannot be
/// removed. [apr] is null when the rate is solved; the other nullable figures are absent. Every
/// amount stays the server's string (ADR-0006).
final class DebtTermsRow {
  const DebtTermsRow({
    required this.id,
    required this.currency,
    required this.minimumPayment,
    this.effectiveMonth,
    this.apr,
    this.payment,
    this.monthsLeft,
    this.payoffMonth,
    this.originalTermMonths,
    this.escrowPerPayment,
    this.insurancePerPayment,
    this.feesPerPayment,
    this.extraPerMonth,
  });

  factory DebtTermsRow.fromJson(JsonMap json) => DebtTermsRow(
    id: json.string('id'),
    effectiveMonth: json.monthOrNull('effectiveMonth'),
    apr: _rate(json, 'apr'),
    minimumPayment: json.amount('minimumPayment'),
    payment: json.amountOrNull('payment'),
    monthsLeft: json.integerOrNull('monthsLeft'),
    payoffMonth: json.monthOrNull('payoffMonth'),
    originalTermMonths: json.integerOrNull('originalTermMonths'),
    escrowPerPayment: json.amountOrNull('escrowPerPayment'),
    insurancePerPayment: json.amountOrNull('insurancePerPayment'),
    feesPerPayment: json.amountOrNull('feesPerPayment'),
    extraPerMonth: json.amountOrNull('extraPerMonth'),
    currency: json.string('currency'),
  );

  final String id;
  final String? effectiveMonth;
  final String? apr;
  final String minimumPayment;
  final String? payment;
  final int? monthsLeft;
  final String? payoffMonth;
  final int? originalTermMonths;
  final String? escrowPerPayment;
  final String? insurancePerPayment;
  final String? feesPerPayment;
  final String? extraPerMonth;
  final String currency;
}

/// `GET /api/debts/{id}/terms`: a bare JSON array, oldest first.
List<DebtTermsRow> decodeDebtTerms(String body) => [
  for (final row in decodeObjectList(body)) DebtTermsRow.fromJson(row),
];

/// A debt's history of terms as the Terms tab lists it: **newest first**, each row saying only
/// what changed against the row before it — the web's `debtTermsHistory`.
List<TermsHistoryRow> debtTermsHistory(List<DebtTermsRow> rows, Formats f) {
  final listed = <TermsHistoryRow>[];
  for (var index = 0; index < rows.length; index++) {
    final row = rows[index];
    final month = row.effectiveMonth;
    listed.add(
      TermsHistoryRow(
        id: row.id,
        from: termsFrom(f, worded: month == null ? null : f.month(month)),
        changes: debtChanges(index == 0 ? null : rows[index - 1], row, f),
        // The first row has always applied; the server refuses to remove it, so it has no button.
        removable: index > 0 && month != null,
      ),
    );
  }
  return listed.reversed.toList();
}

/// The fields that differ between a row and the one before it, worded as *"escrow $600.00 →
/// $650.00"*. With no row before it, the row's own figures are listed instead, leaving out the ones
/// that are none. Compared as the strings that will be shown, so "no change" means nothing a reader
/// could see changed (`600` and `600.0000` agree).
List<String> debtChanges(DebtTermsRow? before, DebtTermsRow row, Formats f) {
  String say(String key, [Map<String, String> params = const {}]) => f.message(Said(key, params));
  final none = say('terms.none');
  String money(String? amount) => amount == null ? '' : f.money(amount, row.currency);
  String optional(String? amount) =>
      amount == null || sameAmount(amount, '0') ? none : money(amount);
  String rate(String? apr) =>
      apr == null ? say('terms.solved') : say('terms.value.rate', {'rate': f.rate(apr)});
  String count(int? months) => months == null ? none : '$months';
  String term(int? months) =>
      months == null ? none : say('terms.value.months', {'count': f.count(months)});
  String month(String? period) => period == null ? none : f.month(period);

  // [label, old, new] in the order a statement lists them.
  final fields = <(String, String?, String)>[
    ('terms.field.apr', before == null ? null : rate(before.apr), rate(row.apr)),
    (
      'terms.field.minimum',
      before == null ? null : money(before.minimumPayment),
      money(row.minimumPayment),
    ),
    (
      'terms.field.payment',
      before == null ? null : optional(before.payment),
      optional(row.payment),
    ),
    (
      'terms.field.monthsLeft',
      before == null ? null : count(before.monthsLeft),
      count(row.monthsLeft),
    ),
    (
      'terms.field.payoffMonth',
      before == null ? null : month(before.payoffMonth),
      month(row.payoffMonth),
    ),
    (
      'terms.field.originalTerm',
      before == null ? null : term(before.originalTermMonths),
      term(row.originalTermMonths),
    ),
    (
      'terms.field.escrow',
      before == null ? null : optional(before.escrowPerPayment),
      optional(row.escrowPerPayment),
    ),
    (
      'terms.field.insurance',
      before == null ? null : optional(before.insurancePerPayment),
      optional(row.insurancePerPayment),
    ),
    (
      'terms.field.fees',
      before == null ? null : optional(before.feesPerPayment),
      optional(row.feesPerPayment),
    ),
    (
      'terms.field.extra',
      before == null ? null : optional(before.extraPerMonth),
      optional(row.extraPerMonth),
    ),
  ];

  final items = <String>[];
  for (final (label, old, now) in fields) {
    final name = say(label);
    if (old == null) {
      // Nothing before: list what the row has, and skip what it does not.
      if (now != none) items.add('$name $now');
    } else if (old != now) {
      items.add('$name ${termsArrow(f, old, now)}');
    }
  }
  return items;
}

/// Whether a patch carries a change to a field a debt dates, so it needs "From which month?".
///
/// Read from the patch the form built rather than from the form, so it can never disagree with
/// what is about to be sent: a field is dated exactly when the patch mentions it.
bool debtPatchChangesTerms(Map<String, Object?> patch) => const [
  'apr',
  'minimumPayment',
  'payment',
  'monthsLeft',
  'payoffMonth',
  'originalTermMonths',
  'escrowPerPayment',
  'insurancePerPayment',
  'feesPerPayment',
  'extraPerMonth',
].any(patch.containsKey);

/// A rate is a percentage with up to six places: checked as `Debt` checks it, kept as the string.
String? _rate(JsonMap json, String key) {
  final value = json.stringOrNull(key);
  if (value != null && !RegExp(r'^-?[0-9]{1,15}(\.[0-9]{1,6})?$').hasMatch(value)) {
    throw UnexpectedJson('$key is not a rate');
  }
  return value;
}
