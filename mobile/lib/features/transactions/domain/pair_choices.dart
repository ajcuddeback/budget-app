import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';

/// The hand pairing's list, "This is a transfer…" (file-import.md rule 12, as amended by ADR-0082
/// on 2026-12-30). Pure, so each rule is tested once; the web's `pair-choices.ts` is the same.
///
/// - **Only rows that could be the other half**: not this row, another account, not already a leg,
///   not a balance correction, the other way round. A row in another currency stays listed: a
///   transfer may cross currencies (ADR-0033).
/// - **A synced row lists its likely other half first**, tagged *Same amount*: equal and opposite
///   in the same currency, synced too, nearest date first. Then everything else in ledger order.
/// - **A typed or imported row is never ranked** (rule 12).
/// - **Nothing is ever chosen** here. The person picks.
final class PairChoice {
  const PairChoice(this.row, {required this.sameAmount});

  final Transaction row;

  /// Equal and opposite, listed first. Never preselected.
  final bool sameAmount;
}

/// Whether the pair would accept these two rows as a transfer's two legs.
bool couldPair(Transaction row, Transaction candidate) =>
    candidate.id != row.id &&
    candidate.accountId != row.accountId &&
    !candidate.transfer &&
    !candidate.balanceCorrection &&
    candidate.amount.isNegative != row.amount.isNegative;

/// Equal and opposite, in one currency.
bool sameAmount(Transaction row, Transaction candidate) =>
    candidate.amount.currency == row.amount.currency &&
    candidate.amount.amount == -row.amount.amount;

int _daysApart(CalendarDate one, CalendarDate other) => DateTime.utc(
  one.year,
  one.month,
  one.day,
).difference(DateTime.utc(other.year, other.month, other.day)).inDays.abs();

/// [ledger] is the rows the screen has, in its order; [suggestions] is
/// `GET /api/bank-pairs/rows/{id}/suggestions`, empty from a server a release behind.
List<PairChoice> pairChoices(
  Transaction row,
  List<Transaction> ledger, {
  List<Transaction> suggestions = const [],
}) {
  final listed = [
    for (final t in ledger)
      if (couldPair(row, t)) t,
  ];
  if (!row.synced) return [for (final t in listed) PairChoice(t, sameAmount: false)];
  final first = <String, Transaction>{};
  for (final t in [...suggestions, ...listed]) {
    if (couldPair(row, t) && t.synced && sameAmount(row, t)) first.putIfAbsent(t.id, () => t);
  }
  final ranked = first.values.toList()
    ..sort((one, other) {
      final byDays = _daysApart(row.date, one.date).compareTo(_daysApart(row.date, other.date));
      if (byDays != 0) return byDays;
      final byDate = one.date.compareTo(other.date);
      return byDate != 0 ? byDate : one.id.compareTo(other.id);
    });
  return [
    for (final t in ranked) PairChoice(t, sameAmount: true),
    for (final t in listed)
      if (!first.containsKey(t.id)) PairChoice(t, sameAmount: false),
  ];
}
