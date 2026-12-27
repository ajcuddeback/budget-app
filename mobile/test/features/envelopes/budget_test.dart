import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/envelopes/domain/budget.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/fixture_server.dart';

/// The same cases as the web's `budget.spec.ts`, so both clients pick the same envelope and draw
/// the same bar.
void main() {
  Envelope envelope(String name, String remaining, {bool archived = false}) => Envelope(
    id: name.toLowerCase(),
    name: name,
    period: '2026-08',
    amountWire: '30.0000',
    amount: Money.fromWire('30.0000', 'USD'),
    spent: Money.fromWire('41.2000', 'USD'),
    remaining: Money.fromWire(remaining, 'USD'),
    currency: 'USD',
    entryCount: 1,
    archived: archived,
    version: 1,
  );

  group('furthestOver', () {
    test('picks the envelope with the most negative remaining', () {
      final picked = furthestOver([
        envelope('Groceries', '116.7000'),
        envelope('Eating Out', '-11.2000'),
        envelope('Fuel', '-40.0000'),
        envelope('Gifts', '-3.5000'),
      ]);
      expect(picked?.name, 'Fuel');
    });

    test('breaks a tie by name', () {
      expect(
        furthestOver([envelope('Pets', '-5.0000'), envelope('Coffee', '-5.00')])?.name,
        'Coffee',
      );
    });

    test('is null when nothing is over, and ignores an archived envelope', () {
      expect(furthestOver([envelope('Groceries', '0.0000'), envelope('Fuel', '12.0000')]), isNull);
      expect(furthestOver([envelope('Old', '-90.0000', archived: true)]), isNull);
    });
  });

  JsonMap line(String amount) => {
    'amount': amount,
    'items': <Object?>[],
    'notCounted': <Object?>[],
  };

  JsonMap summary({
    String left = '25.9000',
    String committed = '3614.1000',
    bool breakdown = true,
  }) => {
    'period': '2026-08',
    'income': '3640.0000',
    'bills': '2301.1000',
    'billsOutstanding': '608.0000',
    'billsOverdue': '0.0000',
    'envelopesAllocated': '700.0000',
    'owed': '0.0000',
    'debtCount': 0,
    'debtMinimums': '0.0000',
    'debtMinimumsNotInBills': '0.0000',
    'goalsSetAside': '200.0000',
    'goalsCounted': 1,
    'debtPlanExtra': null,
    'debtPlanExtraExceedsLeft': false,
    'left': left,
    'currency': 'USD',
    'committed': committed,
    if (breakdown)
      'breakdown': {
        'bills': line('2301.1000'),
        'envelopes': line('711.2000'),
        'debtPayments': line('400.0000'),
        'goals': line('200.0000'),
        'overPlan': {'amount': '1.8000', 'items': <Object?>[]},
        'notInPlan': {
          'amount': '0.0000',
          'items': <Object?>[],
          'itemCount': 0,
          'truncated': false,
          'refunds': '0',
          'goalWithdrawals': '0',
          'notCounted': <Object?>[],
        },
      },
  };

  group('stillFreeSegments', () {
    test('draws each non-zero term in order, then what is still free, as shares of income', () {
      final segments = stillFreeSegments(PeriodSummary.fromJson(summary()));
      expect(segments.map((s) => s.term), [
        SegmentTerm.bills,
        SegmentTerm.envelopes,
        SegmentTerm.debtPayments,
        SegmentTerm.goals,
        SegmentTerm.overPlan,
        SegmentTerm.free,
      ]);
      expect(segments.first.share, closeTo(2301.1 / 3640, 1e-5));
    });

    test('measures against what is committed, with no free segment, when over plan', () {
      final segments = stillFreeSegments(
        PeriodSummary.fromJson(summary(left: '-100.0000', committed: '3740.0000')),
      );
      expect(segments.any((s) => s.term == SegmentTerm.free), isFalse);
      expect(segments.first.share, closeTo(2301.1 / 3740, 1e-5));
    });

    test('draws no bar for a server that sends no breakdown', () {
      expect(stillFreeSegments(PeriodSummary.fromJson(summary(breakdown: false))), isEmpty);
    });
  });

  test('daysToGo counts today, and is null outside the month', () {
    expect(daysToGo('2026-08', CalendarDate.parse('2026-08-21')), 11);
    expect(daysToGo('2026-02', CalendarDate.parse('2026-02-28')), 1);
    expect(daysToGo('2026-08', CalendarDate.parse('2026-09-01')), isNull);
  });

  test('unpaidBills lists unpaid occurrences overdue first, then by date, at most three', () {
    final page = BillsPage.fromJson(
      fixtureBody('demo', state: 'demo', path: '/api/bills?period=2026-08&includeInactive=true')!
          as JsonMap,
    );
    final rows = unpaidBills(page.content);
    expect(rows.length, lessThanOrEqualTo(3));
    for (final row in rows) {
      expect(row.occurrence.status, OccurrenceStatus.due);
      expect(row.bill.active, isTrue);
    }
    for (var i = 1; i < rows.length; i++) {
      final a = rows[i - 1].occurrence;
      final b = rows[i].occurrence;
      expect(
        a.overdue && !b.overdue || a.overdue == b.overdue && a.dueDate.compareTo(b.dueDate) <= 0,
        isTrue,
      );
    }
  });

  group('repeatAll', () {
    test('repeats each in turn', () async {
      final asked = <String>[];
      final result = await repeatAll([envelope('A', '0'), envelope('B', '0')], (e) async {
        asked.add(e.name);
      });
      expect(asked, ['A', 'B']);
      expect(result.repeated, ['A', 'B']);
      expect(result.failedOn, isNull);
    });

    test('stops at the first failure and says which were repeated', () async {
      final asked = <String>[];
      final result = await repeatAll([envelope('A', '0'), envelope('B', '0'), envelope('C', '0')], (
        e,
      ) async {
        asked.add(e.name);
        if (e.name == 'B') throw StateError('409');
      });
      expect(asked, ['A', 'B']);
      expect(result.repeated, ['A']);
      expect(result.failedOn, 'B');
    });
  });
}
