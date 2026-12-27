import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/bank/domain/bank.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The server answers a claim, a sync and a first sync after asking the bank, which it allows 30 s
/// for (control C9), so these calls wait longer than the app's usual 20 s. None is retried.
const Duration bankCallTimeout = Duration(seconds: 60);
const Duration bankLinksTimeout = Duration(seconds: 90);

/// `GET /api/bank-connections/status`. A server older than bank connections answers `404`: no data,
/// and nothing on any screen offers the feature.
final class BankStatusResource extends CachedResource<BankStatus> {
  @override
  String get path => '/api/bank-connections/status';

  @override
  BankStatus decode(JsonMap json) => BankStatus.fromJson(json);
}

final bankStatusProvider = NotifierProvider.autoDispose<BankStatusResource, Snapshot<BankStatus>>(
  BankStatusResource.new,
);

final class BankConnectionsResource extends CachedResource<List<BankConnection>> {
  @override
  String get path => '/api/bank-connections';

  @override
  Map<String, String> get query => const {'page': '0', 'size': '50'};

  @override
  List<BankConnection> decode(JsonMap json) => [
    for (final c in json.objects('content')) BankConnection.fromJson(c),
  ];
}

final bankConnectionsProvider =
    NotifierProvider.autoDispose<BankConnectionsResource, Snapshot<List<BankConnection>>>(
      BankConnectionsResource.new,
    );

/// The open "Same one?" questions, oldest first.
final class BankQuestions {
  const BankQuestions(this.content, {required this.totalElements});

  final List<BankQuestion> content;
  final int totalElements;
}

final class BankQuestionsResource extends CachedResource<BankQuestions> {
  @override
  String get path => '/api/bank-matches';

  @override
  Map<String, String> get query => const {'page': '0', 'size': '50'};

  @override
  BankQuestions decode(JsonMap json) => BankQuestions([
    for (final q in json.objects('content')) BankQuestion.fromJson(q),
  ], totalElements: json.integer('totalElements'));
}

final bankQuestionsProvider =
    NotifierProvider.autoDispose<BankQuestionsResource, Snapshot<BankQuestions>>(
      BankQuestionsResource.new,
    );

/// `GET /api/accounts/{id}/bank-gap` (rule 32b): why a linked account differs from the bank. Read
/// when the balance-gap line is opened. Any member, a viewer included.
final class BankGapResource extends CachedResource<BankGap> {
  BankGapResource(this.accountId);

  final String accountId;

  @override
  String get path => '/api/accounts/${Uri.encodeComponent(accountId)}/bank-gap';

  @override
  BankGap decode(JsonMap json) => BankGap.fromJson(json);
}

final bankGapProvider = NotifierProvider.autoDispose
    .family<BankGapResource, Snapshot<BankGap>, String>(BankGapResource.new);

/// `GET /api/bank-pending?accountId=` (rule 18d): the charges the bank still holds as pending for one
/// account, newest first. Read only when the account says it has some. Any member.
final class BankPendingResource extends CachedResource<PendingAtBank> {
  BankPendingResource(this.accountId);

  final String accountId;

  @override
  String get path => '/api/bank-pending';

  @override
  Map<String, String> get query => {'accountId': accountId};

  @override
  PendingAtBank decode(JsonMap json) => PendingAtBank.fromJson(json);
}

final bankPendingProvider = NotifierProvider.autoDispose
    .family<BankPendingResource, Snapshot<PendingAtBank>, String>(BankPendingResource.new);

/// Every bank write. Sent only when the server was last reached, **never queued and never retried**.
///
/// The setup token is an argument and nothing else: it is in no provider, field, cache or
/// idempotency key (a claim is not `idempotent`, so its body is not remembered), and no error
/// carries it ([AppError] keeps a code, never a body).
final class BankWriter {
  BankWriter(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  /// [changes] false for the account list, which writes nothing a screen shows.
  Future<JsonMap?> _write(
    String method,
    String path, {
    Object? body,
    bool idempotent = false,
    bool changes = true,
    Duration? timeout,
  }) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    try {
      return await _api.write(
        method,
        path,
        body: body,
        idempotent: idempotent,
        receiveTimeout: timeout,
      );
    } finally {
      // Also after a failure: a claim or a sync that failed can still have changed what the
      // server holds (a state, a lapsed answer), so every screen asks again.
      if (changes && _ref.mounted) _ref.read(dataRevisionProvider.notifier).bump();
    }
  }

  static const String _root = '/api/bank-connections';

  static String _one(String id) => '$_root/${Uri.encodeComponent(id)}';

  static String _link(String id) => '/api/bank-account-links/${Uri.encodeComponent(id)}';

  static T _read<T>(JsonMap? json, T Function(JsonMap) decode) {
    if (json == null) throw const AppError.unexpected();
    try {
      return decode(json);
    } on Object {
      throw const AppError.unexpected();
    }
  }

  /// The synced rows that could be each leg, in the legs' order (rule 30). Writes nothing.
  Future<List<List<BankCandidate>>> candidates(List<BankLeg> legs) async {
    final json = await _write(
      'POST',
      '/api/bank-candidates',
      body: {
        'legs': [for (final leg in legs) leg.toJson()],
      },
      changes: false,
    );
    return _read<List<List<BankCandidate>>>(
      json,
      (json) => [
        for (final leg in json.objects('legs'))
          [for (final row in leg.objects('candidates')) BankCandidate.fromJson(row)],
      ],
    );
  }

  Future<void> acknowledge(int textVersion) async =>
      await _write('POST', '$_root/acknowledgement', body: {'textVersion': textVersion});

  /// Claims [setupToken]. Returns the new connection, which links nothing yet.
  Future<BankConnection> connect(String setupToken) async {
    final json = await _write(
      'POST',
      _root,
      body: {'setupToken': setupToken},
      timeout: bankCallTimeout,
    );
    return _read<BankConnection>(json, BankConnection.fromJson);
  }

  Future<BankConnection> reconnect(String id, String setupToken) async {
    final json = await _write(
      'PUT',
      '${_one(id)}/credential',
      body: {'setupToken': setupToken},
      timeout: bankCallTimeout,
    );
    return _read<BankConnection>(json, BankConnection.fromJson);
  }

  /// The bank's accounts. A list SimpleFIN gave in the last 15 minutes comes back for free;
  /// [refresh] asks SimpleFIN anyway, which spends one of the day's requests (rule 15c).
  Future<ProviderList> providerAccounts(String id, {bool refresh = false}) async {
    final json = await _write(
      'POST',
      '${_one(id)}/provider-accounts${refresh ? '?refresh=true' : ''}',
      changes: false,
      timeout: bankCallTimeout,
    );
    return _read<ProviderList>(json, ProviderList.fromJson);
  }

  /// Saves the choices; the first sync runs inside this request.
  Future<SavedLinks> saveLinks(String id, List<LinkChoice> choices) async {
    final json = await _write(
      'PUT',
      '${_one(id)}/links',
      body: {
        'links': [for (final c in choices) c.toJson()],
      },
      timeout: bankLinksTimeout,
    );
    return _read<SavedLinks>(json, SavedLinks.fromJson);
  }

  Future<void> sync(String id) async =>
      await _write('POST', '${_one(id)}/sync', timeout: bankCallTimeout);

  Future<void> resume(String id) async => await _write('POST', '${_one(id)}/resume');

  Future<void> disconnect(String id) async => await _write('DELETE', _one(id));

  Future<void> dismissUnreadable(String linkId) async =>
      await _write('DELETE', '${_link(linkId)}/unreadable-rows');

  /// Stop tracking a brokerage as an investment (#99); its values and holdings stay.
  Future<void> untrackInvestment(String linkId) async =>
      await _write('DELETE', '/api/bank-investment-links/${Uri.encodeComponent(linkId)}');

  /// Moves the caller's own New mark forward to [through] (rule 33d). Any member, a viewer too: the
  /// mark is their own place, not household data. Changes nothing another screen shows from the
  /// ledger, so the list keeps its New markers; the caller refreshes the accounts' status lines.
  /// [through] is the row's `createdAt` exactly as the server sent it, so no precision is lost.
  Future<void> markSeen(String through) async =>
      await _write('PUT', '/api/bank-rows/seen', body: {'through': through}, changes: false);

  /// Records money for `SAME` and `NEW`, so it carries an `Idempotency-Key` (ADR-0063).
  Future<void> answer(BankQuestion question, String answer) async => await _write(
    'POST',
    '/api/bank-matches/${Uri.encodeComponent(question.id)}/answer',
    body: {'answer': answer, 'matchToken': question.matchToken},
    idempotent: true,
  );
}

final bankWriterProvider = Provider<BankWriter>(BankWriter.new);
