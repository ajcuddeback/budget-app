import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/assets/domain/asset_values.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart' show MetalRange;
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// `GET /api/assets/values/history?kind=&range=` — a kind's lines over time. A server a release
/// behind answers 404, which the card reads as "nothing to show", not a failure.
final class KindValueHistoryResource extends CachedResource<KindValueHistory> {
  KindValueHistoryResource(this.args);

  final ({String kind, MetalRange range}) args;

  @override
  String get path => '/api/assets/values/history';

  @override
  Map<String, String> get query => {'kind': args.kind, 'range': args.range.wire};

  @override
  KindValueHistory decode(JsonMap json) => KindValueHistory.fromJson(json);
}

final kindValueHistoryProvider = NotifierProvider.autoDispose
    .family<
      KindValueHistoryResource,
      Snapshot<KindValueHistory>,
      ({String kind, MetalRange range})
    >(KindValueHistoryResource.new);

/// `GET /api/assets/{id}/value-history?range=` — one asset's step line.
final class AssetValueHistoryResource extends CachedResource<AssetValueSeries> {
  AssetValueHistoryResource(this.args);

  final ({String id, MetalRange range}) args;

  @override
  String get path => '/api/assets/${Uri.encodeComponent(args.id)}/value-history';

  @override
  Map<String, String> get query => {'range': args.range.wire};

  @override
  AssetValueSeries decode(JsonMap json) => AssetValueSeries.fromJson(json);
}

final assetValueHistoryProvider = NotifierProvider.autoDispose
    .family<AssetValueHistoryResource, Snapshot<AssetValueSeries>, ({String id, MetalRange range})>(
      AssetValueHistoryResource.new,
    );

/// Whether the server has no value-history route (a release behind): the chart or page is simply
/// absent, with no error.
bool valuesUnsupported(Snapshot<Object?> snapshot) =>
    snapshot.data == null && snapshot.error?.status == 404;

String _entries(String assetId) => '/api/assets/${Uri.encodeComponent(assetId)}/value-entries';

/// `GET /api/assets/{id}/value-entries?page=0&size=200` — newest first. At most 1,000 per asset;
/// one page of 200 holds the recent ones.
final class ValueEntriesResource extends CachedResource<ValueEntryPage> {
  ValueEntriesResource(this.assetId);

  final String assetId;

  @override
  String get path => _entries(assetId);

  @override
  Map<String, String> get query => const {'page': '0', 'size': '200'};

  @override
  ValueEntryPage decode(JsonMap json) => ValueEntryPage.fromJson(json);
}

final valueEntriesProvider = NotifierProvider.autoDispose
    .family<ValueEntriesResource, Snapshot<ValueEntryPage>, String>(ValueEntriesResource.new);

/// Every write the value screen makes, each sent only when writes are on. **Nothing is queued**:
/// the asset's value after a change is the server's (its latest entry), so a write made offline
/// would be a guess.
final class ValueEntriesWriter {
  ValueEntriesWriter(this._ref);

  final Ref _ref;

  Future<void> _send(String method, String path, Object? body) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write(method, path, body: body);
    _ref.read(dataRevisionProvider.notifier).bump();
  }

  Future<void> add(String assetId, Map<String, Object?> body) =>
      _send('POST', _entries(assetId), body);

  Future<void> remove(String assetId, String entryId) =>
      _send('DELETE', '${_entries(assetId)}/${Uri.encodeComponent(entryId)}', null);
}

final valueEntriesWriterProvider = Provider<ValueEntriesWriter>(ValueEntriesWriter.new);

/// The tab last chosen on the Assets screen, a kind, kept in memory for the app's lifetime and never
/// written anywhere (the debt page's tabs do the same).
final class AssetsTabNotifier extends Notifier<String?> {
  @override
  String? build() => null;

  String? get kind => state;

  set kind(String? kind) => state = kind;
}

final assetsTabProvider = NotifierProvider<AssetsTabNotifier, String?>(AssetsTabNotifier.new);
