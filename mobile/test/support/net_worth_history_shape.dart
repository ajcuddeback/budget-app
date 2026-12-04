import 'fixture_server.dart';

/// `GET /api/net-worth/history` as the demo household would see it on 20 August 2026, **written by
/// hand** (see [FixtureServer.history]): a *shape* fixture, not a claim about the backend's
/// arithmetic. Amounts are integer cents written to the server's four decimals, as strings.
///
/// History starts 210 days before today (22 January 2026), when the car loan's balance was first
/// recorded. It ends on the demo's net worth today, 2071.58, which `/api/net-worth` also says.

const int _todayCents = 207158;
const int _startsDaysAgo = 210;
const int _accountsCents = 234000;
const int _debtsCents = 2648000;

/// The demo's today, as a UTC date.
final DateTime shapeToday = DateTime.utc(2026, 8, 20);

String cents(int value) {
  final sign = value < 0 ? '-' : '';
  final abs = value.abs();
  return '$sign${abs ~/ 100}.${(abs % 100).toString().padLeft(2, '0')}00';
}

String _iso(DateTime d) =>
    '${d.year.toString().padLeft(4, '0')}-${d.month.toString().padLeft(2, '0')}-'
    '${d.day.toString().padLeft(2, '0')}';

/// Net worth in cents, [daysAgo] days before today: a steady climb, or — [crossesZero] — a steeper
/// one that is below zero until about 86 days ago.
int shapeNetWorthCents(int daysAgo, {required bool crossesZero}) =>
    _todayCents - daysAgo * (crossesZero ? 2400 : 700);

Map<String, Object?> _point(int daysAgo, {required bool crossesZero}) {
  final netWorth = shapeNetWorthCents(daysAgo, crossesZero: crossesZero);
  return {
    'day': _iso(shapeToday.subtract(Duration(days: daysAgo))),
    'netWorth': cents(netWorth),
    'assets': cents(netWorth - _accountsCents + _debtsCents),
    'accounts': cents(_accountsCents),
    'debts': cents(_debtsCents),
  };
}

/// The answer for `range`: `3m` is the last 92 days, `1y` and `all` reach back to the start, and
/// `all` is each month's last point plus today. [onlyToday] is a household whose history starts
/// today: one point.
HistoryAnswer Function(String range) historyShape({
  bool crossesZero = false,
  bool onlyToday = false,
}) => (range) {
  final wanted = range == '3m' ? 92 : _startsDaysAgo;
  final oldest = onlyToday ? 0 : wanted;
  final points = <Map<String, Object?>>[];
  for (var ago = oldest; ago >= 0; ago--) {
    final day = shapeToday.subtract(Duration(days: ago));
    final nextDay = shapeToday.subtract(Duration(days: ago - 1));
    final lastOfMonth = nextDay.month != day.month;
    if (range != 'all' || lastOfMonth || ago == 0) {
      points.add(_point(ago, crossesZero: crossesZero));
    }
  }
  return (
    status: 200,
    body: {
      'currency': 'USD',
      'startsOn': _iso(shapeToday.subtract(Duration(days: onlyToday ? 0 : _startsDaysAgo))),
      'startsWith': {'part': 'DEBT', 'name': 'Car loan'},
      'points': points,
      'parts': <Object?>[],
    },
  );
};
