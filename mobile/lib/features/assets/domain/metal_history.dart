import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:decimal/decimal.dart';

/// The shapes `GET /api/assets/metals/history` and the `metal-entries` routes send (assets.md,
/// *Value history*). **Every amount and quantity is a string**, checked at the boundary and never
/// a `double`; instants and days are the server's strings.

/// The span asked for: its wire value is the `range` query parameter.
enum MetalRange {
  week('1w'),
  month('1m'),
  threeMonths('3m'),
  year('1y'),
  all('all');

  MetalRange(this.wire);

  final String wire;
}

/// How densely the server thinned the answer: one value for the whole of it.
enum MetalResolution {
  readings('readings'),
  fourHourly('four-hourly'),
  daily('daily'),
  weekly('weekly'),
  monthly('monthly');

  MetalResolution(this.wire);

  final String wire;

  static MetalResolution parse(String wire) {
    for (final value in values) {
      if (value.wire == wire) return value;
    }
    throw const UnexpectedJson('resolution is unknown');
  }
}

/// One reading: its own instant (ISO 8601, UTC) and the value of what was held then.
final class MetalPoint {
  const MetalPoint({required this.at, required this.value});

  factory MetalPoint.fromJson(JsonMap json) {
    final at = json.string('at');
    if (DateTime.tryParse(at) == null || at.length < 10) {
      throw const UnexpectedJson('at is not an instant');
    }
    return MetalPoint(at: at, value: json.amount('value'));
  }

  final String at;
  final String value;

  /// `YYYY-MM-DD`, the date part of [at]: what an axis writes.
  String get day => at.substring(0, 10);
}

/// One metal's line, oldest first. Empty for a metal held with no stored price.
final class MetalSeries {
  const MetalSeries({required this.metal, required this.points});

  factory MetalSeries.fromJson(JsonMap json) {
    final metal = json.string('metal');
    // A metal a newer server adds is not drawn rather than refused.
    return MetalSeries(
      metal: metal,
      points: [for (final p in json.objects('points')) MetalPoint.fromJson(p)],
    );
  }

  final String metal;
  final List<MetalPoint> points;

  bool get isKnown => metals.contains(metal);
}

final class MetalHistory {
  const MetalHistory({
    required this.resolution,
    required this.livePrices,
    required this.currency,
    required this.series,
  });

  factory MetalHistory.fromJson(JsonMap json) => MetalHistory(
    resolution: MetalResolution.parse(json.string('resolution')),
    livePrices: json.boolean('livePrices'),
    currency: json.string('currency'),
    series: [
      for (final s in json.objects('series'))
        if (metals.contains(s.string('metal'))) MetalSeries.fromJson(s),
    ],
  );

  final MetalResolution resolution;

  /// False when the administrator has live prices off: only the stored daily prices were used.
  final bool livePrices;

  /// The spot price's currency, not the household's.
  final String currency;
  final List<MetalSeries> series;
}

/// One metal's row beside its chart: what it is worth now and how far it moved over the range.
final class MetalChange {
  const MetalChange({required this.metal, required this.now, required this.change});

  final String metal;

  /// The last point's value, or null with no price.
  final String? now;

  /// Last less first, or null with fewer than two points.
  final String? change;
}

/// Every metal's [MetalChange], and the total of them.
final class MetalFigures {
  const MetalFigures({required this.rows, required this.totalNow, required this.totalChange});

  final List<MetalChange> rows;
  final String? totalNow;
  final String? totalChange;
}

String _wire(Decimal amount) => amount.toStringAsFixed(4);

/// Per-metal change over the range, and the total of the changes.
///
/// **Display arithmetic on the server's figures** (ADR-0022): the difference of two of its points
/// and the sum of those differences, in [Decimal] and never a `double`. The total's `now` is the
/// sum of every metal's last value.
MetalFigures metalFigures(List<MetalSeries> series) {
  final rows = [
    for (final line in series)
      MetalChange(
        metal: line.metal,
        now: line.points.isEmpty ? null : line.points.last.value,
        change: line.points.length < 2
            ? null
            : _wire(
                parseWireAmount(line.points.last.value) - parseWireAmount(line.points.first.value),
              ),
      ),
  ];
  Decimal sum(Iterable<String> amounts) =>
      amounts.fold(Decimal.zero, (total, a) => total + parseWireAmount(a));
  final nows = [
    for (final r in rows)
      if (r.now != null) r.now!,
  ];
  final moves = [
    for (final r in rows)
      if (r.change != null) r.change!,
  ];
  return MetalFigures(
    rows: rows,
    totalNow: nows.isEmpty ? null : _wire(sum(nows)),
    totalChange: moves.isEmpty ? null : _wire(sum(moves)),
  );
}

/// Bought or sold.
enum MetalEntryKind {
  bought('BOUGHT'),
  sold('SOLD');

  MetalEntryKind(this.wire);

  final String wire;

  static MetalEntryKind parse(String wire) {
    for (final value in values) {
      if (value.wire == wire) return value;
    }
    throw const UnexpectedJson('kind is unknown');
  }
}

final RegExp _quantity = RegExp(r'^[0-9]{1,15}(\.[0-9]{1,6})?$');

/// One dated Bought or Sold entry. Never edited: a wrong one is deleted and entered again.
final class MetalEntry {
  const MetalEntry({
    required this.id,
    required this.kind,
    required this.date,
    required this.quantity,
    this.amount,
    this.transactionId,
    this.accountId,
    this.opening = false,
    this.costBasis,
    this.gain,
  });

  factory MetalEntry.fromJson(JsonMap json) {
    final quantity = json.string('quantity');
    if (!_quantity.hasMatch(quantity)) throw const UnexpectedJson('quantity is not a decimal');
    final date = json.string('date');
    try {
      CalendarDate.parse(date);
    } on FormatException {
      throw const UnexpectedJson('date is not a day');
    }
    return MetalEntry(
      id: json.string('id'),
      kind: MetalEntryKind.parse(json.string('kind')),
      date: date,
      quantity: quantity,
      // The #103 fields: an older server sends none, and an entry then has no price and no account.
      amount: json.amountOrNull('amount'),
      transactionId: json.stringOrNull('transactionId'),
      accountId: json.stringOrNull('accountId'),
      opening: json.booleanOr('opening', fallback: false),
      costBasis: json.amountOrNull('costBasis'),
      gain: json.amountOrNull('gain'),
    );
  }

  final String id;
  final MetalEntryKind kind;

  /// `YYYY-MM-DD`.
  final String date;
  final String quantity;

  /// What was paid or received, the server's string; null with no price.
  final String? amount;

  /// The transaction this entry recorded and the account it is in; null when no money moved.
  final String? transactionId;
  final String? accountId;

  /// The entry the holding was created with: shown as *Owned before {date}*, not as a purchase.
  final bool opening;

  /// On a sale whose average cost is known: that cost and the gain (negative: a loss). Information
  /// only, the server's figures; null when unknown.
  final String? costBasis;
  final String? gain;

  /// Whether this entry put money in or took it out of an account.
  bool get movedMoney => transactionId != null;
}

final class MetalEntryPage {
  const MetalEntryPage({required this.content});

  factory MetalEntryPage.fromJson(JsonMap json) =>
      MetalEntryPage(content: [for (final e in json.objects('content')) MetalEntry.fromJson(e)]);

  /// Newest first, in the server's order.
  final List<MetalEntry> content;
}

/// Whether [typed] is a weight the server will take: above zero, up to six decimals. The server
/// is the check; this saves a round trip. Kept as the text, never parsed to a `double`.
bool isTypedQuantity(String typed) {
  final text = typed.trim();
  return _quantity.hasMatch(text) && RegExp('[1-9]').hasMatch(text);
}

/// The body of `POST /api/assets/{id}/metal-entries`: the quantity as the string typed.
///
/// [amount] and [fromAccountId] are **Add more** with money (#103): a Bought only, sent only when
/// the server has them, and never an account without an amount.
Map<String, Object?> metalEntryBody({
  required MetalEntryKind kind,
  required CalendarDate date,
  required String quantity,
  String? amount,
  String? fromAccountId,
}) {
  final paid = (amount ?? '').trim();
  return {
    'kind': kind.wire,
    'date': date.iso,
    'quantity': quantity.trim(),
    if (paid.isNotEmpty) ...{'amount': paid, 'fromAccountId': ?fromAccountId},
  };
}
