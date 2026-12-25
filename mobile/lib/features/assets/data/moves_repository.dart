import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/assets/data/investment_repository.dart';
import 'package:budget_owl/features/assets/domain/moves.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

String _moves(String assetId) => '/api/assets/${Uri.encodeComponent(assetId)}/moves';

String _row(String transactionId) =>
    '/api/transactions/${Uri.encodeComponent(transactionId)}/investment-move';

/// `GET /api/assets/{id}/moves?range=` — money moved in and out, and growth (#161). A server a
/// release behind answers 404, and the screen then offers none of it.
final class MovesResource extends CachedResource<Moves> {
  MovesResource(this.key);

  final HoldingsKey key;

  @override
  String get path => _moves(key.assetId);

  @override
  Map<String, String> get query => {'range': key.range};

  @override
  Moves decode(JsonMap json) => Moves.fromJson(json);
}

final movesProvider = NotifierProvider.autoDispose
    .family<MovesResource, Snapshot<Moves>, HoldingsKey>(MovesResource.new);

/// Every write money moved makes. **Nothing is queued**: Add money moves an account's balance,
/// and a write made offline would be a guess.
final class MovesWriter {
  MovesWriter(this._ref);

  final Ref _ref;

  Future<void> _send(String method, String path, Object? body, {bool idempotent = false}) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write(method, path, body: body, idempotent: idempotent);
    _ref.read(dataRevisionProvider.notifier).bump();
  }

  /// **Add money** ([contribution]) or **Take money out**: the account's row and the move together
  /// (CLAUDE.md rule 13). With [bankMatchToken] the bank's own row is used (rule 30). Records
  /// money: sent with an Idempotency-Key.
  Future<void> record(
    String assetId, {
    required bool contribution,
    required String accountId,
    required String amount,
    required CalendarDate date,
    String? bankMatchToken,
    bool bankRowsDeclined = false,
  }) => _send('POST', _moves(assetId), {
    'kind': contribution ? 'CONTRIBUTION' : 'WITHDRAWAL',
    'accountId': accountId,
    'amount': amount,
    'date': date.iso,
    'bankMatchToken': ?bankMatchToken,
    if (bankMatchToken == null && bankRowsDeclined) 'bankRowsDeclined': true,
  }, idempotent: true);

  /// **Undo**: a row it wrote goes with it; a row it only filed stays.
  Future<void> undo(String assetId, String moveId) =>
      _send('DELETE', '${_moves(assetId)}/${Uri.encodeComponent(moveId)}', null);

  /// "Moved to an investment" / "Came from an investment" on a ledger row.
  Future<void> file(String transactionId, String assetId) =>
      _send('PUT', _row(transactionId), {'assetId': assetId});

  /// "Not an investment move": the row needs a category again.
  Future<void> unfile(String transactionId) => _send('DELETE', _row(transactionId), null);
}

final movesWriterProvider = Provider<MovesWriter>(MovesWriter.new);
