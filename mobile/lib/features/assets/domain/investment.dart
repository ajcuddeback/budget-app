import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/shared/figures.dart';

/// An investment's holdings (#99, assets.md "Investments"), the shapes `InvestmentResponses.java`
/// sends. **Every quantity, price and amount is a string**, checked at the boundary and never a
/// `double`: the server computes every figure, the phone states it.

const List<String> securityTypes = ['STOCK', 'BOND', 'FUND', 'CASH', 'OTHER'];

/// The types a member may give a ticker; cash is its own line.
const List<String> tickerTypes = ['STOCK', 'FUND', 'BOND', 'OTHER'];

const List<String> holdingsRanges = ['1w', '1m', '3m', '1y', 'all'];

/// Shares to eight places, as the server sends them (`NUMERIC(19,8)`); refused otherwise.
String _shares(JsonMap json, String key) {
  final value = json.string(key);
  if (!RegExp(r'^[0-9]{1,15}(\.[0-9]{1,8})?$').hasMatch(value)) {
    throw UnexpectedJson('$key is not a quantity');
  }
  return value;
}

String _oneOf(JsonMap json, String key, List<String> allowed) {
  final value = json.string(key);
  if (!allowed.contains(value)) throw UnexpectedJson('$key is unknown');
  return value;
}

/// A type a newer server adds reads as `OTHER`, so the phone a release behind still opens the screen.
String _type(JsonMap json) {
  final value = json.string('type');
  return securityTypes.contains(value) ? value : 'OTHER';
}

String _day(JsonMap json, String key) {
  final value = json.string(key);
  try {
    CalendarDate.parse(value);
  } on FormatException {
    throw UnexpectedJson('$key is not a day');
  }
  return value;
}

final class PositionPrice {
  const PositionPrice({
    required this.price,
    required this.currency,
    required this.date,
    required this.source,
  });

  factory PositionPrice.fromJson(JsonMap json) => PositionPrice(
    price: json.amount('price'),
    currency: json.string('currency'),
    date: _day(json, 'date'),
    source: _oneOf(json, 'source', const ['MANUAL', 'BANK', 'FEED']),
  );

  final String price;
  final String currency;
  final String date;

  /// `MANUAL` (typed), `BANK` or `FEED` (the opt-in closing price).
  final String source;
}

final class Position {
  const Position({
    required this.id,
    required this.type,
    required this.source,
    required this.quantity,
    required this.priced,
    required this.version,
    this.symbol,
    this.name,
    this.price,
    this.value,
    this.change,
  });

  factory Position.fromJson(JsonMap json) {
    final price = json.objectOrNull('price');
    return Position(
      id: json.string('id'),
      symbol: json.stringOrNull('symbol'),
      name: json.stringOrNull('name'),
      type: _type(json),
      source: _oneOf(json, 'source', const ['MANUAL', 'BANK']),
      quantity: _shares(json, 'quantity'),
      price: price == null ? null : PositionPrice.fromJson(price),
      value: json.amountOrNull('value'),
      change: json.amountOrNull('change'),
      priced: json.boolean('priced'),
      version: json.integer('version'),
    );
  }

  final String id;

  /// Null for the cash line.
  final String? symbol;
  final String? name;
  final String type;
  final String source;
  final String quantity;
  final PositionPrice? price;

  /// Null when something is held and there is no price: unpriced, not zero.
  final String? value;

  /// Value now less its value at the range's start; null when either is unknown.
  final String? change;
  final bool priced;
  final int version;

  bool get isCash => type == 'CASH';
}

final class Allocation {
  const Allocation(this.type, this.value, this.share);
  final String type;
  final String value;

  /// Four decimals of one: `0.6234`.
  final String share;
}

/// `GET /api/assets/{id}/positions?range=`.
final class Holdings {
  const Holdings({
    required this.currency,
    required this.positions,
    required this.allocation,
    required this.total,
    required this.unpriced,
    required this.bankLinked,
    this.cash,
  });

  factory Holdings.fromJson(JsonMap json) {
    final cash = json.objectOrNull('cash');
    return Holdings(
      currency: json.string('currency'),
      positions: [for (final p in json.objects('positions')) Position.fromJson(p)],
      cash: cash == null ? null : Position.fromJson(cash),
      allocation: [
        for (final a in json.objects('allocation'))
          Allocation(_type(a), a.amount('value'), a.amount('share')),
      ],
      total: json.amount('total'),
      unpriced: json.integer('unpriced'),
      bankLinked: json.boolean('bankLinked'),
    );
  }

  final String currency;
  final List<Position> positions;
  final Position? cash;
  final List<Allocation> allocation;
  final String total;
  final int unpriced;
  final bool bankLinked;

  List<Position> get all => [...positions, if (cash case final Position line) line];
}

final class InvestmentEntry {
  const InvestmentEntry({
    required this.id,
    required this.kind,
    required this.date,
    required this.quantity,
    required this.source,
    this.opening = false,
  });

  factory InvestmentEntry.fromJson(JsonMap json) => InvestmentEntry(
    id: json.string('id'),
    kind: _oneOf(json, 'kind', const ['BOUGHT', 'SOLD']),
    date: _day(json, 'date'),
    quantity: _shares(json, 'quantity'),
    source: _oneOf(json, 'source', const ['MANUAL', 'BANK']),
    // A server a release behind sends none: every entry then reads as before.
    opening: json.booleanOr('opening', fallback: false),
  );

  final String id;
  final String kind;
  final String date;
  final String quantity;
  final String source;

  /// The entry the holding was created with: "Owned before {date}", never a purchase (#90).
  final bool opening;
}

final class InvestmentEntryPage {
  const InvestmentEntryPage(this.content);

  factory InvestmentEntryPage.fromJson(JsonMap json) =>
      InvestmentEntryPage([for (final e in json.objects('content')) InvestmentEntry.fromJson(e)]);

  final List<InvestmentEntry> content;
}

/// `GET /api/security-prices`: whether the opt-in feed is on. Never the key.
final class SecurityPrices {
  const SecurityPrices({required this.enabled, required this.configured, required this.source});

  factory SecurityPrices.fromJson(JsonMap json) => SecurityPrices(
    enabled: json.boolean('enabled'),
    configured: json.boolean('configured'),
    source: json.string('source'),
  );

  final bool enabled;
  final bool configured;
  final String source;
}

/// Shares as typed: above zero, up to eight places. Cash: up to two.
bool validShares(String text, {bool cash = false}) {
  final trimmed = text.trim();
  final pattern = cash ? RegExp(r'^\d{1,9}(\.\d{1,2})?$') : RegExp(r'^\d{1,9}(\.\d{1,8})?$');
  return pattern.hasMatch(trimmed) && !RegExp(r'^0*(\.0*)?$').hasMatch(trimmed);
}

/// A price per share as typed: above zero, below a million, up to four places.
bool validPrice(String text) {
  final trimmed = text.trim();
  return RegExp(r'^\d{1,6}(\.\d{1,4})?$').hasMatch(trimmed) &&
      !RegExp(r'^0*(\.0*)?$').hasMatch(trimmed);
}

/// A ticker as typed: 1-15 letters, digits, dots and dashes. The server checks it again.
bool validTicker(String text) => RegExp(r'^[A-Za-z0-9][A-Za-z0-9.\-]{0,14}$').hasMatch(text.trim());
