import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:decimal/decimal.dart';

/// The figures for correcting an account's balance, exactly as the server worked them out
/// (accounts.md, Correct balance, #133). **This client does no arithmetic**: every figure is the
/// server's, shown with the usual money formatting.
final class BalanceCorrectionFigures {
  const BalanceCorrectionFigures({
    required this.currency,
    required this.asOf,
    required this.balanceAsOf,
    required this.statedBalance,
    required this.difference,
    required this.balance,
    required this.laterEntries,
  });

  factory BalanceCorrectionFigures.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return BalanceCorrectionFigures(
      currency: currency,
      asOf: CalendarDate.parse(json.string('asOf')),
      balanceAsOf: Money.fromWire(json.string('balanceAsOf'), currency),
      statedBalance: Money.fromWire(json.string('statedBalance'), currency),
      difference: Money.fromWire(json.string('difference'), currency),
      balance: Money.fromWire(json.string('balance'), currency),
      laterEntries: json.boolean('laterEntries'),
    );
  }

  final String currency;
  final CalendarDate asOf;

  /// What Nightjar Budget had at the end of [asOf].
  final Money balanceAsOf;

  /// The bank's figure, as typed.
  final Money statedBalance;

  /// The correction: signed.
  final Money difference;

  /// Today's balance once the correction is recorded.
  final Money balance;

  /// Rows dated after [asOf] exist, so [balance] differs from [statedBalance].
  final bool laterEntries;

  /// Nothing to correct: the server writes nothing for it (`422 balance-already-matches`).
  bool get matches => difference.amount == Decimal.zero;
}

/// The body of both calls. [note] is sent only to the write, and only when there is one.
Map<String, Object?> balanceCorrectionBody({
  required String statedBalance,
  required CalendarDate asOf,
  String? note,
}) {
  final trimmed = note?.trim() ?? '';
  return {
    'statedBalance': statedBalance.trim(),
    'asOf': asOf.iso,
    if (trimmed.isNotEmpty) 'note': trimmed,
  };
}
