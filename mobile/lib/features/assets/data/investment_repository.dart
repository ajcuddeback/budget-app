import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/assets/domain/investment.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

String _positions(String assetId) => '/api/assets/${Uri.encodeComponent(assetId)}/positions';

/// The key a holdings read is cached under: one investment, one range.
typedef HoldingsKey = ({String assetId, String range});

/// `GET /api/assets/{id}/positions?range=` — what an investment holds (#99). A server a release
/// behind answers 404, which the screen reads as "no holdings here".
final class HoldingsResource extends CachedResource<Holdings> {
  HoldingsResource(this.key);

  final HoldingsKey key;

  @override
  String get path => _positions(key.assetId);

  @override
  Map<String, String> get query => {'range': key.range};

  @override
  Holdings decode(JsonMap json) => Holdings.fromJson(json);
}

final holdingsProvider = NotifierProvider.autoDispose
    .family<HoldingsResource, Snapshot<Holdings>, HoldingsKey>(HoldingsResource.new);

typedef PositionKey = ({String assetId, String positionId});

/// `GET .../positions/{positionId}/entries?size=200` — newest first.
final class InvestmentEntriesResource extends CachedResource<InvestmentEntryPage> {
  InvestmentEntriesResource(this.key);

  final PositionKey key;

  @override
  String get path => '${_positions(key.assetId)}/${Uri.encodeComponent(key.positionId)}/entries';

  @override
  Map<String, String> get query => const {'size': '200'};

  @override
  InvestmentEntryPage decode(JsonMap json) => InvestmentEntryPage.fromJson(json);
}

final investmentEntriesProvider = NotifierProvider.autoDispose
    .family<InvestmentEntriesResource, Snapshot<InvestmentEntryPage>, PositionKey>(
      InvestmentEntriesResource.new,
    );

/// `GET /api/security-prices` — whether the opt-in feed is on (ADR-0071). The phone never asks a
/// price provider itself.
final class SecurityPricesResource extends CachedResource<SecurityPrices> {
  @override
  String get path => '/api/security-prices';

  @override
  SecurityPrices decode(JsonMap json) => SecurityPrices.fromJson(json);
}

final securityPricesProvider =
    NotifierProvider.autoDispose<SecurityPricesResource, Snapshot<SecurityPrices>>(
      SecurityPricesResource.new,
    );

/// Every write the holdings screen makes. **Nothing is queued**: a quantity is the server's sum
/// of entries, so a write made offline would be a guess. **No money moves**: an entry records
/// shares, and no account changes.
final class InvestmentWriter {
  InvestmentWriter(this._ref);

  final Ref _ref;

  Future<JsonMap?> _send(
    String method,
    String path,
    Object? body, {
    bool idempotent = false,
  }) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final answer = await api.write(method, path, body: body, idempotent: idempotent);
    _ref.read(dataRevisionProvider.notifier).bump();
    return answer;
  }

  Future<void> addPosition(String assetId, Map<String, Object?> body) =>
      _send('POST', _positions(assetId), body, idempotent: true);

  Future<void> changeType(String assetId, Position position, String type) => _send(
    'PATCH',
    '${_positions(assetId)}/${Uri.encodeComponent(position.id)}',
    {'type': type, 'version': position.version},
  );

  Future<void> deletePosition(String assetId, String positionId) =>
      _send('DELETE', '${_positions(assetId)}/${Uri.encodeComponent(positionId)}', null);

  Future<void> addEntry(String assetId, String positionId, Map<String, Object?> body) => _send(
    'POST',
    '${_positions(assetId)}/${Uri.encodeComponent(positionId)}/entries',
    body,
    idempotent: true,
  );

  Future<void> deleteEntry(String assetId, String positionId, String entryId) => _send(
    'DELETE',
    '${_positions(assetId)}/${Uri.encodeComponent(positionId)}/entries/${Uri.encodeComponent(entryId)}',
    null,
  );

  Future<void> setPrice(String assetId, String positionId, String date, String price) => _send(
    'POST',
    '${_positions(assetId)}/${Uri.encodeComponent(positionId)}/prices',
    {'date': date, 'price': price.trim()},
  );
}

final investmentWriterProvider = Provider<InvestmentWriter>(InvestmentWriter.new);
