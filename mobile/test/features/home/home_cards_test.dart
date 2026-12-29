import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/features/home/domain/home_cards.dart';
import 'package:flutter_test/flutter_test.dart';

import '../needs_you/needs_you_shapes.dart';

/// Home's selection (dashboard.md, *Redesign (A)*): the hero's case, the greeting, the days left,
/// Coming up with paychecks, and the first-run steps.
void main() {
  final today = CalendarDate.parse('2026-08-20');

  group("the hero's sentence", () {
    PeriodSummary summary({
      String income = '0',
      String bills = '0',
      String left = '0',
      String? committed = '0',
    }) => PeriodSummary.fromJson({
      'period': '2026-08',
      'income': income,
      'bills': bills,
      'billsOutstanding': '0',
      'billsOverdue': '0',
      'envelopesAllocated': '0',
      'owed': '0',
      'debtCount': 0,
      'debtMinimums': '0',
      'debtMinimumsNotInBills': '0',
      'goalsSetAside': '0',
      'goalsCounted': 0,
      'debtPlanExtraExceedsLeft': false,
      'left': left,
      'currency': 'USD',
      'committed': ?committed,
    });

    test('left above zero: covered', () {
      expect(heroCase(summary(income: '3000', committed: '2000', left: '1000')), HeroCase.covered);
    });

    test('left zero with something committed: everything is planned', () {
      expect(heroCase(summary(income: '3000', committed: '3000')), HeroCase.planned);
    });

    test('left below zero: over plan', () {
      expect(heroCase(summary(income: '100', committed: '300', left: '-200')), HeroCase.over);
    });

    test('every term zero: nothing planned', () {
      expect(heroCase(summary()), HeroCase.empty);
      expect(heroCase(summary(committed: null)), HeroCase.empty, reason: 'an older server');
    });

    test('a month with only bills is planned, not empty', () {
      expect(heroCase(summary(bills: '50', committed: null)), HeroCase.planned);
    });
  });

  group('the greeting', () {
    test('morning before noon, afternoon before six, evening after', () {
      expect(greetingAt(DateTime(2026, 8, 20, 11, 59)), Greeting.morning);
      expect(greetingAt(DateTime(2026, 8, 20, 12)), Greeting.afternoon);
      expect(greetingAt(DateTime(2026, 8, 20, 17, 59)), Greeting.afternoon);
      expect(greetingAt(DateTime(2026, 8, 20, 18)), Greeting.evening);
    });

    test('the first word of the display name', () {
      expect(firstName('Ada Lovelace'), 'Ada');
      expect(firstName('  Ada  '), 'Ada');
      expect(firstName('Ada'), 'Ada');
    });
  });

  test('days left: what remains of the month after today, zero on its last day', () {
    expect(daysLeft(today), 11);
    expect(daysLeft(CalendarDate.parse('2026-08-31')), 0);
    expect(daysLeft(CalendarDate.parse('2026-02-27')), 1);
  });

  group('coming up', () {
    IncomeList income(List<Map<String, Object?>> paychecks, {String? accountName}) =>
        IncomeList.fromJson({
          'content': [
            {
              'id': 'inc-1',
              'name': 'Salary',
              'amount': '1850.0000',
              'currency': 'USD',
              'schedule': {'kind': 'MONTHLY', 'dayOfMonth': 28},
              'accountName': ?accountName,
              'sourceOfTruth': 'PLAN',
              'active': true,
              'dates': <Object?>[],
              'paychecks': paychecks,
              'expectedForPeriod': '1850.0000',
              'version': 1,
            },
          ],
          'total': '1850.0000',
          'currency': 'USD',
        });

    Map<String, Object?> paycheck(String date, {bool received = false}) => {
      'incomeSourceId': 'inc-1',
      'payDate': date,
      'plannedAmount': '1850.0000',
      'received': received,
    };

    String line(ComingUpRow row) => '${row.name} ${row.date.iso}';

    test('overdue first, then by date, a bill before a paycheck on the same day', () {
      final rows = comingUp(
        [
          page([
            bill(name: 'Rent', occurrences: [due('2026-08-24')]),
            bill(name: 'Gym', occurrences: [due('2026-08-17', overdue: true)]),
          ]),
        ],
        today,
        income: [
          income([paycheck('2026-08-24'), paycheck('2026-08-14', received: true)]),
        ],
      );
      expect(rows.map(line), ['Gym 2026-08-17', 'Rent 2026-08-24', 'Salary 2026-08-24']);
      expect(rows[2], isA<PaycheckDue>());
    });

    test('at most five, and nothing past the two weeks', () {
      final rows = comingUp(
        [
          page([
            bill(
              occurrences: [
                for (final d in ['21', '22', '23', '25', '26']) due('2026-08-$d'),
                due('2026-09-03'),
              ],
            ),
          ]),
        ],
        today,
        income: [
          income([paycheck('2026-08-24')]),
        ],
      );
      expect(rows, hasLength(comingUpLimit));
      expect(rows.map(line), contains('Salary 2026-08-24'));
      expect(rows.map(line), isNot(contains('Phone 2026-09-03')));
    });

    test('a paycheck received, or past, is left out', () {
      final rows = comingUp(
        const [],
        today,
        income: [
          income([paycheck('2026-08-19'), paycheck('2026-08-21', received: true)]),
        ],
      );
      expect(rows, isEmpty);
    });
  });

  group('first run', () {
    EnvelopePage envelopes(int count) => EnvelopePage.fromJson({
      'currency': 'USD',
      'totalAllocated': '0.0000',
      'totalSpent': '0.0000',
      'totalRemaining': '0.0000',
      'content': [
        for (var i = 0; i < count; i++)
          {
            'id': 'env-$i',
            'name': 'Groceries',
            'period': '2026-08',
            'amount': '100.0000',
            'spent': '0.0000',
            'remaining': '100.0000',
            'currency': 'USD',
            'entryCount': 0,
            'archived': false,
            'version': 1,
          },
      ],
    });

    test('each step ticks once its read has something', () {
      final none = setUpSteps(openAccounts: const [], income: null, bills: null, envelopes: null);
      expect(stepsDone(none), 0);
      final some = setUpSteps(
        openAccounts: [account('acc-1')],
        income: null,
        bills: page([bill()]),
        envelopes: envelopes(0),
      );
      expect((some.accounts, some.plan, some.envelopes), (true, true, false));
      expect(stepsDone(some), 2);
      final all = setUpSteps(
        openAccounts: [account('acc-1')],
        income: null,
        bills: page([bill()]),
        envelopes: envelopes(1),
      );
      expect(stepsDone(all), 3);
    });
  });
}
