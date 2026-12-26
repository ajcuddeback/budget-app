import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/data/credit_usage.dart';
import 'package:budget_owl/features/accounts/domain/card_payment.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// One unpaid card item, oldest first, as `GET /api/accounts/{id}/card` lists it.
final class CardItem {
  const CardItem({
    required this.transactionId,
    required this.date,
    required this.payeeName,
    required this.note,
    required this.charge,
    required this.amount,
    required this.owed,
  });

  factory CardItem.fromJson(JsonMap json, String currency) => CardItem(
    transactionId: json.string('transactionId'),
    date: CalendarDate.parse(json.string('date')),
    payeeName: json.stringOrNull('payeeName'),
    note: json.stringOrNull('note'),
    charge: json.stringOrNull('charge'),
    amount: wireMoney(json.string('amount'), currency, 'amount'),
    owed: wireMoney(json.string('owed'), currency, 'owed'),
  );

  final String transactionId;
  final CalendarDate date;
  final String? payeeName;
  final String? note;

  /// `INTEREST`, `ANNUAL_FEE` or null.
  final String? charge;

  /// The transaction's own, negative.
  final Money amount;

  /// What is still owed on it, positive.
  final Money owed;

  /// Whether a payment has already paid part of it.
  bool get partPaid => owed.amount != -amount.amount;
}

/// A payment into the card. Deleting its transfer is the undo.
final class CardPayment {
  const CardPayment({
    required this.transferGroupId,
    required this.date,
    required this.amount,
    required this.fromAccountName,
    required this.itemsPaid,
    this.groupId,
    this.plannedExtra,
  });

  factory CardPayment.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return CardPayment(
      transferGroupId: json.string('transferGroupId'),
      date: CalendarDate.parse(json.string('date')),
      amount: wireMoney(json.string('amount'), currency, 'amount'),
      fromAccountName: json.stringOrNull('fromAccountName'),
      itemsPaid: json.integer('itemsPaid'),
      groupId: json.stringOrNull('groupId'),
      plannedExtra: PlannedExtraCount.fromJsonOrNull(json, 'plannedExtra'),
    );
  }

  final String transferGroupId;
  final CalendarDate date;
  final Money amount;
  final String? fromAccountName;
  final int itemsPaid;

  /// The lump sum this payment was part of (#66), or null for a payment of one card. Absent from
  /// a server a release behind, which has no lump sums.
  final String? groupId;

  /// What this payment counts toward the month's planned extra (#172), or null. Absent from a
  /// server a release behind.
  final PlannedExtraCount? plannedExtra;
}

/// A card's page (money-flow.md, "Card items"). Every figure is the server's.
final class CardPage {
  const CardPage({
    required this.accountId,
    required this.name,
    required this.lastFour,
    required this.archived,
    required this.currency,
    required this.owed,
    required this.creditLimit,
    required this.utilization,
    required this.statementDay,
    required this.dueDay,
    required this.apr,
    required this.unpaidTotal,
    required this.unpaidCount,
    required this.items,
    required this.payments,
    required this.debtId,
    this.paidThisMonth,
    this.paidLastMonth,
    this.minimumPayment,
    this.nextDueDate,
    this.usage,
    this.paysDebtId,
  });

  factory CardPage.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final limit = json.stringOrNull('creditLimit');
    return CardPage(
      accountId: json.string('accountId'),
      name: json.string('name'),
      lastFour: json.stringOrNull('lastFour'),
      archived: json.boolean('archived'),
      currency: currency,
      owed: wireMoney(json.string('owed'), currency, 'owed'),
      creditLimit: limit == null ? null : wireMoney(limit, currency, 'creditLimit'),
      utilization: json.stringOrNull('utilization'),
      statementDay: _day(json, 'statementDay'),
      dueDay: _day(json, 'dueDay'),
      apr: json.stringOrNull('apr'),
      unpaidTotal: wireMoney(json.string('unpaidTotal'), currency, 'unpaidTotal'),
      unpaidCount: json.integer('unpaidCount'),
      items: [for (final item in json.objects('items')) CardItem.fromJson(item, currency)],
      payments: [for (final payment in json.objects('payments')) CardPayment.fromJson(payment)],
      debtId: json.stringOrNull('debtId'),
      paidThisMonth: _moneyOrNull(json, 'paidThisMonth', currency),
      paidLastMonth: _moneyOrNull(json, 'paidLastMonth', currency),
      minimumPayment: _moneyOrNull(json, 'minimumPayment', currency),
      nextDueDate: _dateOrNull(json, 'nextDueDate'),
      usage: CreditUsage.fromJsonOrNull(json, 'usage'),
      paysDebtId: json.stringOrNull('paysDebtId'),
    );
  }

  final String accountId;
  final String name;
  final String? lastFour;
  final bool archived;
  final String currency;

  /// Positive while it owes; negative in credit.
  final Money owed;
  final Money? creditLimit;

  /// Owed ÷ limit as the server worked it out (`"0.0637"`), or null without a limit.
  final String? utilization;
  final int? statementDay;
  final int? dueDay;
  final String? apr;
  final Money unpaidTotal;
  final int unpaidCount;
  final List<CardItem> items;
  final List<CardPayment> payments;
  final String? debtId;

  /// What arrived in this and last calendar month, the minimum and the next due date (#66). All
  /// null from a server a release behind, where the figures are simply not drawn; the minimum and
  /// the date are also null when the card has none known.
  final Money? paidThisMonth;
  final Money? paidLastMonth;
  final Money? minimumPayment;
  final CalendarDate? nextDueDate;

  /// How much of the limit is used, with the available credit and the household's level (#64,
  /// #31), or null without a limit — and from a server a release behind, which sends none.
  final CreditUsage? usage;

  /// The debt a payment into this card pays down (#172): its ledger debt, else the tracked debt a
  /// payment is logged on; null for none, and from a server a release behind. Pay a card offers that
  /// debt's planned extra.
  final String? paysDebtId;
}

Money? _moneyOrNull(JsonMap json, String key, String currency) {
  final wire = json.stringOrNull(key);
  return wire == null ? null : wireMoney(wire, currency, key);
}

CalendarDate? _dateOrNull(JsonMap json, String key) {
  final wire = json.stringOrNull(key);
  if (wire == null) return null;
  try {
    return CalendarDate.parse(wire);
  } on FormatException {
    throw UnexpectedJson(key);
  }
}

int? _day(JsonMap json, String key) {
  final value = json[key];
  if (value == null) return null;
  if (value is int) return value;
  throw UnexpectedJson(key);
}

/// Which items [amount] pays in full, oldest first (Decision 3): each one it still covers is
/// ticked, and the first it cannot cover stops the run, because the server gives what is left
/// over to the oldest unticked item.
Set<String> ticksFor(List<CardItem> items, Decimal amount) {
  final ticked = <String>{};
  var used = Decimal.zero;
  for (final item in items) {
    final next = used + item.owed.amount;
    if (next > amount) break;
    ticked.add(item.transactionId);
    used = next;
  }
  return ticked;
}

/// Whole days from an item's date to [today], never negative.
int ageInDays(CalendarDate date, CalendarDate today) {
  final days = DateTime.utc(
    today.year,
    today.month,
    today.day,
  ).difference(DateTime.utc(date.year, date.month, date.day)).inDays;
  return days < 0 ? 0 : days;
}

/// `GET /api/accounts/{id}/card`.
final class CardResource extends CachedResource<CardPage> {
  CardResource(this.accountId);

  final String accountId;

  @override
  String get path => '/api/accounts/${Uri.encodeComponent(accountId)}/card';

  @override
  CardPage decode(JsonMap json) => CardPage.fromJson(json);
}

final cardProvider = NotifierProvider.autoDispose.family<CardResource, Snapshot<CardPage>, String>(
  CardResource.new,
);

/// The card page's writes, each sent only when the last request reached the server. **Nothing is
/// queued**; after a success every screen re-reads. Each body is the web's.
final class CardsWriter {
  CardsWriter(this._ref);

  final Ref _ref;

  Future<JsonMap?> _send(
    String method,
    String path,
    Object? body, {
    // Records money: sent with an Idempotency-Key, one per action (ADR-0063).
    bool idempotent = false,
  }) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final answer = await api.write(method, path, body: body, idempotent: idempotent);
    _ref.read(dataRevisionProvider.notifier).bump();
    return answer;
  }

  static String _card(String id) => '/api/accounts/${Uri.encodeComponent(id)}';

  /// **Pay from**: one transfer into the card, paying the ticked items. Returns what else the
  /// payment did (the debt plan, a bill), empty from a server a release behind.
  Future<CardPaymentEffects> pay(
    String cardId, {
    required String fromAccountId,
    required String amount,
    required CalendarDate date,
    required List<String> itemIds,
    List<String> bankMatchTokens = const [],
    bool bankRowsDeclined = false,
  }) async {
    final answer = await _send('POST', '${_card(cardId)}/card-payments', {
      'fromAccountId': fromAccountId,
      'amount': amount,
      'date': date.iso,
      'itemIds': itemIds,
      if (bankMatchTokens.isNotEmpty) 'bankMatchTokens': bankMatchTokens,
      if (bankRowsDeclined) 'bankRowsDeclined': true,
    }, idempotent: true);
    return answer == null ? const CardPaymentEffects() : CardPaymentEffects.fromJson(answer);
  }

  /// **Pay a card** (#66): one account's money into one to five cards, all or nothing. Nothing is
  /// ticked: each card's amount pays its unpaid items oldest first.
  Future<CardPaymentsResponse> payCards({
    required String fromAccountId,
    required CalendarDate date,
    required List<CardAmount> cards,
    List<String> bankMatchTokens = const [],
    bool bankRowsDeclined = false,
  }) async {
    final answer = await _send(
      'POST',
      '/api/card-payments',
      cardPaymentsBody(
        fromAccountId: fromAccountId,
        date: date.iso,
        cards: cards,
        bankMatchTokens: bankMatchTokens,
        bankRowsDeclined: bankRowsDeclined,
      ),
      idempotent: true,
    );
    if (answer == null) throw const AppError.unexpected();
    try {
      return CardPaymentsResponse.fromJson(answer);
    } on UnexpectedJson {
      // Recorded, but not in a shape this phone can tell the person about: say so plainly, and
      // every screen re-reads (the revision was bumped when the request was sent).
      throw const AppError.unexpected();
    }
  }

  /// **Stop counting this** (#172): the card payment no longer counts toward a planned extra. A
  /// planning figure; no money moves.
  Future<void> stopCountingExtra(String transferGroupId) => _send(
    'DELETE',
    '/api/card-payments/${Uri.encodeComponent(transferGroupId)}/count-extra',
    null,
  );

  /// **Log interest** (`INTEREST`) or **Log annual fee** (`ANNUAL_FEE`).
  Future<void> charge(
    String cardId, {
    required String kind,
    required String amount,
    required CalendarDate date,
  }) => _send('POST', '${_card(cardId)}/card-charges', {
    'kind': kind,
    'amount': amount,
    'date': date.iso,
  }, idempotent: true);

  /// **Add to debt plan**.
  Future<void> addToPlan(String cardId, {required String minimumPayment, required String apr}) =>
      _send('POST', '${_card(cardId)}/debt', {
        'minimumPayment': minimumPayment,
        'apr': apr,
      }, idempotent: true);

  /// **Undo**: deletes the payment's transfer; its items are unpaid again.
  Future<void> undo(CardPayment payment) =>
      _send('DELETE', '/api/transfers/${Uri.encodeComponent(payment.transferGroupId)}', null);
}

final cardsWriterProvider = Provider<CardsWriter>(CardsWriter.new);

/// Whether this server has no `POST /api/card-payments` (a `404` on it): one a release behind,
/// where **Pay a card** is hidden from Transactions and the card's own **Pay from** is the way.
///
/// Held for this sign-in only, and never persisted: upgrading the server needs nothing more than
/// signing in again. The sheet says what happened in words; this only stops offering it.
final class CardPaymentsUnsupported extends Notifier<bool> {
  @override
  bool build() {
    ref.watch(signedInProvider.select((session) => session?.user.id));
    return false;
  }

  void markUnsupported() => state = true;
}

final cardPaymentsUnsupportedProvider = NotifierProvider<CardPaymentsUnsupported, bool>(
  CardPaymentsUnsupported.new,
);
