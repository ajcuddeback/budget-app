import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/features/debt/domain/history.dart';
import 'package:budget_owl/features/debt/domain/plan_view.dart';
import 'package:budget_owl/features/debt/domain/planned_extra.dart';
import 'package:budget_owl/features/debt/domain/planned_extra_view.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/planned_extras_shape.dart';
import '../recorded.dart';

/// Planned extra payments (#68, ADR-0057): the models, the request builders and the wording rules,
/// and the new fields as the real API recorded them in `debt.generated.json` and
/// `bills.generated.json` (all empty there: nothing is planned in the demo household).
void main() {
  final f = Formats(
    money: (wire, currency) => '$currency $wire',
    month: (wire) => wire ?? '-',
    rate: (wire) => '$wire%',
    date: (date) => date.iso,
    count: (n) => '$n',
    message: (said) => said.key,
  );

  PlannedExtra row(Map<String, Object?> json) => PlannedExtra.fromJson(json);

  group('the recorded responses carry the new fields', () {
    final debt = Recorded('debt');
    final bills = Recorded('bills');

    test('the plan has an empty plannedExtras, and the plan still reads', () {
      final plan = Plan.fromJson(debt.answer('plans', '/api/debt-plan'));
      expect(plan.plannedExtras, isEmpty);
      expect(plan.currencies, isNotEmpty);
    });

    test('a schedule month has no plannedExtra, so there is no column', () {
      final schedule = DebtSchedule.fromJson(debt.answer('plans', '/api/debts/deb-0001/schedule'));
      expect(schedule.years.expand((y) => y.months).every((m) => m.plannedExtra == null), isTrue);
      expect(scheduleHasPlannedExtras(schedule), isFalse);
    });

    test('a payment has no link', () {
      final page = DebtPaymentPage.fromJson(
        debt.answer('plans', '/api/debts/deb-0001/payments?page=0&size=50'),
      );
      expect(page.content, isNotEmpty);
      expect(
        page.content.every((p) => p.plannedExtraId == null && p.plannedExtraPart == null),
        isTrue,
      );
      expect(page.content.every((p) => linkedPaymentSaid(p, f) == null), isTrue);
    });

    test('the Budget breakdown lists no planned extras, and says so with an empty list', () {
      final summary = PeriodSummary.fromJson(bills.answer('plans', '/api/periods/2026-08/summary'));
      expect(summary.breakdown!.debtPayments.plannedExtras, isEmpty);
      // Only the debt payments carry the list.
      expect(summary.breakdown!.bills.plannedExtras, isNull);
    });
  });

  group('reading a planned extra', () {
    test('every amount stays the server string, and the target is read', () {
      final parsed = row(
        plannedExtraJson(
          id: 'p1',
          month: '2026-12',
          amount: '2000.0000',
          paid: '1500.0000',
          remaining: '500.0000',
          debtId: null,
          debtName: null,
          target: {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
          notNeeded: true,
        ),
      );
      expect(parsed.amount, '2000.0000');
      expect(parsed.paid, '1500.0000');
      expect(parsed.remaining, '500.0000');
      expect(parsed.debtId, isNull);
      expect(parsed.target!.name, 'Visa');
      expect(parsed.notNeeded, isTrue);
    });

    test('a row that is not shaped like one is refused, not guessed at', () {
      final json = plannedExtraJson(id: 'p1', month: '2026-12', amount: '2000.0000')
        ..['amount'] = 2000.0;
      expect(() => PlannedExtra.fromJson(json), throwsA(isA<UnexpectedJson>()));
    });

    test('a payment carries its link, both fields or neither', () {
      final payment = DebtPayment.fromJson({
        'id': 'pay-1',
        'paidDate': '2026-12-05',
        'currency': 'USD',
        'amount': '1500.0000',
        'interest': '10.0000',
        'principal': '1490.0000',
        'balanceAfter': '100.0000',
        'provenance': 'USER_LOGGED',
        'plannedExtraId': 'p1',
        'plannedExtraPart': '1500.0000',
      });
      expect(payment.plannedExtraId, 'p1');
      expect(payment.plannedExtraPart, '1500.0000');
      expect(linkedPaymentSaid(payment, f)!.params, {'part': 'USD 1500.0000', 'month': '2026-12'});
    });

    test('a schedule month and a paid month read their planned extra', () {
      final month = ScheduleMonth.fromJson({
        'month': '2026-12',
        'paid': '2445.0000',
        'interest': '1.0000',
        'principal': '2444.0000',
        'closingBalance': '10.0000',
        'plannedExtra': '2000.0000',
      });
      expect(month.hasPlannedExtra, isTrue);
      final zero = PlanMonthPaid.fromJson({
        'month': '2026-11',
        'paid': '445.0000',
        'plannedExtra': '0.0000',
      });
      expect(zero.hasPlannedExtra, isFalse, reason: 'a zero says nothing');
      expect(paidPlannedExtraSaid(zero, 'USD', f), isNull);
      final some = PlanMonthPaid.fromJson({
        'month': '2026-12',
        'paid': '2445.0000',
        'plannedExtra': '2000.0000',
      });
      expect(paidPlannedExtraSaid(some, 'USD', f)!.key, 'debt.history.paidPlannedExtra');
    });

    test("the budget lists a month's rows, and an older server sends none", () {
      final line = CommittedLine.fromJson({
        'amount': '2445.0000',
        'items': <Object?>[],
        'notCounted': <Object?>[],
        'plannedExtras': [
          {
            'id': 'p1',
            'debtId': null,
            'debtName': null,
            'target': {'debtId': null, 'name': null, 'reason': 'no-rung'},
            'amount': '2000.0000',
            'counted': '0.0000',
          },
        ],
      });
      final planned = line.plannedExtras!.single;
      expect(committedExtraUncounted(planned), isTrue);
      expect(committedExtraLabel(planned).key, 'bills.committed.plannedExtraPlan');
      final older = CommittedLine.fromJson({
        'amount': '0.0000',
        'items': <Object?>[],
        'notCounted': <Object?>[],
      });
      expect(older.plannedExtras, isNull);
    });
  });

  group('the request bodies', () {
    test("a new row leaves out Let the plan decide's debt and a blank note", () {
      expect(
        createPlannedExtraBody(
          const PlannedExtraForm(debtId: '', month: '2026-12', amount: ' 2000 ', note: '  '),
        ),
        {'month': '2026-12', 'amount': '2000'},
      );
      expect(
        createPlannedExtraBody(
          const PlannedExtraForm(
            debtId: 'deb-0001',
            month: '2026-12',
            amount: '2000.50',
            note: 'Third paycheck',
          ),
        ),
        {'debtId': 'deb-0001', 'month': '2026-12', 'amount': '2000.50', 'note': 'Third paycheck'},
      );
    });

    test('a change carries the version and only what changed', () {
      final before = row(
        plannedExtraJson(id: 'p1', month: '2026-12', amount: '2000.0000', note: 'x'),
      );
      PlannedExtraForm same({String? amount, String? note, String? debtId, String? month}) =>
          PlannedExtraForm(
            debtId: debtId ?? 'deb-0001',
            month: month ?? '2026-12',
            amount: amount ?? '2000',
            note: note ?? 'x',
          );
      // The same figure written differently is not a change.
      expect(updatePlannedExtraBody(before, same()), {'version': 0});
      expect(updatePlannedExtraBody(before, same(amount: '2500')), {
        'version': 0,
        'amount': '2500',
      });
      expect(updatePlannedExtraBody(before, same(month: '2027-01')), {
        'version': 0,
        'month': '2027-01',
      });
    });

    test('a debt or a note is null only when the household cleared it', () {
      final before = row(
        plannedExtraJson(id: 'p1', month: '2026-12', amount: '2000.0000', note: 'x'),
      );
      expect(
        updatePlannedExtraBody(
          before,
          const PlannedExtraForm(debtId: '', month: '2026-12', amount: '2000'),
        ),
        {'version': 0, 'debtId': null, 'note': null},
      );
      final plan = row(
        plannedExtraJson(id: 'p2', month: '2026-12', amount: '1', debtId: null, debtName: null),
      );
      expect(
        updatePlannedExtraBody(
          plan,
          const PlannedExtraForm(debtId: 'deb-0001', month: '2026-12', amount: '1'),
        ),
        {'version': 0, 'debtId': 'deb-0001'},
      );
    });

    final paid = CalendarDate.parse('2026-12-05');

    test('a payment sends the link only when it is linked, and a part never without its id', () {
      expect(logPaymentBody(PaymentForm(paidDate: paid, amount: '500')), {
        'paidDate': '2026-12-05',
        'amount': '500',
      });
      expect(logPaymentBody(PaymentForm(paidDate: paid, amount: '500', plannedExtraPart: '500')), {
        'paidDate': '2026-12-05',
        'amount': '500',
      }, reason: 'a part with no id would be a 400');
      expect(
        logPaymentBody(
          PaymentForm(
            paidDate: paid,
            amount: '500',
            plannedExtraId: 'p1',
            plannedExtraPart: ' 300 ',
          ),
        ),
        {
          'paidDate': '2026-12-05',
          'amount': '500',
          'plannedExtraId': 'p1',
          'plannedExtraPart': '300',
        },
      );
      expect(logPaymentBody(PaymentForm(paidDate: paid, amount: '500', plannedExtraId: 'p1')), {
        'paidDate': '2026-12-05',
        'amount': '500',
        'plannedExtraId': 'p1',
      }, reason: 'no part is what is left of the row, capped at the payment, by the server');
    });
  });

  group('which planned extra a payment counts toward', () {
    final own = row(plannedExtraJson(id: 'own', month: '2026-12', amount: '2000.0000'));
    final paidUp = row(
      plannedExtraJson(id: 'done', month: '2026-12', amount: '100.0000', paid: '100.0000'),
    );
    final other = row(
      plannedExtraJson(
        id: 'other',
        month: '2026-12',
        amount: '5.0000',
        debtId: 'deb-0002',
        debtName: 'Amex',
      ),
    );
    final plan = row(
      plannedExtraJson(
        id: 'plan',
        month: '2026-12',
        amount: '300.0000',
        debtId: null,
        debtName: null,
        target: {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
      ),
    );
    final planElsewhere = row(
      plannedExtraJson(
        id: 'plan-elsewhere',
        month: '2026-12',
        amount: '300.0000',
        debtId: null,
        debtName: null,
        target: {'debtId': 'deb-0002', 'name': 'Amex', 'reason': null},
      ),
    );
    final later = row(plannedExtraJson(id: 'later', month: '2027-01', amount: '9.0000'));
    final all = [own, paidUp, other, plan, planElsewhere, later];

    test("the debt's own and the plan's that target it, in that month, unpaid", () {
      expect([for (final r in openExtrasFor(all, 'deb-0001', '2026-12')) r.id], ['own', 'plan']);
      expect(
        [for (final r in openExtrasFor(all, 'deb-0002', '2026-12')) r.id],
        ['other', 'plan-elsewhere'],
      );
      expect(openExtrasFor(all, 'deb-0001', '2026-11'), isEmpty);
      expect([for (final r in openExtrasFor(all, 'deb-0001', '2027-01')) r.id], ['later']);
    });

    test("the picked row while it is open, else the month's first (#186)", () {
      expect(chosenExtra(all, 'deb-0001', '2026-12', 'plan')?.id, 'plan');
      expect(chosenExtra(all, 'deb-0001', '2026-12', null)?.id, 'own');
      // Paid up, another debt's or another month's: the first open one.
      expect(chosenExtra(all, 'deb-0001', '2026-12', 'done')?.id, 'own');
      expect(chosenExtra(all, 'deb-0001', '2026-12', 'other')?.id, 'own');
      expect(chosenExtra(all, 'deb-0001', '2026-12', 'later')?.id, 'own');
      expect(chosenExtra(all, 'deb-9', '2026-12', 'own'), isNull);
    });

    test('the part is what is left, capped at the payment', () {
      expect(defaultExtraPart('300.0000', '500'), '300');
      expect(defaultExtraPart('300.0000', '120.50'), '120.5');
      expect(defaultExtraPart('300.0000', '300'), '300');
      // Not yet a figure: the whole of what is left.
      expect(defaultExtraPart('300.0000', ''), '300');
      expect(defaultExtraPart('300.0000', '4.'), '300');
      expect(defaultExtraPart('0.1000', '0.1'), '0.1');
    });
  });

  group('wording', () {
    test('progress is three sentences', () {
      PlannedExtra with_(String paid, String remaining) => row(
        plannedExtraJson(
          id: 'p',
          month: '2026-12',
          amount: '2000.0000',
          paid: paid,
          remaining: remaining,
        ),
      );
      expect(plannedExtraProgressSaid(with_('0.0000', '2000.0000'), f).key, 'plannedExtra.unpaid');
      expect(plannedExtraProgressSaid(with_('2000.0000', '0.0000'), f).key, 'plannedExtra.paid');
      final partly = plannedExtraProgressSaid(with_('1500.0000', '500.0000'), f);
      expect(partly.key, 'plannedExtra.partlyPaid');
      expect(partly.params, {'paid': 'USD 1500.0000', 'amount': 'USD 2000.0000'});
    });

    test('Let the plan decide names where it goes now, and a cleared debt rolls on', () {
      final decide = row(
        plannedExtraJson(
          id: 'p',
          month: '2026-12',
          amount: '1',
          debtId: null,
          debtName: null,
          target: {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
        ),
      );
      expect(
        upcomingNameOf(decide, thisMonth: '2026-12', f: f).key,
        'plannedExtra.letThePlanDecideNow',
      );
      expect(upcomingNameOf(decide, thisMonth: '2026-12', f: f).params, {'name': 'Visa'});
      final nowhere = row(
        plannedExtraJson(
          id: 'p',
          month: '2026-12',
          amount: '1',
          debtId: null,
          debtName: null,
          target: {'debtId': null, 'name': null, 'reason': 'no-rung'},
        ),
      );
      expect(
        upcomingNameOf(nowhere, thisMonth: '2026-12', f: f).key,
        'plannedExtra.letThePlanDecide',
      );
      final cleared = row(
        plannedExtraJson(
          id: 'p',
          month: '2026-12',
          amount: '1',
          debtId: 'deb-0002',
          debtName: 'Amex',
          target: {'debtId': 'deb-0001', 'name': 'Visa', 'reason': 'paid-off'},
        ),
      );
      expect(upcomingNameOf(cleared, thisMonth: '2026-12', f: f).key, 'plannedExtra.forDebt');
      expect(rollsOnOf(cleared)!.params, {'name': 'Amex', 'target': 'Visa'});
      expect(rollsOnOf(decide), isNull);
    });

    test('a later month names the rung with the month, this month says now (#134)', () {
      PlannedExtra decideIn(String month, String name) => row(
        plannedExtraJson(
          id: 'p',
          month: month,
          amount: '1',
          debtId: null,
          debtName: null,
          target: {'debtId': 'deb-0002', 'name': name, 'reason': null},
        ),
      );
      final later = upcomingNameOf(
        decideIn('2027-06', 'Erica Discover'),
        thisMonth: '2026-12',
        f: f,
      );
      expect(later.key, 'plannedExtra.letThePlanDecideIn');
      expect(later.params, {'name': 'Erica Discover', 'month': '2027-06'});
      final now = upcomingNameOf(decideIn('2026-12', 'City Home'), thisMonth: '2026-12', f: f);
      expect(now.key, 'plannedExtra.letThePlanDecideNow');
      expect(poolSaid(null, '2027-06', '2026-12', f).key, 'plannedExtra.letThePlanDecide');
      expect(poolSaid('', '2027-06', '2026-12', f).key, 'plannedExtra.letThePlanDecide');
    });

    test('history is rows from the past, and the list puts this month and later first', () {
      expect(isPastMonth('2026-07', '2026-08'), isTrue);
      expect(isPastMonth('2026-08', '2026-08'), isFalse);
      final rows = [
        row(plannedExtraJson(id: 'a', month: '2026-05', amount: '1')),
        row(plannedExtraJson(id: 'b', month: '2026-06', amount: '1')),
        row(plannedExtraJson(id: 'c', month: '2026-08', amount: '1')),
        row(plannedExtraJson(id: 'd', month: '2026-12', amount: '1')),
      ];
      expect([for (final r in plannedExtrasForList(rows, '2026-08')) r.id], ['c', 'd', 'b', 'a']);
    });

    test('payments linked to a row pin it', () {
      expect(
        hasPaymentsLinked(row(plannedExtraJson(id: 'p', month: '2026-12', amount: '5.0000'))),
        isFalse,
      );
      expect(
        hasPaymentsLinked(
          row(
            plannedExtraJson(
              id: 'p',
              month: '2026-12',
              amount: '5.0000',
              paid: '0.5000',
              remaining: '4.5000',
            ),
          ),
        ),
        isTrue,
      );
    });
  });

  group("the plan's top rung", () {
    final recorded = Recorded('debt');
    test('is the first base-currency rung that takes roll-over', () {
      final plan = Plan.fromJson(recorded.answer('plans', '/api/debt-plan'));
      final name = planTopRungName(plan);
      final first = plan.planGroup!.selected.rungs.firstWhere((r) => !r.noRollOver);
      expect(name, first.name);
      expect(name, isNotEmpty);
    });

    test('is null with no plan', () {
      expect(planTopRungName(null), isNull);
    });
  });
}
