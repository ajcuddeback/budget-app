import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/money/money.dart';

/// One synced row, as a matched pair or a question shows it (ADR-0082). [amount] is signed.
final class BankPairRow {
  const BankPairRow({
    required this.transactionId,
    required this.accountName,
    required this.date,
    required this.amount,
  });

  factory BankPairRow.fromJson(JsonMap json) => BankPairRow(
    transactionId: json.string('transactionId'),
    accountName: json.string('accountName'),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
  );

  final String transactionId;
  final String accountName;
  final CalendarDate date;
  final Money amount;

  bool get leaving => amount.isNegative;

  /// The same amount without its sign, for a sentence that says which way it went.
  Money get size => leaving ? Money(-amount.amount, amount.currency) : amount;
}

/// A pair the matcher made on its own. [amount] is what arrived, positive.
final class BankPairNotice {
  const BankPairNotice({
    required this.id,
    required this.amount,
    required this.cardPayment,
    required this.from,
    required this.to,
  });

  factory BankPairNotice.fromJson(JsonMap json) => BankPairNotice(
    id: json.string('id'),
    amount: Money.fromWire(json.string('amount'), json.string('currency')),
    cardPayment: json.boolean('cardPayment'),
    from: BankPairRow.fromJson(json.object('from')),
    to: BankPairRow.fromJson(json.object('to')),
  );

  final String id;
  final Money amount;
  final bool cardPayment;
  final BankPairRow from;
  final BankPairRow to;
}

/// "Which account paid this?": the row and its candidates, closest date first.
final class BankPairQuestion {
  const BankPairQuestion({required this.row, required this.candidates, this.transfer = false});

  factory BankPairQuestion.fromJson(JsonMap json) => BankPairQuestion(
    row: BankPairRow.fromJson(json.object('row')),
    candidates: [for (final c in json.objects('candidates')) BankPairRow.fromJson(c)],
    transfer: json.stringOrNull('kind') == 'IS_TRANSFER',
  );

  final BankPairRow row;
  final List<BankPairRow> candidates;

  /// `kind: IS_TRANSFER` (2026-12-30): money that left a bank account with its one candidate in
  /// another, asked as "Is this a transfer to {account}?". Absent from an older server: false.
  final bool transfer;

  /// "Is this a transfer to {account}?", with one tap to pair it.
  bool get isTransfer => transfer && candidates.length == 1;
}

/// A card payment with nothing to match: [ask] once the wait is over.
final class BankPairWaiting {
  const BankPairWaiting({
    required this.row,
    required this.ask,
    this.askFrom,
    this.bankSide = false,
  });

  factory BankPairWaiting.fromJson(JsonMap json) => BankPairWaiting(
    row: BankPairRow.fromJson(json.object('row')),
    ask: json.string('state') == 'ASK',
    askFrom: switch (json.stringOrNull('askFrom')) {
      final String day => CalendarDate.parse(day),
      null => null,
    },
    bankSide: json.stringOrNull('side') == 'BANK',
  );

  final BankPairRow row;
  final bool ask;

  /// `side: BANK` (2026-12-30): a bank's row paying a linked card, waiting for the card's side. Never
  /// asked about. Absent from an older server: false, the card's side.
  final bool bankSide;

  /// The day it is asked about if nothing has matched it: the pairing window's end (ADR-0082).
  final CalendarDate? askFrom;
}

/// `GET /api/bank-pairs`.
final class BankPairOverview {
  const BankPairOverview({
    this.paired = const [],
    this.questions = const [],
    this.waiting = const [],
  });

  factory BankPairOverview.fromJson(JsonMap json) => BankPairOverview(
    paired: [for (final p in json.objects('paired')) BankPairNotice.fromJson(p)],
    questions: [for (final q in json.objects('questions')) BankPairQuestion.fromJson(q)],
    waiting: [for (final w in json.objects('waiting')) BankPairWaiting.fromJson(w)],
  );

  final List<BankPairNotice> paired;
  final List<BankPairQuestion> questions;
  final List<BankPairWaiting> waiting;

  List<BankPairWaiting> get asks => [
    for (final w in waiting)
      if (w.ask) w,
  ];

  /// The rows still waiting for the bank's side: a label in the ledger, never a question.
  Set<String> get waitingIds => {
    for (final w in waiting)
      if (!w.ask && !w.bankSide) w.row.transactionId,
  };

  /// A bank's rows paying a linked card, waiting for the card's side (2026-12-30): a label only.
  Set<String> get waitingForCardIds => {
    for (final w in waiting)
      if (!w.ask && w.bankSide) w.row.transactionId,
  };

  /// When each waiting row is asked about, for the detail sheet's line.
  Map<String, CalendarDate> get waitingAskFrom => {
    for (final w in waiting)
      if (!w.ask && !w.bankSide)
        if (w.askFrom case final CalendarDate day) w.row.transactionId: day,
  };

  /// What needs an answer here.
  int get needsYou => questions.length + asks.length;
}
