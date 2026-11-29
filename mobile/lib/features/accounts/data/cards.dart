import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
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
  });

  factory CardPayment.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return CardPayment(
      transferGroupId: json.string('transferGroupId'),
      date: CalendarDate.parse(json.string('date')),
      amount: wireMoney(json.string('amount'), currency, 'amount'),
      fromAccountName: json.stringOrNull('fromAccountName'),
      itemsPaid: json.integer('itemsPaid'),
    );
  }

  final String transferGroupId;
  final CalendarDate date;
  final Money amount;
  final String? fromAccountName;
  final int itemsPaid;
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

  Future<void> _send(String method, String path, Object? body) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write(method, path, body: body);
    _ref.read(dataRevisionProvider.notifier).bump();
  }

  static String _card(String id) => '/api/accounts/${Uri.encodeComponent(id)}';

  /// **Pay from**: one transfer into the card, paying the ticked items.
  Future<void> pay(
    String cardId, {
    required String fromAccountId,
    required String amount,
    required CalendarDate date,
    required List<String> itemIds,
  }) => _send('POST', '${_card(cardId)}/card-payments', {
    'fromAccountId': fromAccountId,
    'amount': amount,
    'date': date.iso,
    'itemIds': itemIds,
  });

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
  });

  /// **Add to debt plan**.
  Future<void> addToPlan(String cardId, {required String minimumPayment, required String apr}) =>
      _send('POST', '${_card(cardId)}/debt', {'minimumPayment': minimumPayment, 'apr': apr});

  /// **Undo**: deletes the payment's transfer; its items are unpaid again.
  Future<void> undo(CardPayment payment) =>
      _send('DELETE', '/api/transfers/${Uri.encodeComponent(payment.transferGroupId)}', null);
}

final cardsWriterProvider = Provider<CardsWriter>(CardsWriter.new);
