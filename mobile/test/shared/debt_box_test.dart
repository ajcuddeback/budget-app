import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart';
import 'package:budget_owl/shared/debt_box.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('ticks the box for a bill that pays a debt', () {
    expect(debtBoxTicked(offered: true, loggedThisMonth: null), isTrue);
  });

  test('leaves it unticked when a payment is already logged that month', () {
    expect(debtBoxTicked(offered: true, loggedThisMonth: Object()), isFalse);
  });

  test('never ticks a box that is not offered', () {
    expect(debtBoxTicked(offered: false, loggedThisMonth: null), isFalse);
  });

  group('a payment that only may be this one (0.8.3)', () {
    final known = ExistingPayment(
      amount: Money.fromWire('300.0000', 'USD'),
      date: CalendarDate.parse('2026-12-24'),
    );
    final mayBe = ExistingPayment(
      amount: Money.fromWire('300.0000', 'USD'),
      date: CalendarDate.parse('2026-12-24'),
      mayBe: true,
    );

    test('starts the box as with nothing logged, so the server asks', () {
      expect(debtBoxTicked(offered: true, loggedThisMonth: mayBe), isTrue);
      expect(debtBoxTicked(offered: true, loggedThisMonth: known), isFalse);
      expect(debtBoxTicked(offered: false, loggedThisMonth: mayBe), isFalse);
    });

    test('is never a payment a tick past it is a second one against', () {
      expect(knownOnTheLoan(known), same(known));
      expect(knownOnTheLoan(mayBe), isNull);
      expect(knownOnTheLoan<ExistingPayment>(null), isNull);
    });

    test('is read from the wire, absent from an older server', () {
      ExistingPayment? read(Map<String, Object?> logged) =>
          ExistingPayment.fromJson({'existingPayment': logged}, 'USD');
      expect(read({'amount': '300.0000', 'date': '2026-12-24', 'mayBe': true})!.mayBe, isTrue);
      expect(read({'amount': '300.0000', 'date': '2026-12-24'})!.mayBe, isFalse);
    });

    test('an attach answered ASKED says so', () {
      expect(PlanLinked.fromJson({'debtPaymentSkipped': 'ASKED'}).asked, isTrue);
      expect(PlanLinked.fromJson({'debtPaymentSkipped': 'ALREADY_LOGGED'}).asked, isFalse);
      expect(PlanLinked.fromJson(null).asked, isFalse);
    });
  });
}
