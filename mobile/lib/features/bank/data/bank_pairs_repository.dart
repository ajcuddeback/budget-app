import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/http/reachability.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/bank/domain/bank_pairs.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';

/// `GET /api/bank-pairs` (ADR-0082). A server a release behind answers `404`: no data, and nothing
/// is drawn.
final class BankPairsResource extends CachedResource<BankPairOverview> {
  @override
  String get path => '/api/bank-pairs';

  @override
  BankPairOverview decode(JsonMap json) => BankPairOverview.fromJson(json);
}

final bankPairsProvider =
    NotifierProvider.autoDispose<BankPairsResource, Snapshot<BankPairOverview>>(
      BankPairsResource.new,
    );

/// The matcher's writes. Sent only when the server was last reached, never queued.
final class BankPairsWriter {
  BankPairsWriter(this._ref);

  final Ref _ref;

  Future<void> _write(String method, String path, {Object? body, bool idempotent = false}) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    try {
      await api.write(method, path, body: body, idempotent: idempotent);
    } finally {
      // A pair changes two accounts' ledgers and maybe a card's items: every screen asks again.
      if (_ref.mounted) _ref.read(dataRevisionProvider.notifier).bump();
    }
  }

  static String _row(String id) => '/api/bank-pairs/rows/${Uri.encodeComponent(id)}/answer';

  /// `PAIR` with [withTransactionId], or `NONE` / `OUTSIDE`. May pair two rows: idempotent.
  Future<void> answer(String transactionId, String answer, {String? withTransactionId}) => _write(
    'POST',
    _row(transactionId),
    body: {'answer': answer, 'withTransactionId': withTransactionId},
    idempotent: true,
  );

  /// Takes back a remembered `NONE` / `OUTSIDE` (the Rules screen's *Ask again*, #196): the row
  /// is matched, and asked about, again.
  Future<void> forget(String transactionId) => _write('DELETE', _row(transactionId));

  Future<void> undo(String id) =>
      _write('POST', '/api/bank-pairs/${Uri.encodeComponent(id)}/undo', body: {}, idempotent: true);

  /// Hides Home's "matched" line for these pairs. The pairs stand.
  Future<void> dismiss(List<String> ids) =>
      _write('POST', '/api/bank-pairs/dismiss', body: {'ids': ids});
}

final bankPairsWriterProvider = Provider<BankPairsWriter>(BankPairsWriter.new);

/// `GET /api/bank-pairs/rows/{id}/suggestions` (2026-12-30): a synced row's likely other half, for the
/// hand pairing's list. Suggests only. A server a release behind has no such route; that, or any
/// failure, is no suggestions, and the list is the ledger's as before.
final pairSuggestionsProvider = FutureProvider.autoDispose.family<List<Transaction>, String>((
  ref,
  transactionId,
) async {
  final api = ref.watch(apiClientProvider);
  if (api == null) return const [];
  try {
    final json = await api.getJson(
      '/api/bank-pairs/rows/${Uri.encodeComponent(transactionId)}/suggestions',
    );
    return [for (final t in json.objectsOrEmpty('suggestions')) Transaction.fromJson(t)];
  } on Object {
    return const [];
  }
});
