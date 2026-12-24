import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/shared/figures.dart';

/// The shapes the value-history routes send (assets.md, *Value history (#102)*): a non-metal
/// asset's dated value entries, and its value over time. **Every amount is a string**, checked at
/// the boundary and never a `double`; a day is `YYYY-MM-DD`.

/// The kinds that keep dated values: everything but metals, which have Bought and Sold entries.
const List<String> valueKinds = ['PROPERTY', 'VEHICLE', 'OTHER'];

void _checkDay(String day, String what) {
  try {
    CalendarDate.parse(day);
  } on FormatException {
    throw UnexpectedJson('$what is not a day');
  }
}

/// One dated value. Never edited: a wrong one is deleted and entered again.
final class ValueEntry {
  const ValueEntry({
    required this.id,
    required this.value,
    required this.currency,
    required this.date,
    required this.source,
  });

  factory ValueEntry.fromJson(JsonMap json) {
    final date = json.string('date');
    _checkDay(date, 'date');
    return ValueEntry(
      id: json.string('id'),
      value: json.amount('value'),
      currency: json.string('currency'),
      date: date,
      source: json.string('source'),
    );
  }

  final String id;
  final String value;
  final String currency;

  /// `YYYY-MM-DD`.
  final String date;

  /// `MANUAL` for a value a member typed; anything else is a source a newer server adds.
  final String source;
}

final class ValueEntryPage {
  const ValueEntryPage({required this.content});

  factory ValueEntryPage.fromJson(JsonMap json) =>
      ValueEntryPage(content: [for (final e in json.objects('content')) ValueEntry.fromJson(e)]);

  /// Newest first, in the server's order.
  final List<ValueEntry> content;
}

/// The body of `POST /api/assets/{id}/value-entries`: the value as the string typed.
Map<String, Object?> valueEntryBody({required CalendarDate date, required String value}) => {
  'date': date.iso,
  'value': value.trim(),
};

/// One point of a step line: the value that holds from [day] until the next point.
final class ValuePoint {
  const ValuePoint({required this.day, required this.value});

  factory ValuePoint.fromJson(JsonMap json) {
    final day = json.string('day');
    _checkDay(day, 'day');
    return ValuePoint(day: day, value: json.amount('value'));
  }

  final String day;
  final String value;
}

List<ValuePoint> _points(JsonMap json, String key) => [
  for (final p in json.objects(key)) ValuePoint.fromJson(p),
];

/// One asset's line, oldest first. A value is a step: it holds until the next point. The answer of
/// `GET /api/assets/{id}/value-history` has the same shape.
final class AssetValueSeries {
  const AssetValueSeries({
    required this.assetId,
    required this.name,
    required this.kind,
    required this.currency,
    required this.points,
  });

  factory AssetValueSeries.fromJson(JsonMap json) => AssetValueSeries(
    assetId: json.string('assetId'),
    name: json.string('name'),
    kind: json.string('kind'),
    currency: json.string('currency'),
    points: _points(json, 'points'),
  );

  final String assetId;
  final String name;
  final String kind;
  final String currency;
  final List<ValuePoint> points;
}

/// `GET /api/assets/values/history?kind=`: a kind's lines and their [total] in [currency] (the
/// household's), which leaves out an asset in another currency.
final class KindValueHistory {
  const KindValueHistory({
    required this.kind,
    required this.currency,
    required this.total,
    required this.series,
  });

  factory KindValueHistory.fromJson(JsonMap json) => KindValueHistory(
    kind: json.string('kind'),
    currency: json.string('currency'),
    total: _points(json, 'total'),
    series: [for (final s in json.objects('series')) AssetValueSeries.fromJson(s)],
  );

  final String kind;
  final String currency;
  final List<ValuePoint> total;
  final List<AssetValueSeries> series;
}

/// [points] drawn as steps: before each later point, one more at its day holding the value
/// before it, so the chart's straight segments run flat and then rise or fall on the day the
/// value changed. Every figure is one of the server's own strings, never computed.
List<ValuePoint> stepPoints(List<ValuePoint> points) {
  final steps = <ValuePoint>[];
  for (final point in points) {
    // A step only where the value changes: the same value on a later day is already flat.
    if (steps.isNotEmpty && steps.last.day != point.day && steps.last.value != point.value) {
      steps.add(ValuePoint(day: point.day, value: steps.last.value));
    }
    steps.add(point);
  }
  return steps;
}

/// The Assets screen's tabs in the order they are shown.
const List<String> assetTabKinds = ['PRECIOUS_METAL', 'PROPERTY', 'VEHICLE', 'INVESTMENT', 'OTHER'];

/// The word a tab carries in `?tab=`.
String assetTabName(String kind) => switch (kind) {
  'PRECIOUS_METAL' => 'metals',
  'PROPERTY' => 'property',
  'VEHICLE' => 'vehicles',
  'INVESTMENT' => 'investments',
  _ => 'other',
};

String? assetTabKindNamed(String? name) {
  for (final kind in assetTabKinds) {
    if (assetTabName(kind) == name) return kind;
  }
  return null;
}

/// The kinds [assets] holds, in tab order: Metals, Property, Vehicles, Other.
List<String> heldKinds(List<Asset> assets) => [
  for (final kind in assetTabKinds)
    if (assets.any((a) => a.kind == kind)) kind,
];
