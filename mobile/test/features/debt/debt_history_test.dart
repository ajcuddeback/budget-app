import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/history.dart';
import 'package:budget_owl/features/debt/domain/history_view.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:budget_owl/l10n/message_lookup.g.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';

/// The Actual line, the Today marker and the plan's milestones, composed exactly as the web's
/// `debt-history.spec.ts` composes them (#73) — and the old statement's own rules. English, with the
/// parameters filled in, so a test reads what the household would.
void main() {
  final l = AppLocalizationsEn();
  final f = Formats(
    money: (wire, currency) => '\$$wire',
    month: (wire) => 'm:$wire',
    rate: (wire) => '$wire%',
    date: (date) => 'd:${date.iso}',
    count: (n) => '$n',
    message: (said) => lookupMessage(l, said.key, said.params)!,
  );

  PlanHistory history({List<PlanHistoryPoint>? points, String? startsOn = '2026-06-30'}) =>
      PlanHistory(
        currency: 'USD',
        startsOn: startsOn,
        startsWith: const PlanStart(part: 'PLAN', name: null),
        points:
            points ??
            const [
              PlanHistoryPoint(day: '2026-06-30', balance: '28000.0000'),
              PlanHistoryPoint(day: '2026-12-02', balance: '26480.0000'),
            ],
        milestones: const [],
        paidByMonth: const [
          PlanMonthPaid(month: '2026-10', paid: '645.0000'),
          PlanMonthPaid(month: '2026-11', paid: '700.0000'),
        ],
      );

  PlanMilestone changed({
    String? strategy = 'AVALANCHE',
    String? previousStrategy = 'AVALANCHE',
    String? monthlyAmount = '645.0000',
    String? previousMonthlyAmount = '645.0000',
    PlanMilestoneKind kind = PlanMilestoneKind.planChanged,
    String? debtName,
    String day = '2026-09-01',
  }) => PlanMilestone(
    day: day,
    kind: kind,
    debtName: debtName,
    strategy: strategy,
    monthlyAmount: monthlyAmount,
    previousStrategy: previousStrategy,
    previousMonthlyAmount: previousMonthlyAmount,
  );

  List<(String, String, String)> placed(List<ChartPoint> points) => [
    for (final p in points) (p.month, p.day!, p.amount),
  ];

  group('reading the history', () {
    test('keeps every amount a string and every day a day', () {
      final read = PlanHistory.fromJson({
        'currency': 'USD',
        'startsOn': '2026-06-30',
        'startsWith': {'part': 'DEBT', 'name': 'Visa'},
        'points': [
          {'day': '2026-06-30', 'balance': '28000.0000'},
          {'day': '2026-12-02', 'balance': '26480.0000'},
        ],
        'milestones': [
          {
            'day': '2026-09-01',
            'kind': 'PLAN_CHANGED',
            'debtName': null,
            'strategy': 'SNOWBALL',
            'monthlyAmount': '745.0000',
            'previousStrategy': 'AVALANCHE',
            'previousMonthlyAmount': '645.0000',
          },
          {'day': '2026-10-01', 'kind': 'FUTURE_KIND'},
        ],
        'paidByMonth': [
          {'month': '2026-10', 'paid': '645.0000'},
        ],
      });

      expect(read.points.last.balance, '26480.0000');
      expect(read.startsWith!.isDebt, isTrue);
      expect(read.milestones.first.kind, PlanMilestoneKind.planChanged);
      expect(read.milestones.last.kind, PlanMilestoneKind.other, reason: 'a newer server kind');
      expect(read.hasActualLine, isTrue);
    });

    test('refuses an amount that is not one, and a day that is not a day', () {
      JsonMap body({String balance = '1.0000', String day = '2026-06-30'}) => {
        'currency': 'USD',
        'startsOn': day,
        'startsWith': null,
        'points': [
          {'day': day, 'balance': balance},
        ],
        'milestones': <Object?>[],
        'paidByMonth': <Object?>[],
      };

      expect(() => PlanHistory.fromJson(body(balance: '1e3')), throwsA(isA<UnexpectedJson>()));
      expect(() => PlanHistory.fromJson(body(day: '2026-02-30')), throwsA(isA<UnexpectedJson>()));
    });

    test('an empty history has no line', () {
      final none = PlanHistory.fromJson({
        'currency': 'USD',
        'startsOn': null,
        'startsWith': null,
        'points': <Object?>[],
        'milestones': <Object?>[],
        'paidByMonth': <Object?>[],
      });

      expect(none.hasActualLine, isFalse);
      expect(actualSeries(none, f), isNull);
    });

    test("a kept balance carries the server's own word on whether it can be removed", () {
      final page = KeptBalancePage.fromJson({
        'content': [
          {
            'id': 'a3',
            'date': '2026-08-20',
            'balance': '6180.0000',
            'source': 'CONFIRMATION',
            'removable': false,
          },
          {
            'id': 'a2',
            'date': '2026-07-31',
            'balance': '6410.0000',
            'source': 'PAST_STATEMENT',
            'removable': true,
          },
        ],
        'page': 0,
        'size': 50,
        'totalElements': 3,
        'totalPages': 1,
      });

      expect(page.content.map((b) => b.removable), [false, true]);
      expect(page.content.map((b) => b.isOldStatement), [false, true]);
      expect(page.hasMore, isTrue, reason: '3 kept, 2 here');
    });
  });

  group('composing the Balance to zero chart', () {
    test('draws the Actual line day by day, apart from the projections, as the server sent it', () {
      final line = actualSeries(history(), f)!;

      expect(line.apart, isTrue);
      expect(line.accent2, isTrue);
      expect(line.compared, isFalse);
      expect(placed(line.points), [
        ('2026-06', '2026-06-30', '28000.0000'),
        ('2026-12', '2026-12-02', '26480.0000'),
      ]);
      expect(line.said, r'Actual: $28000.0000 on d:2026-06-30, $26480.0000 on d:2026-12-02.');
    });

    test('has no Actual line with a single point, or none', () {
      final one = history(
        points: const [PlanHistoryPoint(day: '2026-12-02', balance: '1.0000')],
      );

      expect(actualSeries(one, f), isNull);
      expect(actualSeries(null, f), isNull);
    });

    test('starts each projection at today and puts every later month on its first day', () {
      final points = projectionPoints(const [
        SeriesPoint('2026-12', '26480.0000'),
        SeriesPoint('2027-01', '25700.0000'),
        SeriesPoint('2027-02', '24900.0000'),
      ], '2026-12-02');

      expect(points.map((p) => p.day), ['2026-12-02', '2027-01-01', '2027-02-01']);
      expect(points.map((p) => p.amount), ['26480.0000', '25700.0000', '24900.0000']);
      expect(points.first.month, '2026-12');
    });

    test('never places a projection before today, even from a first month already past', () {
      final points = projectionPoints(const [SeriesPoint('2026-11', '1.0000')], '2026-12-02');

      expect(points.single.day, '2026-12-02');
    });

    test('drops months already over instead of stacking them on today', () {
      final points = projectionPoints(const [
        SeriesPoint('2026-10', '3.0000'),
        SeriesPoint('2026-11', '2.0000'),
        SeriesPoint('2026-12', '1.0000'),
        SeriesPoint('2027-01', '0.0000'),
      ], '2026-12-02');

      expect(placed(points).map((p) => (p.$2, p.$3)), [
        ('2026-12-02', '1.0000'),
        ('2027-01-01', '0.0000'),
      ]);
    });

    test('keeps only the latest past month at today when none opens this month', () {
      final points = projectionPoints(const [
        SeriesPoint('2026-10', '3.0000'),
        SeriesPoint('2026-11', '2.0000'),
        SeriesPoint('2027-01', '0.0000'),
      ], '2026-12-02');

      expect(placed(points).map((p) => (p.$2, p.$3)), [
        ('2026-12-02', '2.0000'),
        ('2027-01-01', '0.0000'),
      ]);
    });

    test('a month that opens today stays, and today is its own first day', () {
      final points = projectionPoints(const [
        SeriesPoint('2026-12', '1.0000'),
        SeriesPoint('2027-01', '0.0000'),
      ], '2026-12-01');

      expect(points.map((p) => p.day), ['2026-12-01', '2027-01-01']);
    });

    test('labels the Today marker on its own day, short on the plot', () {
      final marker = todayMarker('2026-12-02', f);

      expect(marker.month, '2026-12');
      expect(marker.day, '2026-12-02');
      expect(marker.label, 'Today');
      expect(marker.short, 'Today');
    });

    test(
      'words a paid-off milestone with its debt, and its date for a reader without the picture',
      () {
        final [marker] = milestoneMarkers(
          [
            changed(
              kind: PlanMilestoneKind.paidOff,
              day: '2026-10-01',
              debtName: 'Visa',
              strategy: null,
            ),
          ],
          'USD',
          f,
        );

        expect(marker.label, 'Visa paid off · d:2026-10-01');
        expect(marker.day, '2026-10-01');
        expect(marker.short, isNull, reason: 'numbered on the plot, named in the list');
      },
    );

    test('takes today from the server, else from the phone', () {
      expect(todayOf(history(), DateTime.utc(2030)), '2026-12-02');
      expect(todayOf(null, DateTime(2027, 3, 4, 23, 59)), '2027-03-04');
      expect(todayOf(history(points: const []), DateTime(2027, 3, 4)), '2027-03-04');
    });
  });

  group('wording a plan change from what the server reports', () {
    String said(PlanMilestone m) => planChangeSaid(m, 'USD', f);

    test('a different strategy is a switch', () {
      expect(said(changed(strategy: 'SNOWBALL')), 'Switched to snowball');
      expect(said(changed(previousStrategy: 'SNOWBALL')), 'Switched to avalanche');
      expect(
        said(changed(strategy: 'CUSTOM', previousStrategy: 'SNOWBALL')),
        'Switched to your own order',
      );
    });

    test('a different monthly total says both figures, as the server wrote them', () {
      expect(said(changed(monthlyAmount: '745.0000')), r'Monthly total $645.0000 → $745.0000');
    });

    test('says both when both moved, and nothing about a total with the same value', () {
      expect(
        said(changed(strategy: 'SNOWBALL', monthlyAmount: '745.0000')),
        r'Switched to snowball · Monthly total $645.0000 → $745.0000',
      );
      expect(said(changed(monthlyAmount: '645')), 'Plan changed');
    });

    test('a custom plan whose strategy and total did not move changed its order', () {
      expect(
        said(changed(strategy: 'CUSTOM', previousStrategy: 'CUSTOM')),
        'Your own order changed',
      );
    });

    test('an unknown strategy from a newer server is a plain change, never its raw code', () {
      expect(said(changed(strategy: 'FUTURE')), 'Plan changed');
    });
  });

  group('what was paid each month', () {
    // Oldest first, as the server sends them: January 2025 onwards.
    List<PlanMonthPaid> months(int n) => [
      for (var i = 0; i < n; i++)
        PlanMonthPaid(
          month: '${2025 + i ~/ 12}-${(i % 12 + 1).toString().padLeft(2, '0')}',
          paid: '900.0000',
        ),
    ];

    PlanHistory withPaid(int n) => PlanHistory(
      currency: 'USD',
      startsOn: '2025-01-01',
      startsWith: const PlanStart(part: 'PLAN', name: null),
      points: const [
        PlanHistoryPoint(day: '2025-01-01', balance: '2.0000'),
        PlanHistoryPoint(day: '2025-12-31', balance: '1.0000'),
      ],
      milestones: const [],
      paidByMonth: months(n),
    );

    test("lists passed months most recent first without touching the server's order", () {
      final sent = history().paidByMonth;

      expect(paidMostRecentFirst(sent).map((r) => r.month), ['2026-11', '2026-10']);
      expect(sent.map((r) => r.month), ['2026-10', '2026-11']);
    });

    test('caps at twelve with a show-all, and says how many there are', () {
      final capped = historyViewOf(withPaid(12), paidAll: false, f: f);
      final many = historyViewOf(withPaid(15), paidAll: false, f: f);
      final all = historyViewOf(withPaid(15), paidAll: true, f: f);

      expect(capped.paidCapped, isFalse, reason: 'twelve fit');
      expect(many.paid, hasLength(12));
      expect(many.paid.first.month, '2026-03', reason: 'the newest of the fifteen sent');
      expect(many.paidCapped, isTrue);
      expect(many.paidTotal, 15);
      expect(all.paid, hasLength(15));
    });
  });

  group('the note under the chart and the range switch', () {
    test("says where the line starts: the plan's first save, or a debt's first balance", () {
      final plan = historyViewOf(history(), paidAll: false, f: f);
      final debt = historyViewOf(
        PlanHistory(
          currency: 'USD',
          startsOn: '2026-06-30',
          startsWith: const PlanStart(part: 'DEBT', name: 'Visa'),
          points: history().points,
          milestones: const [],
          paidByMonth: const [],
        ),
        paidAll: false,
        f: f,
      );

      expect(
        f.message(plan.note!),
        'Actual progress starts d:2026-06-30, when you first saved this plan.',
      );
      expect(
        f.message(debt.note!),
        "Actual progress starts d:2026-06-30, when Visa's balance was first recorded.",
      );
      expect(plan.ranges, isTrue);
    });

    test('with no history yet says so once, and offers no range to switch', () {
      final none = historyViewOf(history(points: const [], startsOn: null), paidAll: false, f: f);

      expect(
        f.message(none.note!),
        startsWith('Your progress line appears once the plan has some history'),
      );
      expect(none.ranges, isFalse);
    });
  });

  group('an old statement', () {
    final current = CalendarDate(2026, 8, 20);
    final today = CalendarDate(2026, 12, 2);

    StatementDateProblem? problem(CalendarDate? date, {CalendarDate? onToday}) =>
        statementDateProblem(date, currentBalanceOn: current, today: onToday ?? today);

    test('asks for a date', () => expect(problem(null), StatementDateProblem.required));

    test("refuses a date on or after the current balance's, a day before it is the newest", () {
      expect(problem(CalendarDate(2026, 8, 20)), StatementDateProblem.tooLate);
      expect(problem(CalendarDate(2026, 8, 21)), StatementDateProblem.tooLate);
      expect(problem(CalendarDate(2026, 8, 19)), isNull);
      expect(latestStatement(current, today).iso, '2026-08-19');
    });

    test('refuses a date before 1900, and one in the future, before the balance rule', () {
      expect(problem(CalendarDate(1899, 12, 31)), StatementDateProblem.tooEarly);
      expect(problem(CalendarDate(1900, 1, 1)), isNull);
      expect(problem(CalendarDate(2999, 1, 1)), StatementDateProblem.future);
    });

    test('the newest date is today when the balance is dated later than today', () {
      expect(latestStatement(CalendarDate(2027, 1, 1), today).iso, '2026-12-02');
      expect(dayBefore(CalendarDate(2026, 3, 1)).iso, '2026-02-28');
      expect(dayBefore(CalendarDate(2027, 1, 1)).iso, '2026-12-31');
    });

    test('is sent with the balance as the string it was typed, trimmed and never a number', () {
      final body = pastBalanceBody(
        PastBalanceForm(date: CalendarDate(2020, 1, 15), balance: ' 1200.50 '),
      );

      expect(body, {'date': '2020-01-15', 'balance': '1200.50'});
      expect(body['balance'], isA<String>());
    });
  });
}
