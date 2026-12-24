import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/vehicle.dart';
import 'package:budget_owl/shared/figures.dart';

/// The shapes `AssetController` sends (assets.md, API). **Every amount is a string** beside its
/// currency, checked at the boundary; quantities and purities are strings too, never a `double`.

const List<String> assetKinds = ['PROPERTY', 'VEHICLE', 'PRECIOUS_METAL', 'INVESTMENT', 'OTHER'];
const List<String> metals = ['GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM'];
const List<String> massUnits = ['TROY_OUNCE', 'GRAM'];
const List<String> valueSources = ['MANUAL', 'BANK', 'INDEX', 'ESTIMATE'];

/// A decimal string with up to six places — a weight or a purity. Refused at the boundary otherwise.
String? _decimalOrNull(JsonMap json, String key) {
  final value = json.stringOrNull(key);
  if (value != null && !RegExp(r'^[0-9]{1,15}(\.[0-9]{1,6})?$').hasMatch(value)) {
    throw UnexpectedJson('$key is not a decimal');
  }
  return value;
}

/// A `YYYY-MM-DD` day, or null; anything else is refused at the boundary.
String? _dayOrNull(JsonMap json, String key) {
  final value = json.stringOrNull(key);
  if (value == null) return null;
  try {
    CalendarDate.parse(value);
  } on FormatException {
    throw UnexpectedJson('$key is not a day');
  }
  return value;
}

String? _oneOfOrNull(JsonMap json, String key, List<String> allowed) {
  final value = json.stringOrNull(key);
  if (value != null && !allowed.contains(value)) throw UnexpectedJson('$key is unknown');
  return value;
}

/// `'62.200000'` → `'62.2'`: trailing zeros off a quantity or purity, string surgery only.
String trimDecimal(String text) {
  if (!RegExp(r'^\d+\.\d+$').hasMatch(text)) return text;
  return text.replaceFirst(RegExp(r'0+$'), '').replaceFirst(RegExp(r'\.$'), '');
}

/// A spot price per troy ounce and when the provider said it was true.
final class SpotPrice {
  const SpotPrice({required this.price, required this.currency, required this.takenAt});

  factory SpotPrice.fromJson(JsonMap json) => SpotPrice(
    price: json.amount('price'),
    currency: json.string('currency'),
    takenAt: DateTime.parse(json.string('takenAt')),
  );

  final String price;
  final String currency;
  final DateTime takenAt;
}

final class Asset {
  const Asset({
    required this.id,
    required this.name,
    required this.kind,
    required this.currency,
    required this.valuation,
    required this.version,
    this.value,
    this.valueAsOf,
    this.metal,
    this.quantity,
    this.unit,
    this.purity,
    this.price,
    this.debtId,
    this.debtName,
    this.debtBalance,
    this.debtCurrency,
    this.equity,
    this.equityReason,
    this.note,
    this.sold = false,
    this.soldOn,
    this.soldAmount,
    this.soldTransactionId,
    this.soldAccountId,
    this.valueSource,
    this.positionCount,
    this.unpricedPositions,
    this.bankLinked = false,
    this.estimate,
    this.vehicle,
  });

  factory Asset.fromJson(JsonMap json) {
    final price = json.objectOrNull('price');
    final vehicle = json.objectOrNull('vehicle');
    final estimate = json.stringOrNull('estimate');
    final source = json.stringOrNull('valueSource');
    return Asset(
      id: json.string('id'),
      name: json.string('name'),
      // An unknown kind from a newer server is shown under "Other assets" rather than refused.
      kind: assetKinds.contains(json.string('kind')) ? json.string('kind') : 'OTHER',
      currency: json.string('currency'),
      valuation: json.string('valuation'),
      value: json.amountOrNull('value'),
      valueAsOf: json.stringOrNull('valueAsOf'),
      metal: _oneOfOrNull(json, 'metal', metals),
      quantity: _decimalOrNull(json, 'quantity'),
      unit: _oneOfOrNull(json, 'unit', massUnits),
      purity: _decimalOrNull(json, 'purity'),
      price: price == null ? null : SpotPrice.fromJson(price),
      debtId: json.stringOrNull('debtId'),
      debtName: json.stringOrNull('debtName'),
      debtBalance: json.amountOrNull('debtBalance'),
      debtCurrency: json.stringOrNull('debtCurrency'),
      equity: json.amountOrNull('equity'),
      equityReason: json.stringOrNull('equityReason'),
      note: json.stringOrNull('note'),
      version: json.integer('version'),
      // A server a release behind sends none of these: nothing is sold (#103).
      sold: json.booleanOr('sold', fallback: false),
      soldOn: _dayOrNull(json, 'soldOn'),
      soldAmount: json.amountOrNull('soldAmount'),
      soldTransactionId: json.stringOrNull('soldTransactionId'),
      soldAccountId: json.stringOrNull('soldAccountId'),
      // A server a release behind sends none of these (#99).
      // A source this build does not know is said generally, not refused (#150, #151).
      valueSource: valueSources.contains(source) ? source : null,
      positionCount: json['positionCount'] == null ? null : json.integer('positionCount'),
      unpricedPositions: json['unpricedPositions'] == null
          ? null
          : json.integer('unpricedPositions'),
      bankLinked: json.booleanOr('bankLinked', fallback: false),
      // A server a release behind sends neither (#151); an estimate this build does not know is
      // still an estimate, so it is kept as said.
      estimate: estimate,
      vehicle: vehicle == null ? null : VehicleDetails.fromJson(vehicle),
    );
  }

  final String id;
  final String name;
  final String kind;
  final String currency;
  final String valuation;

  /// Null for a live holding with no stored price yet — not zero.
  final String? value;
  final String? valueAsOf;
  final String? metal;
  final String? quantity;
  final String? unit;
  final String? purity;
  final SpotPrice? price;
  final String? debtId;
  final String? debtName;
  final String? debtBalance;
  final String? debtCurrency;
  final String? equity;
  final String? equityReason;
  final String? note;
  final int version;

  /// A sale is on record, or a metal holding has nothing left (#103). It is out of the active list
  /// and worth nothing from [soldOn].
  final bool sold;

  /// The day of the sale, `YYYY-MM-DD`; null for a holding sold down to nothing before sales existed.
  final String? soldOn;

  /// What a whole sale of a non-metal asset was for. A metal's amount is on its entry.
  final String? soldAmount;

  /// The money-in transaction the sale recorded, and the account it is in: null when no money moved.
  final String? soldTransactionId;
  final String? soldAccountId;

  /// Where the value entry it is worth came from: `BANK` for an investment a bank connection values
  /// (#99, rule 32a). Null from a server a release behind, or for a value that is not an entry.
  final String? valueSource;

  /// An investment's positions, cash included; null for anything else.
  final int? positionCount;

  /// An investment valued from its holdings: positions held with no price, which add nothing.
  final int? unpricedPositions;

  /// An investment a bank connection values.
  final bool bankLinked;

  /// Which estimate keeps the value: `DEPRECIATION` for a car on its curve (#151), the home's
  /// `HOUSE_PRICE_INDEX` (#150), or null for none.
  final String? estimate;

  /// A vehicle's details and its estimate's settings; null for anything else, and from a server a
  /// release behind.
  final VehicleDetails? vehicle;

  bool get isLive => valuation == 'LIVE_PRICE';
  bool get isInvestment => kind == 'INVESTMENT';
  bool get fromHoldings => valuation == 'HOLDINGS';
}

final class AssetPage {
  const AssetPage(this.content);

  factory AssetPage.fromJson(JsonMap json) =>
      AssetPage([for (final a in json.objects('content')) Asset.fromJson(a)]);

  final List<Asset> content;
}

final class KindTotal {
  const KindTotal(this.kind, this.total);
  final String kind;
  final String total;
}

final class NotInTotal {
  const NotInTotal({
    required this.part,
    required this.id,
    required this.name,
    required this.amount,
    required this.currency,
  });

  final String part;
  final String id;
  final String name;
  final String amount;
  final String currency;
}

final class TrendPoint {
  const TrendPoint(this.month, this.assets);
  final String month;
  final String assets;
}

/// `GET /api/net-worth`: the figure, its three parts, and what another currency leaves out.
final class NetWorth {
  const NetWorth({
    required this.currency,
    required this.netWorth,
    required this.assets,
    required this.accounts,
    required this.debts,
    required this.byKind,
    required this.notInTotal,
    required this.trend,
    required this.assetCount,
  });

  factory NetWorth.fromJson(JsonMap json) => NetWorth(
    currency: json.string('currency'),
    netWorth: json.amount('netWorth'),
    assets: json.amount('assets'),
    accounts: json.amount('accounts'),
    debts: json.amount('debts'),
    byKind: [
      for (final k in json.objects('assetsByKind')) KindTotal(k.string('kind'), k.amount('total')),
    ],
    notInTotal: [
      for (final n in json.objects('notInTotal'))
        NotInTotal(
          part: n.string('part'),
          id: n.string('id'),
          name: n.string('name'),
          amount: n.amount('amount'),
          currency: n.string('currency'),
        ),
    ],
    trend: [
      for (final t in json.objects('trend')) TrendPoint(t.month('month'), t.amount('assets')),
    ],
    assetCount: json.integer('assetCount'),
  );

  final String currency;
  final String netWorth;
  final String assets;
  final String accounts;
  final String debts;
  final List<KindTotal> byKind;
  final List<NotInTotal> notInTotal;
  final List<TrendPoint> trend;
  final int assetCount;
}

/// What the asset sheet holds: every field the text a person typed.
final class AssetForm {
  const AssetForm({
    required this.name,
    required this.kind,
    required this.valuation,
    this.value = '',
    this.valueAsOf = '',
    this.currency = '',
    this.metal,
    this.quantity = '',
    this.unit = 'TROY_OUNCE',
    this.purity = '',
    this.debtId,
    this.note = '',
    this.paid = '',
    this.paidFromAccountId,
  });

  final String name;
  final String kind;
  final String valuation;
  final String value;
  final String valueAsOf;
  final String currency;
  final String? metal;
  final String quantity;
  final String unit;
  final String purity;
  final String? debtId;
  final String note;

  /// What was paid for a new metal holding (#103), typed; empty says nothing. Offered only by a
  /// server that has it.
  final String paid;

  /// The account the payment left; sent only with [paid].
  final String? paidFromAccountId;

  bool get isMetal => kind == 'PRECIOUS_METAL';
  bool get isInvestment => kind == 'INVESTMENT';
  bool get isManual => (!isMetal && !isInvestment) || valuation == 'MANUAL';
}

String? _trimmed(String text) => text.trim().isEmpty ? null : text.trim();

/// The create body, the web's `buildCreateAsset`: metal facts only for a metal, a value only for a
/// manual valuation.
Map<String, Object?> createAssetBody(AssetForm form) => {
  'name': form.name.trim(),
  'kind': form.kind,
  'valuation': form.isMetal || form.isInvestment ? form.valuation : 'MANUAL',
  // An investment valued from its holdings has no value to type; its currency is still chosen.
  if (form.isInvestment && !form.isManual && _trimmed(form.currency) != null)
    'currency': _trimmed(form.currency),
  if (form.isManual) 'value': form.value.trim(),
  if (form.isManual) 'valueAsOf': form.valueAsOf,
  if (form.isManual && _trimmed(form.currency) != null) 'currency': _trimmed(form.currency),
  if (form.isMetal) ...{
    'metal': form.metal,
    'quantity': form.quantity.trim(),
    'unit': form.unit,
    'purity': form.purity.trim(),
    if (_trimmed(form.paid) != null) ...{
      'paid': _trimmed(form.paid),
      if (form.paidFromAccountId != null) 'paidFromAccountId': form.paidFromAccountId,
    },
  },
  if (form.debtId != null) 'debtId': form.debtId,
  if (_trimmed(form.note) != null) 'note': _trimmed(form.note),
};

/// The PATCH body, the web's `buildUpdateAsset`: only what changed, a value with its date.
Map<String, Object?> assetPatch(Asset asset, AssetForm form) {
  final patch = <String, Object?>{};
  if (form.name.trim() != asset.name) patch['name'] = form.name.trim();
  final valuation = asset.kind == 'PRECIOUS_METAL' || asset.kind == 'INVESTMENT'
      ? form.valuation
      : 'MANUAL';
  if (valuation != asset.valuation) patch['valuation'] = valuation;
  if (valuation == 'MANUAL') {
    final value = form.value.trim();
    final changed = asset.value == null || trimAmount(asset.value!) != trimAmount(value);
    // Leaving another valuation for a typed value always carries the value (#99).
    if (changed || valuation != asset.valuation || form.valueAsOf != (asset.valueAsOf ?? '')) {
      patch['value'] = value;
      patch['valueAsOf'] = form.valueAsOf;
    }
  }
  if (asset.kind == 'PRECIOUS_METAL') {
    if (form.metal != null && form.metal != asset.metal) patch['metal'] = form.metal;
    if (trimDecimal(form.quantity.trim()) != trimDecimal(asset.quantity ?? '')) {
      patch['quantity'] = form.quantity.trim();
    }
    if (form.unit != asset.unit) patch['unit'] = form.unit;
    if (trimDecimal(form.purity.trim()) != trimDecimal(asset.purity ?? '')) {
      patch['purity'] = form.purity.trim();
    }
  }
  if (form.debtId != asset.debtId) patch['debtId'] = form.debtId;
  final note = _trimmed(form.note);
  if (note != asset.note) patch['note'] = note;
  return patch;
}
