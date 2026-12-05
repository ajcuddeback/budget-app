import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/shared/figures.dart';

/// Selling an asset (#103, assets.md *Sell and Add more*). Every amount is a string from the server
/// and stays one; the gain or loss is the server's figure and nothing here works it out.

/// The last release whose server has no sale, no priced purchase and no `status` filter. Any release
/// after it has them. The same signal as One time (#104): `GET /api/release-notes`, readable by every
/// member, because `/api/meta` carries no capability flags and the version is an administrator's.
const String lastReleaseWithoutSale = '0.6.0';

/// Whether the server this phone talks to has Sell, Add more with money, the opening entry's price
/// and the `status` filter: true only when its release notes list a release newer than
/// [lastReleaseWithoutSale]. **Unknown (not yet read, or never reachable) is "no"**: a phone that
/// sends a field a server refuses is worse than a button that appears a moment later. A server
/// running an unreleased build of `main` reads as its last release until the next one is cut.
bool serverHasSale(Iterable<String> releaseVersions) {
  final floor = _versionParts(lastReleaseWithoutSale);
  if (floor == null) return false;
  for (final version in releaseVersions) {
    final parts = _versionParts(version);
    if (parts != null && _after(parts, floor)) return true;
  }
  return false;
}

List<int>? _versionParts(String version) {
  final core = version.split(RegExp('[-+]')).first.split('.');
  if (core.length != 3) return null;
  final parts = [for (final part in core) int.tryParse(part)];
  return parts.contains(null) ? null : [for (final part in parts) part!];
}

bool _after(List<int> a, List<int> b) {
  for (var i = 0; i < 3; i++) {
    if (a[i] != b[i]) return a[i] > b[i];
  }
  return false;
}

/// The answer to `POST /api/assets/{id}/sale`.
final class AssetSale {
  const AssetSale({
    required this.assetId,
    required this.date,
    required this.received,
    required this.currency,
    required this.soldOut,
    this.quantity,
    this.holdingQuantity,
    this.transactionId,
    this.accountId,
    this.costBasis,
    this.gain,
  });

  factory AssetSale.fromJson(JsonMap json) {
    final date = json.string('date');
    try {
      CalendarDate.parse(date);
    } on FormatException {
      throw const UnexpectedJson('date is not a day');
    }
    return AssetSale(
      assetId: json.string('assetId'),
      date: date,
      received: json.amount('received'),
      currency: json.string('currency'),
      soldOut: json.boolean('soldOut'),
      quantity: json.stringOrNull('quantity'),
      holdingQuantity: json.stringOrNull('holdingQuantity'),
      transactionId: json.stringOrNull('transactionId'),
      accountId: json.stringOrNull('accountId'),
      costBasis: json.amountOrNull('costBasis'),
      gain: json.amountOrNull('gain'),
    );
  }

  final String assetId;
  final String date;
  final String received;
  final String currency;
  final bool soldOut;

  /// What was sold and what is left: a metal's own, null for a whole sale of anything else.
  final String? quantity;
  final String? holdingQuantity;

  /// Null on both: **no money moved**, and the screen says so.
  final String? transactionId;
  final String? accountId;

  /// Null unless the cost is known.
  final String? costBasis;
  final String? gain;

  bool get moved => transactionId != null;
}

/// The body of `POST /api/assets/{id}/sale`. [quantity] is left out to sell all (and always for a
/// non-metal asset, which is sold whole); [intoAccountId] is left out to record the sale alone.
Map<String, Object?> saleBody({
  required CalendarDate date,
  required String amount,
  String? quantity,
  String? intoAccountId,
}) {
  final part = (quantity ?? '').trim();
  return {
    'date': date.iso,
    'amount': amount.trim(),
    if (part.isNotEmpty) 'quantity': part,
    'intoAccountId': ?intoAccountId,
  };
}

/// Whether a figure is below zero, so a gain reads as a loss.
bool isLoss(String gain) => signOf(gain) == -1;

/// The sold assets of [kind], newest sale first. A holding sold down to nothing before sales were
/// recorded has no day and comes last.
List<Asset> soldOf(List<Asset> sold, String kind) {
  final of = [
    for (final a in sold)
      if (a.kind == kind) a,
  ];
  return of..sort((a, b) => (b.soldOn ?? '').compareTo(a.soldOn ?? ''));
}
