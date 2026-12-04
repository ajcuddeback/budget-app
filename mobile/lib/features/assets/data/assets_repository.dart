import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/net_worth_history.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// `GET /api/assets?page=0&size=200` — every asset; at most 100 per household. No household id:
/// the server resolves it (ADR-0017).
final class AssetsResource extends CachedResource<AssetPage> {
  @override
  String get path => '/api/assets';

  @override
  Map<String, String> get query => const {'page': '0', 'size': '200'};

  @override
  AssetPage decode(JsonMap json) => AssetPage.fromJson(json);
}

final assetsProvider = NotifierProvider.autoDispose<AssetsResource, Snapshot<AssetPage>>(
  AssetsResource.new,
);

/// `GET /api/assets?debtId=` — the asset securing one debt, for the debt page's equity line.
final class SecuredAssetResource extends CachedResource<AssetPage> {
  SecuredAssetResource(this.debtId);

  final String debtId;

  @override
  String get path => '/api/assets';

  @override
  Map<String, String> get query => {'debtId': debtId};

  @override
  AssetPage decode(JsonMap json) => AssetPage.fromJson(json);
}

final securedAssetProvider = NotifierProvider.autoDispose
    .family<SecuredAssetResource, Snapshot<AssetPage>, String>(SecuredAssetResource.new);

/// `GET /api/net-worth`.
final class NetWorthResource extends CachedResource<NetWorth> {
  @override
  String get path => '/api/net-worth';

  @override
  NetWorth decode(JsonMap json) => NetWorth.fromJson(json);
}

final netWorthProvider = NotifierProvider.autoDispose<NetWorthResource, Snapshot<NetWorth>>(
  NetWorthResource.new,
);

/// `GET /api/metal-prices` — only whether live prices are on, for the sheet. The server fetched
/// any price itself; the phone never asks a provider (ADR-0050).
final class LivePricesResource extends CachedResource<bool> {
  @override
  String get path => '/api/metal-prices';

  @override
  bool decode(JsonMap json) => json.boolean('enabled');
}

final livePricesProvider = NotifierProvider.autoDispose<LivePricesResource, Snapshot<bool>>(
  LivePricesResource.new,
);

/// Every write the asset screens make, each sent only when writes are on. Nothing is queued; after
/// a success every screen re-reads.
final class AssetsWriter {
  AssetsWriter(this._ref);

  final Ref _ref;

  Future<void> _send(String method, String path, Object? body) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    await api.write(method, path, body: body);
    _ref.read(dataRevisionProvider.notifier).bump();
  }

  Future<void> create(AssetForm form) => _send('POST', '/api/assets', createAssetBody(form));

  /// Sends the patch, or nothing when nothing changed. Returns whether anything was sent.
  Future<bool> update(Asset asset, AssetForm form) async {
    final patch = assetPatch(asset, form);
    if (patch.isEmpty) return false;
    await _send('PATCH', '/api/assets/${Uri.encodeComponent(asset.id)}', {
      ...patch,
      'version': asset.version,
    });
    return true;
  }

  /// Takes the asset's history; the debt it secured stays.
  Future<void> delete(Asset asset) =>
      _send('DELETE', '/api/assets/${Uri.encodeComponent(asset.id)}', null);
}

final assetsWriterProvider = Provider<AssetsWriter>(AssetsWriter.new);

/// `GET /api/net-worth/history?range=3m|1y|all` — net worth on each day. A server a release behind
/// answers 404, which the screen reads as "no history to show", not as a failure.
final class NetWorthHistoryResource extends CachedResource<NetWorthHistory> {
  NetWorthHistoryResource(this.range);

  final HistoryRange range;

  @override
  String get path => '/api/net-worth/history';

  @override
  Map<String, String> get query => {'range': range.wire};

  @override
  NetWorthHistory decode(JsonMap json) => NetWorthHistory.fromJson(json);
}

final netWorthHistoryProvider = NotifierProvider.autoDispose
    .family<NetWorthHistoryResource, Snapshot<NetWorthHistory>, HistoryRange>(
      NetWorthHistoryResource.new,
    );

/// Whether the server has no history endpoint (a release behind): the section is simply absent.
bool historyUnsupported(Snapshot<NetWorthHistory> snapshot) => snapshot.error?.status == 404;
