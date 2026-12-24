import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// "Looks like a bill" (#98, bills-and-income.md): one payee's steady charges on one account with
/// no bill covering them. Worked out by the server from the household's own rows; nothing is
/// created until the person adds it. Amounts stay the strings the server sent (ADR-0006).
final class BillSuggestion {
  const BillSuggestion({
    required this.payeeId,
    required this.payeeName,
    required this.accountId,
    required this.amount,
    required this.amountVaries,
    required this.cadence,
    required this.occurrences,
    required this.nextDate,
    required this.schedule,
    this.accountName,
    this.tolerance,
    this.categoryId,
  });

  factory BillSuggestion.fromJson(JsonMap json) => BillSuggestion(
    payeeId: json.string('payeeId'),
    payeeName: json.string('payeeName'),
    accountId: json.string('accountId'),
    accountName: json.stringOrNull('accountName'),
    amount: json.string('amount'),
    amountVaries: json.boolean('amountVaries'),
    tolerance: json.stringOrNull('tolerance'),
    cadence: json.string('cadence'),
    occurrences: json.integer('occurrences'),
    nextDate: CalendarDate.parse(json.string('nextDate')),
    categoryId: json.stringOrNull('categoryId'),
    schedule: Schedule.fromJson(json.object('schedule')),
  );

  final String payeeId;

  /// From a bank file: any script, so it is drawn in its own direction.
  final String payeeName;
  final String accountId;
  final String? accountName;
  final String amount;
  final bool amountVaries;
  final String? tolerance;

  /// `WEEKLY`, `FORTNIGHTLY`, `MONTHLY` or `YEARLY`.
  final String cadence;
  final int occurrences;
  final CalendarDate nextDate;
  final String? categoryId;
  final Schedule schedule;
}

/// The web key that names a cadence, for `context.message`.
String cadenceKey(String cadence) => switch (cadence) {
  'WEEKLY' => 'bills.suggest.cadence.WEEKLY',
  'FORTNIGHTLY' => 'bills.suggest.cadence.FORTNIGHTLY',
  'YEARLY' => 'bills.suggest.cadence.YEARLY',
  _ => 'bills.suggest.cadence.MONTHLY',
};

/// `GET /api/bill-suggestions`, with the device's own date (ADR-0043). A server a release behind
/// answers 404, which reads as none.
final class BillSuggestionsResource extends CachedResource<List<BillSuggestion>> {
  @override
  String get path => '/api/bill-suggestions';

  @override
  Map<String, String> get query => {'today': CalendarDate.of(ref.read(clockProvider)()).iso};

  @override
  List<BillSuggestion> decode(JsonMap json) => [
    for (final suggestion in json.objects('content')) BillSuggestion.fromJson(suggestion),
  ];
}

final billSuggestionsProvider =
    NotifierProvider.autoDispose<BillSuggestionsResource, Snapshot<List<BillSuggestion>>>(
      BillSuggestionsResource.new,
    );

/// The three answers — `TransactionsWriter`'s pattern: sent only when the last request reached the
/// server, never queued, and followed by every screen re-reading.
final class BillSuggestionsWriter {
  BillSuggestionsWriter(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  Future<void> _write(String method, String path, [Object? body]) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    await _api.write(method, path, body: body);
    _ref.read(dataRevisionProvider.notifier).bump();
  }

  /// "Not a bill": that payee is not offered again.
  Future<void> dismiss(BillSuggestion suggestion) =>
      _write('POST', '/api/bill-suggestions/dismissals', {'payeeId': suggestion.payeeId});

  Future<void> undismiss(BillSuggestion suggestion) => _write(
    'DELETE',
    '/api/bill-suggestions/dismissals/${Uri.encodeComponent(suggestion.payeeId)}',
  );

  /// "Already have it", and the step after "Add it": this payee's charges on this account pay
  /// that bill.
  Future<void> link(BillSuggestion suggestion, String billId) => _write(
    'POST',
    '/api/bill-suggestions/links',
    {'payeeId': suggestion.payeeId, 'accountId': suggestion.accountId, 'billId': billId},
  );
}

final billSuggestionsWriterProvider = Provider<BillSuggestionsWriter>(BillSuggestionsWriter.new);
