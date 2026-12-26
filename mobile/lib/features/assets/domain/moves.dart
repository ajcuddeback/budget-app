import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';

/// What money moved does to an investment's value (#161, ADR-0079): the bank's figure is the
/// value, a value entry follows the money, or the cash line does. An unknown one from a newer
/// server reads as a value entry, the plainest sentence.
enum ValueRule {
  fromBank,
  valueEntry,
  cashLine;

  static ValueRule parse(String? wire) => switch (wire) {
    'FROM_BANK' => fromBank,
    'CASH_LINE' => cashLine,
    _ => valueEntry,
  };
}

/// One move between an account and an investment.
final class Move {
  const Move({
    required this.id,
    required this.contribution,
    required this.date,
    required this.amount,
    required this.accountName,
    required this.recordedTransaction,
  });

  factory Move.fromJson(JsonMap json) => Move(
    id: json.string('id'),
    contribution: json.string('kind') == 'CONTRIBUTION',
    date: _date(json, 'date'),
    amount: wireMoney(json.string('amount'), json.string('currency'), 'amount'),
    accountName: json.string('accountName'),
    recordedTransaction: json.boolean('recordedTransaction'),
  );

  final String id;

  /// Money went into the investment; else it came out.
  final bool contribution;
  final CalendarDate date;

  /// Positive, in the investment's currency.
  final Money amount;
  final String accountName;

  /// Whether the move wrote the account's row, which undo deletes.
  final bool recordedTransaction;
}

/// An investment's money in and out over a range, and its growth, worked out by the server:
/// value change less the money moved. [growth] is null with no value at one end.
final class Moves {
  const Moves({
    required this.from,
    required this.putIn,
    required this.takenOut,
    required this.growth,
    required this.valueRule,
    required this.moves,
    required this.count,
  });

  factory Moves.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final growth = json.stringOrNull('growth');
    return Moves(
      from: _date(json, 'from'),
      putIn: wireMoney(json.string('putIn'), currency, 'putIn'),
      takenOut: wireMoney(json.string('takenOut'), currency, 'takenOut'),
      growth: growth == null ? null : wireMoney(growth, currency, 'growth'),
      valueRule: ValueRule.parse(json.stringOrNull('valueRule')),
      moves: [for (final one in json.objects('moves')) Move.fromJson(one)],
      count: json.integer('count'),
    );
  }

  final CalendarDate from;
  final Money putIn;
  final Money takenOut;
  final Money? growth;
  final ValueRule valueRule;
  final List<Move> moves;
  final int count;
}

CalendarDate _date(JsonMap json, String key) {
  try {
    return CalendarDate.parse(json.string(key));
  } on FormatException {
    throw UnexpectedJson(key);
  }
}
