import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:meta/meta.dart';

/// The two questions a preview asks per row, as the API sends them (file-import.md rule 13, #57
/// and #65, "As built (backend)"). **Every field a release-behind server does not send is
/// optional here**: such a preview parses to no question at all, and the phone behaves as before.

/// What the person answered for a likely match, as the API spells it.
enum SameOne {
  same('SAME'),
  newOne('NEW'),
  skip('SKIP');

  SameOne(this.wire);
  final String wire;
}

/// The recorded row a suspected line resembles (#57).
@immutable
final class LikelyMatch {
  const LikelyMatch({
    required this.transactionId,
    required this.date,
    required this.amount,
    required this.sameOffered,
    required this.adoptsDate,
    this.payeeName,
  });

  factory LikelyMatch.fromJson(JsonMap json, String currency) {
    final adoptable = json.objectOrNull('adoptable');
    final amount = json.string('amount');
    return LikelyMatch(
      transactionId: json.string('transactionId'),
      date: _date(json, 'date'),
      payeeName: json.stringOrNull('payeeName'),
      amount: _money(amount, currency, 'amount'),
      // Absent is "offered": the server refuses a SAME it will not take, and says so (a 400).
      sameOffered: json.booleanOr('sameOffered', fallback: true),
      adoptsDate: adoptable?.booleanOr('date', fallback: false) ?? false,
    );
  }

  final String transactionId;
  final CalendarDate date;
  final String? payeeName;
  final Money amount;

  /// False when the recorded row is a statement line of its own: only New one or Skip.
  final bool sameOffered;

  /// Whether Same one would take the statement's date (`adoptable.date`); false keeps the row's.
  final bool adoptsDate;
}

/// Another account's row a payment would be paired with.
@immutable
final class CardPairWith {
  const CardPairWith({required this.date, this.accountName});

  factory CardPairWith.fromJson(JsonMap json) =>
      CardPairWith(date: _date(json, 'date'), accountName: json.stringOrNull('accountName'));

  final CalendarDate date;
  final String? accountName;
}

/// One card a bank-side payment may be for.
@immutable
final class OfferedCard {
  const OfferedCard({required this.accountId, required this.name, this.lastFour, this.pairWith});

  factory OfferedCard.fromJson(JsonMap json) => OfferedCard(
    accountId: json.string('accountId'),
    name: json.string('name'),
    lastFour: json.stringOrNull('lastFour'),
    pairWith: json.objectOrNull('pairWith') == null
        ? null
        : CardPairWith.fromJson(json.object('pairWith')),
  );

  final String accountId;
  final String name;
  final String? lastFour;

  /// The card's own matching incoming row, when it has one.
  final CardPairWith? pairWith;
}

/// `bank`: an outgoing line in a non-card account. `card`: an incoming line on a card.
enum CardSide { bank, card }

@immutable
final class CardPaymentQuestion {
  const CardPaymentQuestion({
    required this.side,
    required this.cards,
    this.suggested,
    this.pairWith,
  });

  factory CardPaymentQuestion.fromJson(JsonMap json) => CardPaymentQuestion(
    side: switch (json.string('side')) {
      'BANK' => CardSide.bank,
      'CARD' => CardSide.card,
      _ => throw const UnexpectedJson('side is not a known value'),
    },
    suggested: json.stringOrNull('suggested'),
    cards: [
      if (json['cards'] != null)
        for (final card in json.objects('cards')) OfferedCard.fromJson(card),
    ],
    pairWith: json.objectOrNull('pairWith') == null
        ? null
        : CardPairWith.fromJson(json.object('pairWith')),
  );

  final CardSide side;

  /// The pre-selected card's account id, or null.
  final String? suggested;
  final List<OfferedCard> cards;

  /// On a card's own statement: the other account's outgoing row.
  final CardPairWith? pairWith;

  OfferedCard? cardById(String accountId) {
    for (final card in cards) {
      if (card.accountId == accountId) return card;
    }
    return null;
  }
}

/// A row asked a card question; new rows included.
@immutable
final class CardPaymentRow {
  const CardPaymentRow({
    required this.row,
    required this.date,
    required this.amount,
    required this.cardPayment,
    this.payeeName,
  });

  factory CardPaymentRow.fromJson(JsonMap json, String currency) => CardPaymentRow(
    row: json.integer('row'),
    date: _date(json, 'date'),
    amount: _money(json.string('amount'), currency, 'amount'),
    payeeName: json.stringOrNull('payeeName'),
    cardPayment: CardPaymentQuestion.fromJson(json.object('cardPayment')),
  );

  final int row;
  final CalendarDate date;

  /// Signed, as the statement has it; the question shows its magnitude.
  final Money amount;
  final String? payeeName;
  final CardPaymentQuestion cardPayment;
}

/// A card payment rule: the payee text an import has learned to suggest this card for (#65).
@immutable
final class ImportCardRule {
  const ImportCardRule({required this.id, required this.pattern, required this.createdAt});

  factory ImportCardRule.fromJson(JsonMap json) => ImportCardRule(
    id: json.string('id'),
    pattern: json.string('pattern'),
    createdAt:
        DateTime.tryParse(json.string('createdAt')) ??
        (throw const UnexpectedJson('createdAt is not a moment')),
  );

  final String id;

  /// Text from somebody's bank statement: shown as its own text, never inside a sentence.
  final String pattern;
  final DateTime createdAt;
}

CalendarDate _date(JsonMap json, String key) {
  try {
    return CalendarDate.parse(json.string(key));
  } on FormatException {
    throw UnexpectedJson('$key is not a date');
  }
}

Money _money(String wire, String currency, String key) {
  try {
    return Money.fromWire(wire, currency);
  } on FormatException {
    throw UnexpectedJson('$key is not an amount');
  }
}
