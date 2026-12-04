import 'package:decimal/decimal.dart';

import 'fixture_server.dart';
import 'net_worth_history_shape.dart' show cents, shapeToday;

/// `GET /api/assets/metals/history` and the `metal-entries` routes as the demo household would see
/// them on 20 August 2026, **written by hand** (see [FixtureServer.metalHistory]): *shape*
/// fixtures, not claims about the backend's arithmetic. Amounts are integer cents written to the
/// server's four decimals, as strings.
///
/// Gold ends on the demo's gold holding today, 5511.58, which `/api/assets` also says.

const int goldTodayCents = 551158;
const int silverTodayCents = 81240;

/// A reading [back] steps before today at noon UTC, one step being [stepHours] hours.
String _at(int back, int stepHours) => shapeToday
    .add(const Duration(hours: 12))
    .subtract(Duration(hours: back * stepHours))
    .toIso8601String()
    .replaceFirst('.000', '');

Map<String, Object?> _point(int back, int stepHours, int todayCents, int slopeCents, int wobble) {
  final value = todayCents - back * slopeCents + ((back * 37) % 11) * wobble;
  return {'at': _at(back, stepHours), 'value': cents(value)};
}

/// The answer for `range`. `1w` is every reading (six-hourly here), `1m` a point a day, `3m` and
/// `1y` daily, `all` weekly. [silver] adds a second metal; [unpriced] adds platinum, held with no
/// stored price; [onlyToday] has fewer than two points everywhere; [livePrices] is the
/// administrator's switch; [empty] has no series at all.
HistoryAnswer Function(String range) metalHistoryShape({
  bool silver = true,
  bool unpriced = false,
  bool onlyToday = false,
  bool livePrices = true,
  bool empty = false,
}) => (range) {
  final (resolution, count, step) = switch (range) {
    '1w' => ('readings', 28, 6),
    '1m' => ('daily', 30, 24),
    '3m' => ('daily', 92, 24),
    '1y' => ('daily', 365, 24),
    _ => ('weekly', 52, 24 * 7),
  };
  final live = livePrices || range != '1w';
  final last = onlyToday ? 0 : count - 1;
  List<Map<String, Object?>> line(int today, int slope, int wobble) => [
    for (var back = last; back >= 0; back--) _point(back, step, today, slope, wobble),
  ];
  return (
    status: 200,
    body: {
      'resolution': live ? resolution : (range == 'all' ? 'weekly' : 'daily'),
      'livePrices': livePrices,
      'currency': 'USD',
      'series': empty
          ? <Object?>[]
          : [
              {'metal': 'GOLD', 'points': line(goldTodayCents, 90, 70)},
              if (silver) {'metal': 'SILVER', 'points': line(silverTodayCents, -12, 30)},
              if (unpriced) {'metal': 'PLATINUM', 'points': <Object?>[]},
            ],
    },
  );
};

/// The gold holding's entries and the server's arithmetic over them, kept just far enough for a
/// widget test to read what was sent and see the list and holding move: newest first, the holding
/// the sum of Bought less Sold. It validates nothing a test is not about; [refuseNext] is the
/// server's refusal of the next write.
final class MetalEntriesFake {
  MetalEntriesFake({this.assetId = 'ast-0002', this.canWrite = true}) {
    entries = [
      _entry('ent-0003', 'SOLD', '2026-07-01', '10.000000'),
      _entry('ent-0002', 'BOUGHT', '2026-05-12', '40.000000'),
      _entry('ent-0001', 'BOUGHT', '2026-01-15', '49.880000'),
    ];
  }

  final String assetId;
  final bool canWrite;
  late List<Map<String, Object?>> entries;
  String holding = '79.880000';

  /// Answered once, to the next write.
  HistoryAnswer? refuseNext;

  /// The JSON body of every write received, in order.
  final List<Object?> bodies = [];
  int _next = 4;

  static Map<String, Object?> _entry(String id, String kind, String date, String quantity) => {
    'id': id,
    'kind': kind,
    'date': date,
    'quantity': quantity,
    'createdAt': '2026-08-01T09:00:00Z',
  };

  Decimal _signed(Map<String, Object?> e) {
    final q = Decimal.parse(e['quantity']! as String);
    return e['kind'] == 'SOLD' ? -q : q;
  }

  String _say(Decimal d) => d.toStringAsFixed(6);

  HistoryAnswer answer(String method, String id, String? entryId, Object? body) {
    if (id != assetId) return (status: 404, body: {'code': 'not-found'});
    if (method == 'GET') {
      return (
        status: 200,
        body: {
          'content': entries,
          'totalElements': entries.length,
          'totalPages': 1,
          'number': 0,
          'size': 200,
        },
      );
    }
    bodies.add(body);
    if (!canWrite) return (status: 403, body: {'code': 'forbidden'});
    final refusal = refuseNext;
    if (refusal != null) {
      refuseNext = null;
      return refusal;
    }
    if (method == 'POST') {
      final b = body! as Map<String, Object?>;
      final added = _entry(
        'ent-${(_next++).toString().padLeft(4, '0')}',
        b['kind']! as String,
        b['date']! as String,
        (b['quantity']! as String).contains('.')
            ? b['quantity']! as String
            : '${b['quantity']}.000000',
      );
      entries = [added, ...entries]
        ..sort((a, b) => (b['date']! as String).compareTo(a['date']! as String));
      holding = _say(Decimal.parse(holding) + _signed(added));
      return (status: 201, body: {...added, 'holdingQuantity': holding});
    }
    final gone = entries.firstWhere((e) => e['id'] == entryId);
    entries = [
      for (final e in entries)
        if (e != gone) e,
    ];
    holding = _say(Decimal.parse(holding) - _signed(gone));
    return (status: 204, body: null);
  }

  /// The asset list with the holding's quantity as this fake now has it.
  Object? patchAssets(String path, Object? body) {
    if (path != '/api/assets' || body is! Map<String, Object?>) return null;
    return {
      ...body,
      'content': [
        for (final a in body['content']! as List<Object?>)
          if (a is Map<String, Object?> && a['id'] == assetId) {...a, 'quantity': holding} else a,
      ],
    };
  }

  void installOn(FixtureServer server) {
    server
      ..metalEntries = answer
      ..transform = patchAssets;
  }
}
