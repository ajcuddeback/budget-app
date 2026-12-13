import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// `GET /api/assets/metals/history?range=` — what the household's metals were worth over time. A
/// server a release behind answers 404, which the card reads as "nothing to show", not a failure.
final class MetalHistoryResource extends CachedResource<MetalHistory> {
  MetalHistoryResource(this.range);

  final MetalRange range;

  @override
  String get path => '/api/assets/metals/history';

  @override
  Map<String, String> get query => {'range': range.wire};

  @override
  MetalHistory decode(JsonMap json) => MetalHistory.fromJson(json);
}

final metalHistoryProvider = NotifierProvider.autoDispose
    .family<MetalHistoryResource, Snapshot<MetalHistory>, MetalRange>(MetalHistoryResource.new);

/// Whether the server has no history route (a release behind): the card is simply absent.
bool metalHistoryUnsupported(Snapshot<MetalHistory> snapshot) => snapshot.error?.status == 404;

String _entries(String assetId) => '/api/assets/${Uri.encodeComponent(assetId)}/metal-entries';

/// `GET /api/assets/{id}/metal-entries?page=0&size=200` — newest first. At most 1,000 per holding;
/// one page of 200 holds the recent ones.
final class MetalEntriesResource extends CachedResource<MetalEntryPage> {
  MetalEntriesResource(this.assetId);

  final String assetId;

  @override
  String get path => _entries(assetId);

  @override
  Map<String, String> get query => const {'page': '0', 'size': '200'};

  @override
  MetalEntryPage decode(JsonMap json) => MetalEntryPage.fromJson(json);
}

final metalEntriesProvider = NotifierProvider.autoDispose
    .family<MetalEntriesResource, Snapshot<MetalEntryPage>, String>(MetalEntriesResource.new);

/// Every write the entries screen makes, each sent only when writes are on. **Nothing is queued**:
/// the quantity after an entry is the server's sum, so a write made offline would be a guess.
final class MetalEntriesWriter {
  MetalEntriesWriter(this._ref);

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

  /// Returns the holding's quantity after the entry, as the server's string.
  Future<String> add(String assetId, Map<String, Object?> body) async {
    final answer = await _send('POST', _entries(assetId), body, idempotent: true);
    final quantity = answer?['holdingQuantity'];
    if (quantity is! String) throw const AppError.unexpected();
    return quantity;
  }

  /// Removes the entry and, on a server with #103, only what it recorded: a sale's deposit or a
  /// purchase's payment, refused while the bank has matched it.
  Future<void> remove(String assetId, String entryId) =>
      _send('DELETE', '${_entries(assetId)}/${Uri.encodeComponent(entryId)}', null);

  /// Says what was paid for the opening entry, after the fact (#103). **No money moves**: the
  /// server writes no transaction for it.
  Future<void> setOpeningPrice(String assetId, String entryId, String amount) => _send(
    'PATCH',
    '${_entries(assetId)}/${Uri.encodeComponent(entryId)}',
    {'amount': amount.trim()},
  );
}

final metalEntriesWriterProvider = Provider<MetalEntriesWriter>(MetalEntriesWriter.new);
