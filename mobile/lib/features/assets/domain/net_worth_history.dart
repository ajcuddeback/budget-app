import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/shared/figures.dart';

/// The shapes `GET /api/net-worth/history` sends (net-worth-history.md, API). **Every amount is a
/// string**, checked at the boundary and never parsed into a number except to place a point on a
/// chart; every day is an ISO date, kept as the server's string.

/// The span the history is asked for: its wire value is the `range` query parameter.
enum HistoryRange {
  threeMonths('3m', 3),
  oneYear('1y', 12),
  all('all', 0);

  HistoryRange(this.wire, this.months);

  final String wire;

  /// How many calendar months back the range reaches; zero for [all].
  final int months;
}

/// One day: net worth and its three parts, as the server computed them.
final class HistoryPoint {
  const HistoryPoint({
    required this.day,
    required this.netWorth,
    required this.assets,
    required this.accounts,
    required this.debts,
  });

  factory HistoryPoint.fromJson(JsonMap json) => HistoryPoint(
    day: json.isoDay('day'),
    netWorth: json.amount('netWorth'),
    assets: json.amount('assets'),
    accounts: json.amount('accounts'),
    debts: json.amount('debts'),
  );

  /// `YYYY-MM-DD`.
  final String day;
  final String netWorth;
  final String assets;
  final String accounts;
  final String debts;

  /// `YYYY-MM`, the month this day falls in.
  String get month => day.substring(0, 7);
}

/// The item whose first record sets where history starts: an `ASSET`, `ACCOUNT` or `DEBT`.
final class HistoryStart {
  const HistoryStart({required this.part, required this.name});

  factory HistoryStart.fromJson(JsonMap json) =>
      HistoryStart(part: json.string('part'), name: json.string('name'));

  final String part;
  final String name;

  bool get isAsset => part == 'ASSET';
}

/// One slice of today's breakdown by type.
final class HistoryPart {
  const HistoryPart({required this.part, required this.type, required this.amount});

  factory HistoryPart.fromJson(JsonMap json) => HistoryPart(
    part: json.string('part'),
    type: json.string('type'),
    amount: json.amount('amount'),
  );

  final String part;
  final String type;
  final String amount;
}

/// `GET /api/net-worth/history?range=`.
final class NetWorthHistory {
  const NetWorthHistory({
    required this.currency,
    required this.startsOn,
    required this.startsWith,
    required this.points,
    required this.parts,
    this.change,
  });

  factory NetWorthHistory.fromJson(JsonMap json) => NetWorthHistory(
    currency: json.string('currency'),
    startsOn: json.isoDayOrNull('startsOn'),
    startsWith: json.objectOrNull('startsWith') == null
        ? null
        : HistoryStart.fromJson(json.object('startsWith')),
    points: [for (final p in json.objects('points')) HistoryPoint.fromJson(p)],
    parts: json['parts'] == null
        ? const []
        : [for (final p in json.objects('parts')) HistoryPart.fromJson(p)],
    change: json.amountOrNull('change'),
  );

  final String currency;

  /// The first day every part could be rebuilt, or null.
  final String? startsOn;
  final HistoryStart? startsWith;

  /// Oldest first. A day before the start is absent, not zero.
  final List<HistoryPoint> points;

  /// The breakdown of the last point only.
  final List<HistoryPart> parts;

  /// The last point less the first, worked out by the server (API gap 8). Absent from every server
  /// so far; the screen then says what the first point was instead.
  final String? change;

  /// Fewer than two points: there is no line yet.
  bool get isEmpty => points.length < 2;

  /// Each month's last point, oldest first: what the list under the chart shows.
  List<HistoryPoint> get monthEnds {
    final ends = <HistoryPoint>[];
    for (final point in points) {
      if (ends.isNotEmpty && ends.last.month == point.month) {
        ends[ends.length - 1] = point;
      } else {
        ends.add(point);
      }
    }
    return ends;
  }
}

/// The line under the hero's figure (#180): [HeroLineKind.up] or [HeroLineKind.down] by the size
/// of the server's `change` since the first point's day, or, without it, [HeroLineKind.was] with
/// the first point's own figure. The first point's day is where the line starts.
enum HeroLineKind { up, down, was }

typedef HeroLine = ({HeroLineKind kind, String amount, String day});

/// Null with no point. A sign read off the string, never arithmetic.
HeroLine? heroLine(NetWorthHistory history) {
  if (history.points.isEmpty) return null;
  final first = history.points.first;
  final change = history.change;
  if (change == null) return (kind: HeroLineKind.was, amount: first.netWorth, day: first.day);
  final down = change.startsWith('-');
  return (
    kind: down ? HeroLineKind.down : HeroLineKind.up,
    amount: down ? change.substring(1) : change,
    day: first.day,
  );
}

extension HistoryFigures on JsonMap {
  /// A `YYYY-MM-DD` day. A malformed one is refused at the boundary.
  String isoDay(String key) {
    final value = isoDayOrNull(key);
    if (value == null) throw UnexpectedJson('$key is not a day');
    return value;
  }

  String? isoDayOrNull(String key) {
    final value = stringOrNull(key);
    if (value == null) return null;
    try {
      CalendarDate.parse(value);
    } on FormatException {
      throw UnexpectedJson('$key is not a day');
    }
    return value;
  }
}
