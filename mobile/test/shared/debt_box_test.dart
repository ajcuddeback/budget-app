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
}
