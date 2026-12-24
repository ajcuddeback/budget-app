import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// One cash back (#148, money-flow.md "Cash back"): its ledger row's date and amount, and where
/// the money went. Every figure is the server's.
final class CashBack {
  const CashBack({
    required this.id,
    required this.date,
    required this.amount,
    required this.accountName,
    required this.statementCredit,
    required this.recordedTransaction,
    required this.fromBank,
  });

  factory CashBack.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return CashBack(
      id: json.string('id'),
      date: _date(json, 'date'),
      amount: wireMoney(json.string('amount'), currency, 'amount'),
      accountName: json.string('accountName'),
      statementCredit: json.boolean('statementCredit'),
      recordedTransaction: json.boolean('recordedTransaction'),
      fromBank: json.boolean('fromBank'),
    );
  }

  final String id;
  final CalendarDate date;

  /// Positive, in the card's currency.
  final Money amount;
  final String accountName;

  /// A credit on the card itself; else a deposit into [accountName].
  final bool statementCredit;

  /// Whether it wrote its row, which undo deletes; else it used one already there.
  final bool recordedTransaction;

  /// Whether the row is the bank's (or a statement's): undo then leaves the row.
  final bool fromBank;
}

/// A card's **Cash back** section: this year and last, the reward rate, the estimate it gives, and
/// the recent cash back.
final class CashBackSummary {
  const CashBackSummary({
    required this.year,
    required this.thisYear,
    required this.lastYear,
    required this.rate,
    required this.purchasesThisMonth,
    required this.estimateThisMonth,
    required this.recent,
  });

  factory CashBackSummary.fromJson(JsonMap json) {
    final currency = json.string('currency');
    final estimate = json.stringOrNull('estimateThisMonth');
    return CashBackSummary(
      year: json.integer('year'),
      thisYear: wireMoney(json.string('thisYear'), currency, 'thisYear'),
      lastYear: wireMoney(json.string('lastYear'), currency, 'lastYear'),
      rate: json.stringOrNull('rate'),
      purchasesThisMonth: wireMoney(
        json.string('purchasesThisMonth'),
        currency,
        'purchasesThisMonth',
      ),
      estimateThisMonth: estimate == null
          ? null
          : wireMoney(estimate, currency, 'estimateThisMonth'),
      recent: [for (final one in json.objects('recent')) CashBack.fromJson(one)],
    );
  }

  /// This calendar year; [lastYear] is the one before.
  final int year;
  final Money thisYear;
  final Money lastYear;

  /// Percent, `"1.500"`, or null when none was given.
  final String? rate;
  final Money purchasesThisMonth;

  /// [rate] percent of [purchasesThisMonth]: an estimate that moves no money.
  final Money? estimateThisMonth;
  final List<CashBack> recent;
}

/// One card's line in the report.
final class CardCashBackTotal {
  const CardCashBackTotal({
    required this.accountId,
    required this.name,
    required this.thisYear,
    required this.lastYear,
  });

  factory CardCashBackTotal.fromJson(JsonMap json) {
    final currency = json.string('currency');
    return CardCashBackTotal(
      accountId: json.string('accountId'),
      name: json.string('name'),
      thisYear: wireMoney(json.string('thisYear'), currency, 'thisYear'),
      lastYear: wireMoney(json.string('lastYear'), currency, 'lastYear'),
    );
  }

  final String accountId;
  final String name;
  final Money thisYear;
  final Money lastYear;
}

/// Every card's cash back this year and last (Insights), and a total per currency.
final class CashBackReport {
  const CashBackReport({required this.year, required this.cards, required this.totals});

  factory CashBackReport.fromJson(JsonMap json) => CashBackReport(
    year: json.integer('year'),
    cards: [for (final one in json.objects('cards')) CardCashBackTotal.fromJson(one)],
    totals: [
      for (final one in json.objects('totals'))
        (
          thisYear: wireMoney(one.string('thisYear'), one.string('currency'), 'thisYear'),
          lastYear: wireMoney(one.string('lastYear'), one.string('currency'), 'lastYear'),
        ),
    ],
  );

  final int year;
  final List<CardCashBackTotal> cards;
  final List<({Money thisYear, Money lastYear})> totals;
}

CalendarDate _date(JsonMap json, String key) {
  try {
    return CalendarDate.parse(json.string(key));
  } on FormatException {
    throw UnexpectedJson(key);
  }
}

/// `GET /api/accounts/{id}/cash-back`. A server a release behind answers `404`, and the section
/// is then left out.
final class CashBackResource extends CachedResource<CashBackSummary> {
  CashBackResource(this.accountId);

  final String accountId;

  @override
  String get path => '/api/accounts/${Uri.encodeComponent(accountId)}/cash-back';

  @override
  CashBackSummary decode(JsonMap json) => CashBackSummary.fromJson(json);
}

final cashBackProvider = NotifierProvider.autoDispose
    .family<CashBackResource, Snapshot<CashBackSummary>, String>(CashBackResource.new);

/// `GET /api/reports/cash-back`, for Insights.
final class CashBackReportResource extends CachedResource<CashBackReport> {
  @override
  String get path => '/api/reports/cash-back';

  @override
  CashBackReport decode(JsonMap json) => CashBackReport.fromJson(json);
}

final cashBackReportProvider =
    NotifierProvider.autoDispose<CashBackReportResource, Snapshot<CashBackReport>>(
      CashBackReportResource.new,
    );

/// The cash back section's writes, each sent only when the last request reached the server.
/// **Nothing is queued**; after a success every screen re-reads. Each body is the web's.
final class CashBackWriter {
  CashBackWriter(this._ref);

  final Ref _ref;

  Future<void> _send(String method, String path, Object? body, {bool idempotent = false}) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write(method, path, body: body, idempotent: idempotent);
    _ref.read(dataRevisionProvider.notifier).bump();
  }

  static String _card(String id) => '/api/accounts/${Uri.encodeComponent(id)}';

  /// **Record cash back**: a statement credit, or with [depositAccountId] a deposit there. With
  /// [bankMatchToken] the bank's own row is used (rule 30); [bankRowsDeclined] says one was shown
  /// and a new one is recorded (rule 28a). Records money: sent with an Idempotency-Key.
  Future<void> record(
    String cardId, {
    required String amount,
    required CalendarDate date,
    String? depositAccountId,
    String? bankMatchToken,
    bool bankRowsDeclined = false,
  }) => _send('POST', '${_card(cardId)}/cash-back', {
    'amount': amount,
    'date': date.iso,
    'depositAccountId': ?depositAccountId,
    'bankMatchToken': ?bankMatchToken,
    if (bankMatchToken == null && bankRowsDeclined) 'bankRowsDeclined': true,
  }, idempotent: true);

  /// **Undo**: a row it recorded goes with it; the bank's row stays.
  Future<void> undo(String cardId, CashBack cashBack) =>
      _send('DELETE', '${_card(cardId)}/cash-back/${Uri.encodeComponent(cashBack.id)}', null);

  /// Sets the reward rate, or clears it with null. Moves no money.
  Future<void> rate(String cardId, String? rate) =>
      _send('PUT', '${_card(cardId)}/cash-back-rate', {'rate': rate});
}

final cashBackWriterProvider = Provider<CashBackWriter>(CashBackWriter.new);
