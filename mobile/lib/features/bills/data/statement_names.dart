import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// A bill's statement names and what they marked or ask (#163, ADR-0083,
/// docs/features/bills-and-income.md, "How it shows on your statement"). The household is the
/// caller's; every id is a lookup key.
enum MatchKind {
  contains('CONTAINS'),
  startsWith('STARTS_WITH'),
  exact('EXACT');

  MatchKind(this.wire);

  final String wire;

  static MatchKind parse(String wire) => tryParse(wire) ?? MatchKind.contains;

  /// Null for a kind this app does not know (a server a release ahead).
  static MatchKind? tryParse(String wire) {
    for (final kind in values) {
      if (kind.wire == wire) return kind;
    }
    return null;
  }
}

/// One name, as the form edits it and the server keeps it.
final class StatementNameDraft {
  const StatementNameDraft({
    required this.matchText,
    this.matchKind = MatchKind.contains,
    this.accountId,
    this.unknownKind,
  });

  factory StatementNameDraft.fromJson(JsonMap json) {
    final wire = json.string('matchKind');
    final kind = MatchKind.tryParse(wire);
    return StatementNameDraft(
      matchText: json.string('matchText'),
      matchKind: kind ?? MatchKind.contains,
      accountId: json.stringOrNull('accountId'),
      unknownKind: kind == null ? wire : null,
    );
  }

  final String matchText;
  final MatchKind matchKind;
  final String? accountId;

  /// The server's kind when this app does not know it, so a save never quietly turns it into
  /// *contains*: the bill form refuses to send it until the person chooses a kind.
  final String? unknownKind;

  StatementNameDraft copyWith({
    String? matchText,
    MatchKind? matchKind,
    String? Function()? accountId,
  }) => StatementNameDraft(
    matchText: matchText ?? this.matchText,
    matchKind: matchKind ?? this.matchKind,
    accountId: accountId == null ? this.accountId : accountId(),
    // Choosing a kind settles it; anything else keeps the kind unknown.
    unknownKind: matchKind == null ? unknownKind : null,
  );

  Map<String, Object?> toJson() => {
    'matchText': matchText.trim(),
    'matchKind': matchKind.wire,
    if (accountId != null) 'accountId': accountId,
  };

  String get _key => '${matchKind.wire}|${matchText.trim().toLowerCase()}|${accountId ?? ''}';
}

/// Whether two lists say the same thing, ignoring case, surrounding spaces and order.
bool sameNames(List<StatementNameDraft> a, List<StatementNameDraft> b) {
  final left = [for (final one in a) one._key]..sort();
  final right = [for (final one in b) one._key]..sort();
  if (left.length != right.length) return false;
  for (var i = 0; i < left.length; i++) {
    if (left[i] != right[i]) return false;
  }
  return true;
}

enum AskReason { outOfRange, twoDates, noDate, severalBills }

AskReason _reason(String wire) => switch (wire) {
  'OUT_OF_RANGE' => AskReason.outOfRange,
  'TWO_DATES' => AskReason.twoDates,
  'SEVERAL_BILLS' => AskReason.severalBills,
  _ => AskReason.noDate,
};

/// A bill a question offers: the date Mark paid links to (or none), and its range.
final class AskChoice {
  const AskChoice({
    required this.billId,
    required this.billName,
    required this.dueDate,
    required this.low,
    required this.high,
  });

  factory AskChoice.fromJson(JsonMap json, String currency) => AskChoice(
    billId: json.string('billId'),
    billName: json.string('billName'),
    dueDate: switch (json.stringOrNull('dueDate')) {
      final date? => CalendarDate.parse(date),
      null => null,
    },
    low: Money.fromWire(json.string('low'), currency),
    high: Money.fromWire(json.string('high'), currency),
  );

  final String billId;
  final String billName;
  final CalendarDate? dueDate;
  final Money low;
  final Money high;
}

/// "Count the extra {amount} toward {month}'s planned extra?" (#170): a debt's bill paid above its
/// range in a month with a planned extra left for that debt. Absent from an older server.
final class AskCountExtra {
  const AskCountExtra({
    required this.plannedExtraId,
    required this.month,
    required this.amount,
    required this.debtName,
  });

  factory AskCountExtra.fromJson(JsonMap json, String currency) => AskCountExtra(
    plannedExtraId: json.string('plannedExtraId'),
    month: json.string('month'),
    amount: Money.fromWire(json.string('amount'), currency),
    debtName: json.string('debtName'),
  );

  final String plannedExtraId;

  /// `YYYY-MM`.
  final String month;

  /// What of the payment would count toward the planned extra.
  final Money amount;
  final String debtName;
}

final class BillAsk {
  const BillAsk({
    required this.id,
    required this.reason,
    required this.date,
    required this.amount,
    required this.payeeName,
    required this.choices,
    this.countExtra,
    this.transactionId,
  });

  factory BillAsk.fromJson(JsonMap json, String currency) => BillAsk(
    id: json.string('id'),
    reason: _reason(json.string('reason')),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), currency),
    payeeName: json.string('payeeName'),
    choices: [for (final c in json.objects('choices')) AskChoice.fromJson(c, currency)],
    transactionId: json.stringOrNull('transactionId'),
    countExtra: switch (json.objectOrNull('countExtra')) {
      final JsonMap offer => AskCountExtra.fromJson(offer, currency),
      null => null,
    },
  );

  final String id;
  final AskReason reason;
  final CalendarDate date;
  final Money amount;
  final String payeeName;
  final List<AskChoice> choices;

  /// The row asked about, for its chip on Transactions.
  final String? transactionId;

  /// The offer to count the extra toward a planned extra, or null for the usual question.
  final AskCountExtra? countExtra;
}

final class BillMark {
  const BillMark({
    required this.id,
    required this.billName,
    required this.date,
    required this.amount,
    required this.accountName,
    this.transactionId,
  });

  factory BillMark.fromJson(JsonMap json, String currency) => BillMark(
    id: json.string('id'),
    transactionId: json.stringOrNull('transactionId'),
    billName: json.string('billName'),
    date: CalendarDate.parse(json.string('date')),
    amount: Money.fromWire(json.string('amount'), currency),
    accountName: json.string('accountName'),
  );

  final String id;
  final String billName;
  final CalendarDate date;
  final Money amount;
  final String accountName;

  /// The row a statement name marked: "Matched by Budget Owl" on Transactions.
  final String? transactionId;
}

/// A card payment Needs you asks about (#172): "Count the extra {amount} toward {month}'s planned
/// extra?". It landed some other way than Pay a card (the bank's pairing, an answered pair, an
/// import, Pay from), and the card's debt has a planned extra open that month.
final class CardExtraAsk {
  const CardExtraAsk({
    required this.transferGroupId,
    required this.cardName,
    required this.fromAccountName,
    required this.date,
    required this.amount,
    required this.countExtra,
    required this.offeredWire,
  });

  factory CardExtraAsk.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final offer = json.object('countExtra');
    return CardExtraAsk(
      transferGroupId: json.string('transferGroupId'),
      cardName: json.string('cardName'),
      fromAccountName: json.string('fromAccountName'),
      date: CalendarDate.parse(json.string('date')),
      amount: Money.fromWire(json.string('amount'), currency),
      countExtra: AskCountExtra.fromJson(offer, currency),
      offeredWire: offer.string('amount'),
    );
  }

  final String transferGroupId;
  final String cardName;
  final String fromAccountName;
  final CalendarDate date;

  /// What arrived on the card.
  final Money amount;
  final AskCountExtra countExtra;

  /// The offered amount as the server wrote it, sent back unchanged with the answer.
  final String offeredWire;
}

/// "Was this a payment to {card}?" (#176, G11): a bank row that reads as a card payment, for a card
/// kept by hand, which no card's own row pairs with. Yes records it through Pay a card with that
/// row as the money that left; No stops asking.
final class CardPaymentAsk {
  const CardPaymentAsk({
    required this.transactionId,
    required this.date,
    required this.amount,
    required this.payeeName,
    required this.accountName,
    required this.cards,
  });

  factory CardPaymentAsk.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return CardPaymentAsk(
      transactionId: json.string('transactionId'),
      date: CalendarDate.parse(json.string('date')),
      amount: Money.fromWire(json.string('amount'), currency),
      payeeName: json.string('payeeName'),
      accountName: json.string('accountName'),
      cards: [
        for (final card in json.objects('cards'))
          (id: card.string('cardId'), name: card.string('cardName')),
      ],
    );
  }

  final String transactionId;
  final CalendarDate date;

  /// What left the account.
  final Money amount;
  final String payeeName;
  final String accountName;

  /// The cards kept by hand it may have paid.
  final List<({String id, String name})> cards;
}

/// "Was your {amount} payment on {date} the {due} payment for {debt}?" (#176): the bank's row marked
/// the date paid, and a payment logged by hand early may be that one, so nothing was paid down
/// twice. Yes says it was; No logs the bank's payment on the debt too.
final class ClaimAsk {
  const ClaimAsk({
    required this.occurrenceId,
    required this.billName,
    required this.dueDate,
    required this.debtName,
    required this.paymentId,
    required this.paymentAmount,
    required this.paymentDate,
    required this.rowAmount,
    required this.rowDate,
    this.debtId,
  });

  factory ClaimAsk.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return ClaimAsk(
      occurrenceId: json.string('occurrenceId'),
      billName: json.string('billName'),
      dueDate: CalendarDate.parse(json.string('dueDate')),
      debtName: json.string('debtName'),
      debtId: json.stringOrNull('debtId'),
      paymentId: json.string('paymentId'),
      paymentAmount: Money.fromWire(json.string('paymentAmount'), currency),
      paymentDate: CalendarDate.parse(json.string('paymentDate')),
      rowAmount: Money.fromWire(json.string('rowAmount'), currency),
      rowDate: CalendarDate.parse(json.string('rowDate')),
    );
  }

  final String occurrenceId;
  final String billName;
  final CalendarDate dueDate;
  final String debtName;

  /// The debt the payment is on, for Undo's route; the server has always sent it.
  final String? debtId;
  final String paymentId;
  final Money paymentAmount;
  final CalendarDate paymentDate;
  final Money rowAmount;
  final CalendarDate rowDate;
}

/// "Your bank paid {bill} {amount} on {date}. Record it on {debt}?" (#176, the review of 993b8a2f):
/// the bank's row paid the bill while a payment logged by hand held the debt's pay-down back, and
/// nothing claims the date now. Yes records the bank's payment on the debt; No leaves it.
final class HeldAsk {
  const HeldAsk({
    required this.occurrenceId,
    required this.billName,
    required this.dueDate,
    required this.debtName,
    required this.rowAmount,
    required this.rowDate,
    this.debtId,
  });

  factory HeldAsk.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return HeldAsk(
      occurrenceId: json.string('occurrenceId'),
      billName: json.string('billName'),
      dueDate: CalendarDate.parse(json.string('dueDate')),
      debtName: json.string('debtName'),
      debtId: json.stringOrNull('debtId'),
      rowAmount: Money.fromWire(json.string('rowAmount'), currency),
      rowDate: CalendarDate.parse(json.string('rowDate')),
    );
  }

  final String occurrenceId;
  final String billName;
  final CalendarDate dueDate;
  final String debtName;

  /// The debt the payment goes on, for Undo's route; the server has always sent it.
  final String? debtId;
  final Money rowAmount;
  final CalendarDate rowDate;
}

final class BillMatchInbox {
  const BillMatchInbox({
    required this.marked,
    required this.asks,
    required this.asksTotal,
    this.cardExtras = const [],
    this.cardPaymentAsks = const [],
    this.claimAsks = const [],
    this.heldAsks = const [],
  });

  factory BillMatchInbox.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return BillMatchInbox(
      marked: [for (final m in json.objects('marked')) BillMark.fromJson(m, currency)],
      asks: [for (final a in json.objects('asks')) BillAsk.fromJson(a, currency)],
      asksTotal: json.integer('asksTotal'),
      // Absent from a server a release behind (#172).
      cardExtras: [for (final c in json.objectsOrEmpty('cardExtras')) CardExtraAsk.fromJson(c)],
      // Absent from a server a release behind (#176).
      cardPaymentAsks: [
        for (final c in json.objectsOrEmpty('cardPaymentAsks')) CardPaymentAsk.fromJson(c),
      ],
      claimAsks: [for (final c in json.objectsOrEmpty('claimAsks')) ClaimAsk.fromJson(c)],
      // Absent from a server a release behind (#176, the review of 993b8a2f).
      heldAsks: [for (final h in json.objectsOrEmpty('heldAsks')) HeldAsk.fromJson(h)],
    );
  }

  static const BillMatchInbox empty = BillMatchInbox(marked: [], asks: [], asksTotal: 0);

  final List<BillMark> marked;
  final List<BillAsk> asks;
  final int asksTotal;

  /// The card payments asked about (#172), in the same Needs you.
  final List<CardExtraAsk> cardExtras;

  /// "Was this a payment to {card}?" (#176), in the same Needs you.
  final List<CardPaymentAsk> cardPaymentAsks;

  /// "Was your payment on the 3rd the 19th's?" (#176), in the same Needs you.
  final List<ClaimAsk> claimAsks;

  /// "Your bank paid … Record it on {debt}?" (#176), in the same Needs you.
  final List<HeldAsk> heldAsks;

  /// Every question waiting: the bills' and the card payments'.
  int get waiting =>
      asksTotal + cardExtras.length + cardPaymentAsks.length + claimAsks.length + heldAsks.length;
}

/// `GET /api/bill-matches`. A server a release behind answers 404, which reads as nothing.
final class BillMatchesResource extends CachedResource<BillMatchInbox> {
  @override
  String get path => '/api/bill-matches';

  @override
  BillMatchInbox decode(JsonMap json) => BillMatchInbox.fromJson(json);
}

final billMatchesProvider =
    NotifierProvider.autoDispose<BillMatchesResource, Snapshot<BillMatchInbox>>(
      BillMatchesResource.new,
    );

/// `GET /api/bills/{id}/statement-names`: the bill form reads it once per edit.
final class StatementNamesResource extends CachedResource<List<StatementNameDraft>> {
  StatementNamesResource(this.billId);

  final String billId;

  @override
  String get path => '/api/bills/${Uri.encodeComponent(billId)}/statement-names';

  @override
  List<StatementNameDraft> decode(JsonMap json) => [
    for (final name in json.objects('names')) StatementNameDraft.fromJson(name),
  ];
}

final statementNamesProvider = NotifierProvider.autoDispose
    .family<StatementNamesResource, Snapshot<List<StatementNameDraft>>, String>(
      StatementNamesResource.new,
    );

/// What the preview shows: the first row it matches, and how many in all.
final class StatementPreview {
  const StatementPreview({required this.matched, this.payeeName, this.amount, this.date});

  final int matched;
  final String? payeeName;
  final Money? amount;
  final CalendarDate? date;
}

/// Every write — `TransactionsWriter`'s pattern: sent only when the last request reached the
/// server, never queued, and followed by every screen re-reading.
final class StatementNamesWriter {
  StatementNamesWriter(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  /// [idempotent] for a write that records money (ADR-0063): a retry after a dropped connection
  /// sends the same key, so the server records it once.
  Future<JsonMap?> _write(
    String method,
    String path, [
    Object? body,
    bool idempotent = false,
  ]) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    try {
      return await _api.write(method, path, body: body, idempotent: idempotent);
    } finally {
      if (_ref.mounted) _ref.read(dataRevisionProvider.notifier).bump();
    }
  }

  Future<void> replace(String billId, List<StatementNameDraft> names) =>
      _write('PUT', '/api/bills/${Uri.encodeComponent(billId)}/statement-names', {
        'names': [for (final name in names) name.toJson()],
      });

  /// The Rules screen's edit or delete of one name (#196, rules.md rule 6): through that name's
  /// own route, so the bill's other names are never read back or resent, and one added meanwhile
  /// is kept. [draft] null removes it. False when that name is no longer on the bill (`404`).
  Future<bool> rewriteOne(String billId, String nameId, StatementNameDraft? draft) async {
    final path =
        '/api/bills/${Uri.encodeComponent(billId)}/statement-names/${Uri.encodeComponent(nameId)}';
    try {
      if (draft == null) {
        await _write('DELETE', path);
      } else {
        await _write('PATCH', path, draft.toJson());
      }
      return true;
    } on AppError catch (error) {
      if (error.status == 404) return false;
      rethrow;
    }
  }

  /// "Match to a bill" on a row: saves the payee, exactly, and decides that row. Returns `MARKED`,
  /// `ASKED` or `NONE`.
  Future<String> add(String billId, String payee, String transactionId) async {
    final json = await _write('POST', '/api/bills/${Uri.encodeComponent(billId)}/statement-names', {
      'matchText': payee,
      'matchKind': 'EXACT',
      'transactionId': transactionId,
    });
    return json?.stringOrNull('decided') ?? 'NONE';
  }

  Future<void> undo(String id) =>
      _write('POST', '/api/bill-matches/${Uri.encodeComponent(id)}/undo');

  /// Mark paid with [choice]. [countExtra] answers "Count the extra?" (#170) and is sent only
  /// then: either answer also records the debt payment; true counts the extra too.
  Future<void> markPaid(String id, AskChoice choice, {bool? countExtra}) => _write(
    'POST',
    '/api/bill-matches/${Uri.encodeComponent(id)}/mark-paid',
    {'billId': choice.billId, 'dueDate': choice.dueDate!.iso, 'countExtra': ?countExtra},
  );

  /// Answers a card payment's question (#172): Yes counts the extra toward the planned extra, No
  /// stops asking. Sends what the question offered; a `409` means it has changed since.
  Future<void> countCardExtra(CardExtraAsk ask, {required bool count}) => _write(
    'POST',
    '/api/card-payments/${Uri.encodeComponent(ask.transferGroupId)}/count-extra',
    {'count': count, 'plannedExtraId': ask.countExtra.plannedExtraId, 'amount': ask.offeredWire},
  );

  /// Yes to "Was this a payment to {card}?": the row is recorded as Pay a card records a payment
  /// to [cardId], with the row as the money that left (#176, G11). Returns the card payment's
  /// transfer, for its Undo ([undoCardPayment]); null when the answer names none.
  Future<String?> payCardFromRow(CardPaymentAsk ask, String cardId) async {
    final paid = await _write(
      'POST',
      '/api/card-payments/from-row/${Uri.encodeComponent(ask.transactionId)}',
      {'cardId': cardId},
      true,
    );
    return paid?.objectsOrEmpty('payments').firstOrNull?.stringOrNull('transferGroupId');
  }

  /// Undo of Yes to a card: Pay a card's own undo, deleting the transfer. The bank's row stays.
  Future<void> undoCardPayment(String transferGroupId) =>
      _write('DELETE', '/api/transfers/${Uri.encodeComponent(transferGroupId)}');

  /// Undo of "Yes, that was it": the payment no longer says which bill date it pays.
  Future<void> unclaim(String debtId, String paymentId) => _write(
    'DELETE',
    '/api/debts/${Uri.encodeComponent(debtId)}/payments/${Uri.encodeComponent(paymentId)}/claim',
  );

  /// No: the row is not a card payment, and is not asked about again.
  Future<void> notACardPayment(CardPaymentAsk ask) => _write(
    'POST',
    '/api/card-payments/from-row/${Uri.encodeComponent(ask.transactionId)}/not-a-card-payment',
    <String, Object?>{},
  );

  /// "Yes, that was it" ([same] true) or "No, this is another one".
  Future<void> answerClaim(ClaimAsk ask, {required bool same}) => same
      ? _write('POST', '/api/bill-matches/claims/${Uri.encodeComponent(ask.occurrenceId)}/yes', {
          'paymentId': ask.paymentId,
        })
      : _write(
          'POST',
          '/api/bill-matches/claims/${Uri.encodeComponent(ask.occurrenceId)}/no',
          <String, Object?>{},
          true,
        );

  /// "Yes, record it" ([record] true) or "No, leave the debt as is". Yes logs a debt payment, so
  /// it is keyed and a retry records it once (ADR-0063); its undo is that payment's delete.
  ///
  /// Returns the payment Yes logged, for its Undo ([deleteHeldPayment]); null for No, or when the
  /// answer names none.
  Future<String?> answerHeld(HeldAsk ask, {required bool record}) async {
    if (!record) {
      await _write(
        'POST',
        '/api/bill-matches/held/${Uri.encodeComponent(ask.occurrenceId)}/leave',
        <String, Object?>{},
      );
      return null;
    }
    final logged = await _write(
      'POST',
      '/api/bill-matches/held/${Uri.encodeComponent(ask.occurrenceId)}/record',
      <String, Object?>{},
      true,
    );
    return logged?.stringOrNull('paymentId');
  }

  /// Undo of "Yes, record it": the payment it logged is deleted. The date is not asked again.
  Future<void> deleteHeldPayment(String debtId, String paymentId) => _write(
    'DELETE',
    '/api/debts/${Uri.encodeComponent(debtId)}/payments/${Uri.encodeComponent(paymentId)}',
  );

  Future<void> notThisBill(String id) =>
      _write('POST', '/api/bill-matches/${Uri.encodeComponent(id)}/not-this-bill');

  Future<void> reviewed(List<String> ids) =>
      _write('POST', '/api/bill-matches/reviewed', {'ids': ids});

  /// Up to five recent rows the name matches. Writes nothing; a failure reads as no preview.
  Future<StatementPreview?> preview(StatementNameDraft draft, String currency) async {
    try {
      // A POST that writes nothing, so the text being typed never lands in a URL. Not [_write]:
      // nothing changed, so no screen is asked to read again.
      if (!_ref.read(reachabilityProvider).canWrite) return null;
      final json = await _api.write('POST', '/api/statement-names/preview', body: draft.toJson());
      if (json == null) return null;
      final rows = json.objects('rows');
      final first = rows.isEmpty ? null : rows.first;
      return StatementPreview(
        matched: json.integer('matched'),
        payeeName: first?.string('payeeName'),
        amount: first == null ? null : Money.fromWire(first.string('amount'), currency),
        date: first == null ? null : CalendarDate.parse(first.string('date')),
      );
    } on Object {
      return null;
    }
  }
}

final statementNamesWriterProvider = Provider<StatementNamesWriter>(StatementNamesWriter.new);
