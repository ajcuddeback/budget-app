import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/check_in/domain/requests.dart';
import 'package:budget_owl/features/debt/domain/requests.dart';
import 'package:budget_owl/features/goals/domain/requests.dart';
import 'package:flutter_test/flutter_test.dart';

/// The request bodies of #88 and #89: each new field is optional, sent only when chosen, and its
/// absence is the body an older phone sent. Amounts stay strings.
void main() {
  final date = CalendarDate.parse('2026-08-20');

  group('a debt payment (#88)', () {
    test('recordTransaction is sent only with an account, and only when ticked', () {
      final ticked = logPaymentBody(
        PaymentForm(
          paidDate: date,
          amount: '445',
          paidFromAccountId: 'acc-1',
          recordTransaction: true,
        ),
      );
      expect(ticked, {
        'paidDate': '2026-08-20',
        'amount': '445',
        'paidFromAccountId': 'acc-1',
        'recordTransaction': true,
      });

      final unticked = logPaymentBody(
        PaymentForm(paidDate: date, amount: '445', paidFromAccountId: 'acc-1'),
      );
      expect(unticked.containsKey('recordTransaction'), isFalse);

      // The server refuses it without Paid from (400), so the body never carries it alone.
      final alone = logPaymentBody(
        PaymentForm(paidDate: date, amount: '445', recordTransaction: true),
      );
      expect(alone.containsKey('recordTransaction'), isFalse);
    });
  });

  group('a goal withdrawal (#89)', () {
    test('intoAccountId rides a withdrawal only, and only when chosen', () {
      expect(
        contributionBody(
          amount: '50',
          date: date,
          direction: ContributionDirection.out,
          intoAccountId: 'acc-2',
        ),
        {'amount': '-50', 'date': '2026-08-20', 'intoAccountId': 'acc-2'},
      );
      expect(contributionBody(amount: '50', date: date, direction: ContributionDirection.out), {
        'amount': '-50',
        'date': '2026-08-20',
      });
      // The server refuses Into on a deposit (400 not-a-withdrawal): never sent there.
      expect(
        contributionBody(
          amount: '50',
          date: date,
          direction: ContributionDirection.into,
          intoAccountId: 'acc-2',
        ).containsKey('intoAccountId'),
        isFalse,
      );
    });
  });

  group('the check-in surplus (#88, #89)', () {
    const debt = Choice(choice: AnswerChoice.debt, debtId: 'debt-1');
    const goal = Choice(choice: AnswerChoice.goal, goalId: 'goal-1');
    const roll = Choice(choice: AnswerChoice.rollOver);

    test('a debt or goal carries accountId when one is given', () {
      expect(allocation(debt, '63.0000', accountId: 'acc-1'), {
        'choice': 'DEBT',
        'debtId': 'debt-1',
        'amount': '63.0000',
        'accountId': 'acc-1',
      });
      expect(allocation(goal, '63.0000', accountId: 'acc-1')!['accountId'], 'acc-1');
    });

    test('without one the body is the one an older phone sent', () {
      expect(allocation(debt, '63.0000'), {
        'choice': 'DEBT',
        'debtId': 'debt-1',
        'amount': '63.0000',
      });
      expect(allocation(goal, '63.0000', accountId: '')!.containsKey('accountId'), isFalse);
    });

    test('a roll-over never carries an account (the server answers 400)', () {
      expect(allocation(roll, '63.0000', accountId: 'acc-1'), {
        'choice': 'ROLL_OVER',
        'amount': '63.0000',
      });
    });
  });
}
