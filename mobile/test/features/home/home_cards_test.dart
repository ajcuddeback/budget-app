import 'package:flutter_test/flutter_test.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bills/domain/bill.dart';
import 'package:nightjar/features/envelopes/domain/envelope.dart';
import 'package:nightjar/features/home/domain/home_cards.dart';

import '../needs_you/needs_you_shapes.dart';

/// Home's selection (dashboard.md, *The month bar*): the hero's case, the month bar's parts, the
/// days left, Coming up with paychecks and its rail, a card's limit, and the first-run steps.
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

  group('names', () {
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

    test('everything in the two weeks, and nothing past them', () {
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
      expect(rows, hasLength(6));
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

    test('the rail: overdue first, then each day, paychecks above bills, the rest counted', () {
      final rows = comingUp(
        [
          page([
            bill(name: 'Gym', occurrences: [due('2026-08-17', overdue: true)]),
            for (final n in ['A', 'B', 'C', 'D', 'E'])
              bill(name: n, occurrences: [due('2026-08-24')]),
          ]),
        ],
        today,
        income: [
          income([paycheck('2026-08-24'), paycheck('2026-08-28')]),
        ],
      );
      final stops = comingUpStops(rows);
      expect(stops.map((s) => s.date?.iso), [null, '2026-08-24', '2026-08-28']);
      expect(stops[0].outs.map((r) => r.name), ['Gym']);
      expect(stops[1].ins.single, isA<PaycheckDue>());
      expect(stops[1].outs.map((r) => r.name), ['A', 'B', 'C']);
      expect(stops[1].moreOuts, 2);
      expect(stops[2].outs, isEmpty);
    });
  });

  group('the month bar', () {
    PeriodSummary summary({
      String left = '837.0000',
      String committed = '2363.0000',
      String? overPlan,
      String? notInPlan,
      bool parts = true,
    }) => PeriodSummary.fromJson({
      'period': '2026-08',
      'income': '3200.0000',
      'bills': '1200.0000',
      'billsOutstanding': '0',
      'billsOverdue': '0',
      'envelopesAllocated': '750.0000',
      'owed': '0',
      'debtCount': 0,
      'debtMinimums': '0',
      'debtMinimumsNotInBills': '0',
      'goalsSetAside': '110.0000',
      'goalsCounted': 1,
      'debtPlanExtraExceedsLeft': false,
      'left': left,
      'currency': 'USD',
      'committed': committed,
      if (parts) 'billsExcludingDebts': '900.0000',
      if (parts) 'debtPayments': '603.0000',
      'overPlan': ?overPlan,
      'notInPlan': ?notInPlan,
    });

    test('fills the income with each part the summary sends; the empty end is what is left', () {
      final bar = monthBar(summary())!;
      expect(bar.over, isFalse);
      expect(bar.incomeMark, isNull);
      expect(bar.parts.map((p) => (p.kind, p.amount)), [
        (BarPartKind.bills, '900.0000'),
        (BarPartKind.envelopes, '750.0000'),
        (BarPartKind.debtPayments, '603.0000'),
        (BarPartKind.goals, '110.0000'),
      ]);
      expect(bar.parts.first.fraction, closeTo(900 / 3200, 1e-5));
      expect(bar.left, closeTo(837 / 3200, 1e-5));
    });

    test('over plan, measures against committed and marks where income ends', () {
      final bar = monthBar(
        summary(
          left: '-180.0000',
          committed: '3380.0000',
          overPlan: '900.0000',
          notInPlan: '117.0000',
        ),
      )!;
      expect(bar.over, isTrue);
      expect(bar.left, 0);
      expect(bar.incomeMark, closeTo(3200 / 3380, 1e-5));
      expect(bar.parts.where((p) => p.over).map((p) => p.kind), [
        BarPartKind.overspent,
        BarPartKind.notInPlan,
      ]);
    });

    test('nothing to draw from a server that sends no parts', () {
      expect(monthBar(summary(parts: false)), isNull);
    });
  });

  group("a card's limit", () {
    Account card(String balance, String? limit) => Account.fromJson({
      'id': 'acc-card',
      'name': 'Travel Card',
      'type': 'CREDIT_CARD',
      'currency': 'USD',
      'openingBalance': '0.0000',
      'balance': balance,
      'archived': false,
      'version': 0,
      'creditLimit': ?limit,
    });

    test('what it owes as a share of the limit, past it, in credit, and with none', () {
      expect(cardLimit(card('-1250.0000', '5000.0000'))?.fraction, closeTo(0.25, 1e-6));
      expect(cardLimit(card('-600.0000', '500.0000'))?.over, isTrue);
      expect(cardLimit(card('-600.0000', '500.0000'))?.fraction, 1);
      expect(cardLimit(card('20.0000', '1000.0000'))?.fraction, 0);
      expect(cardLimit(card('-10.0000', null)), isNull);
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
