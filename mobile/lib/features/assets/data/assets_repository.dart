import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/net_worth_history.dart';
import 'package:budget_owl/features/assets/domain/sale.dart';
import 'package:budget_owl/features/assets/domain/vehicle.dart';
import 'package:budget_owl/features/whats_new/data/release_notes.dart';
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

/// `GET /api/house-price-index` — whether a home may follow the index, and the areas it may follow
/// (#150). A server a release behind answers `404`; the sheet then offers no index.
final class HousePriceIndexResource extends CachedResource<HousePriceIndex> {
  @override
  String get path => '/api/house-price-index';

  @override
  HousePriceIndex decode(JsonMap json) => HousePriceIndex.fromJson(json);
}

final housePriceIndexProvider =
    NotifierProvider.autoDispose<HousePriceIndexResource, Snapshot<HousePriceIndex>>(
      HousePriceIndexResource.new,
    );

/// Every write the asset screens make, each sent only when writes are on. Nothing is queued; after
/// a success every screen re-reads.
final class AssetsWriter {
  AssetsWriter(this._ref);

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

  Future<void> create(AssetForm form) =>
      _send('POST', '/api/assets', createAssetBody(form), idempotent: true);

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

  /// Sells part or all of an asset (#103); the answer says whether money moved. Never queued: what
  /// is left, and the account's balance, are the server's.
  Future<AssetSale> sell(String assetId, Map<String, Object?> body) async {
    final answer = await _send(
      'POST',
      '/api/assets/${Uri.encodeComponent(assetId)}/sale',
      body,
      idempotent: true,
    );
    if (answer == null) throw const AppError.unexpected();
    try {
      return AssetSale.fromJson(answer);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }

  /// Undoes a whole sale of a non-metal asset, and removes only the transaction it recorded.
  Future<void> undoSale(String assetId) =>
      _send('DELETE', '/api/assets/${Uri.encodeComponent(assetId)}/sale', null);

  /// A car's details and its estimated value, saved together (#151).
  Future<void> saveVehicle(Asset asset, VehicleForm form) => _send(
    'PUT',
    '/api/assets/${Uri.encodeComponent(asset.id)}/vehicle',
    vehicleBody(asset, form),
  );

  /// Asks the server to decode a VIN: the server, never the phone, calls NHTSA, and only on this
  /// tap (ADR-0073). Nothing is saved, so no screen needs to re-read.
  Future<VinDecoded> lookUpVin(String vin) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final answer = await api.write('POST', '/api/vin-lookup', body: {'vin': vin});
    if (answer == null) throw const AppError.unexpected();
    try {
      return VinDecoded.fromJson(answer);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
  }
}

final assetsWriterProvider = Provider<AssetsWriter>(AssetsWriter.new);

/// `GET /api/vin-lookup` — whether the administrator has VIN lookup on, and where a VIN would go.
/// A server a release behind answers 404, which reads as "no Look up".
final class VinLookupResource extends CachedResource<VinLookupStatus> {
  @override
  String get path => '/api/vin-lookup';

  @override
  VinLookupStatus decode(JsonMap json) => VinLookupStatus.fromJson(json);
}

final vinLookupProvider =
    NotifierProvider.autoDispose<VinLookupResource, Snapshot<VinLookupStatus>>(
      VinLookupResource.new,
    );

/// Whether the server has Sell, Add more with money, the opening price and the `status` filter
/// (#103), read from its release notes ([serverHasSale]). False while they are unread, and on a
/// server a release behind: those screens then keep the old behaviour and send no new field.
final serverHasSaleProvider = Provider.autoDispose<bool>((ref) {
  final releases = ref.watch(releaseNotesProvider.select((s) => s.data));
  return releases != null && serverHasSale([for (final r in releases) r.version]);
});

/// Whether the release notes have answered yet, one way or the other: a screen that chooses between
/// the old and the new waits for this rather than flashing the old one.
final serverKnownProvider = Provider.autoDispose<bool>((ref) {
  final notes = ref.watch(releaseNotesProvider);
  return notes.data != null || notes.error != null;
});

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
