import 'fixture_server.dart';
import 'net_worth_history_shape.dart' show cents, shapeToday;

/// `GET /api/debt-plan/history` and a debt's kept balances as the demo household would see them on
/// 20 August 2026, **written by hand** (see [FixtureServer.planHistory]): a *shape* fixture, not a
/// claim about the backend's arithmetic — the twin of the web's `debt-plan-history.ts`. Amounts are
/// integer cents written to the server's four decimals, as strings.
///
/// The line ends on the demo plan's total owed today, 26480.00 (`/api/debt-plan` says the same),
/// and starts 201 days earlier, 1 February 2026. It carries one plan change and one paid-off
/// milestone so both marker kinds render.

const int _todayCents = 2648000;
const int _perDayCents = 2330;
const int _startsDaysAgo = 201;

String _iso(DateTime d) =>
    '${d.year.toString().padLeft(4, '0')}-${d.month.toString().padLeft(2, '0')}-'
    '${d.day.toString().padLeft(2, '0')}';

DateTime _ago(int days) => shapeToday.subtract(Duration(days: days));

/// The answer for `range`: `1y` is every day back to the start, `all` is each month's last day, the
/// start and today. [extraPaidMonths] puts that many more passed months before the first, to
/// exercise the twelve-month cap; [empty] is a household with no plan history yet.
HistoryAnswer Function(String range) planHistoryShape({
  int extraPaidMonths = 0,
  bool empty = false,
  String currency = 'USD',
}) => (range) {
  if (empty) {
    return (
      status: 200,
      body: {
        'currency': currency,
        'startsOn': null,
        'startsWith': null,
        'points': <Object?>[],
        'milestones': <Object?>[],
        'paidByMonth': <Object?>[],
      },
    );
  }
  const oldest = _startsDaysAgo;
  final points = <Map<String, Object?>>[];
  for (var ago = oldest; ago >= 0; ago--) {
    final day = _ago(ago);
    final lastOfMonth = _ago(ago - 1).month != day.month;
    if (range == '1y' || lastOfMonth || ago == 0 || ago == oldest) {
      points.add({'day': _iso(day), 'balance': cents(_todayCents + ago * _perDayCents)});
    }
  }
  // Whole calendar months from the start's, the month in progress left out.
  final first = _ago(oldest);
  final paid = <Map<String, Object?>>[];
  for (var back = extraPaidMonths; back > 0; back--) {
    final month = DateTime.utc(first.year, first.month - back);
    paid.add({'month': _iso(month).substring(0, 7), 'paid': cents(64000)});
  }
  for (
    var month = DateTime.utc(first.year, first.month);
    month.isBefore(DateTime.utc(shapeToday.year, shapeToday.month));
    month = DateTime.utc(month.year, month.month + 1)
  ) {
    paid.add({'month': _iso(month).substring(0, 7), 'paid': cents(64500 + paid.length * 2500)});
  }
  return (
    status: 200,
    body: {
      'currency': currency,
      'startsOn': _iso(first),
      'startsWith': {'part': 'DEBT', 'name': 'Visa'},
      'points': points,
      'milestones': [
        {
          'day': _iso(_ago(127)),
          'kind': 'PLAN_CHANGED',
          'debtName': null,
          'strategy': 'SNOWBALL',
          'monthlyAmount': '745.0000',
          'previousStrategy': 'AVALANCHE',
          'previousMonthlyAmount': '645.0000',
        },
        {
          'day': _iso(_ago(61)),
          'kind': 'PAID_OFF',
          'debtName': 'Store card',
          'strategy': null,
          'monthlyAmount': null,
          'previousStrategy': null,
          'previousMonthlyAmount': null,
        },
      ],
      'paidByMonth': paid,
    },
  );
};

Map<String, Object?> keptBalance(
  String id,
  String date,
  String balance, {
  String source = 'PAST_STATEMENT',
  bool removable = true,
}) => {'id': id, 'date': date, 'balance': balance, 'source': source, 'removable': removable};

/// The Visa's kept balances, newest first: its current anchor and two old statements.
List<Map<String, Object?>> demoKept() => [
  keptBalance('anc-0003', '2026-08-20', '6180.0000', source: 'CONFIRMATION', removable: false),
  keptBalance('anc-0002', '2026-03-31', '6410.0000'),
  keptBalance('anc-0001', '2026-01-31', '6720.5000'),
];

HistoryAnswer pageOf(List<Map<String, Object?>> kept) => (
  status: 200,
  body: {'content': kept, 'page': 0, 'size': 50, 'totalElements': kept.length, 'totalPages': 1},
);
