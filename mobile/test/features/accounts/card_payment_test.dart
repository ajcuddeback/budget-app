import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/domain/card_payment.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/check_in/domain/check_in.dart';
import 'package:budget_owl/features/debt/domain/debt.dart';
import 'package:budget_owl/l10n/gen/app_localizations_en.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';

/// The Pay a card models and the sentences said after it (docs/features/money-flow.md, "Pay a
/// card", #66), without a widget: what the server sends, what is worked out from it, what is said.
void main() {
  final l = AppLocalizationsEn();

  Account account(
    String id,
    String type,
    String balance, {
    String currency = 'USD',
    bool archived = false,
    String? name,
  }) => Account(
    id: id,
    name: name ?? id,
    type: type,
    currency: currency,
    balance: Money.fromWire(balance, currency),
    archived: archived,
    version: 0,
  );

  String money(Money value) => '${value.currency} ${value.amount}';

  group('owedOn', () {
    test('is the balance the other way up, exactly', () {
      expect(owedOn(account('a', 'CREDIT_CARD', '-1725.5000')), Decimal.parse('1725.5'));
      expect(owedOn(account('a', 'CREDIT_CARD', '-0.1000')), Decimal.parse('0.1'));
    });

    test('is zero for a card in credit or square', () {
      expect(owedOn(account('a', 'CREDIT_CARD', '25.0000')), Decimal.zero);
      expect(owedOn(account('a', 'CREDIT_CARD', '0.0000')), Decimal.zero);
      expect(owedOn(account('a', 'CREDIT_CARD', '-0.0000')), Decimal.zero);
    });

    test('keeps a very large balance exact', () {
      expect(
        plainAmount(owedOn(account('a', 'CREDIT_CARD', '-123456789012345.6789'))),
        '123456789012345.6789',
      );
    });
  });

  test('payableCards lists open cards only, those that owe first, the most owed on top', () {
    final cards = payableCards([
      account('checking', 'CHECKING', '900'),
      account('zeta', 'CREDIT_CARD', '0'),
      account('small', 'CREDIT_CARD', '-20'),
      account('old', 'CREDIT_CARD', '-500', archived: true),
      account('big', 'CREDIT_CARD', '-300.25'),
      account('alpha', 'CREDIT_CARD', '10'),
    ]);

    expect([for (final c in cards) c.id], ['big', 'small', 'alpha', 'zeta']);
  });

  test('paidFromChoices offers open accounts that are not cards, in the card currency', () {
    final choices = paidFromChoices([
      account('checking', 'CHECKING', '900'),
      account('euros', 'CHECKING', '5', currency: 'EUR'),
      account('closed', 'SAVINGS', '5', archived: true),
      account('card', 'CREDIT_CARD', '-5'),
      account('cash', 'CASH', '5'),
    ], 'USD');

    expect([for (final a in choices) a.id], ['checking', 'cash']);
  });

  test('a quick choice has a figure only when there is one to offer', () {
    final owed = Decimal.parse('120.5');
    final minimum = Money.fromWire('35.0000', 'USD');

    expect(amountFor(AmountChoice.balance, owed, null), '120.50');
    expect(amountFor(AmountChoice.balance, Decimal.zero, null), isNull);
    expect(amountFor(AmountChoice.minimum, owed, minimum), '35.00');
    expect(amountFor(AmountChoice.minimum, owed, null), isNull);
    expect(amountFor(AmountChoice.other, owed, minimum), isNull);
  });

  test('lumpTotal adds exactly and says nothing while a row is not an amount', () {
    expect(lumpTotal(['0.1', '0.2']), Decimal.parse('0.3'));
    expect(lumpTotal(['10', '']), isNull);
    expect(lumpTotal([]), isNull);
    expect(lumpTotal(['10', 'abc']), isNull);
    expect(lumpTotal(['10', '0']), isNull);
  });

  test('the request body is the web’s, with amounts as strings', () {
    expect(
      cardPaymentsBody(
        fromAccountId: 'chk',
        date: '2026-08-20',
        cards: const [
          CardAmount(accountId: 'a', amount: '300.00'),
          CardAmount(accountId: 'b', amount: '35'),
        ],
      ),
      {
        'fromAccountId': 'chk',
        'date': '2026-08-20',
        'cards': [
          {'accountId': 'a', 'amount': '300.00'},
          {'accountId': 'b', 'amount': '35'},
        ],
      },
    );
  });

  group('what a payment did besides', () {
    test('says the debt plan counted it, and which bill was marked paid', () {
      final lines = effectLines(
        const CardPaymentEffects(
          debtPaymentId: 'dp-1',
          billPaid: BillPaid(billId: 'b', name: 'Amex payment'),
        ),
        l,
      );

      expect(lines, ['Counted in your debt plan.', 'Amex payment bill marked paid.']);
    });

    test('gives the reason a debt refused, and a general one for a reason it has not heard', () {
      expect(effectLines(const CardPaymentEffects(debtNotUpdated: 'invalid-date'), l), [
        "Your debt plan wasn't updated: that date isn't one it can take.",
      ]);
      expect(effectLines(const CardPaymentEffects(debtNotUpdated: 'conflict'), l), [
        "Your debt plan wasn't updated: that debt has as many payments as it can hold.",
      ]);
      expect(effectLines(const CardPaymentEffects(debtNotUpdated: 'currency-mismatch'), l), [
        "Your debt plan wasn't updated: the debt is in a different currency from the card.",
      ]);
      expect(effectLines(const CardPaymentEffects(debtNotUpdated: 'something-new'), l), [
        "Your debt plan wasn't updated.",
      ]);
    });

    test('says nothing for a server a release behind, which sends none of it', () {
      expect(effectLines(const CardPaymentEffects(), l), isEmpty);
      expect(CardPaymentEffects.fromJson(<String, Object?>{}).billPaid, isNull);
    });
  });

  group('the toast', () {
    CardPaymentsResponse response(Map<String, Object?> body) => CardPaymentsResponse.fromJson(body);

    test('one card: the money, then what else it did', () {
      final lines = lumpSumNotice(
        response({
          'groupId': null,
          'total': '300.0000',
          'currency': 'USD',
          'payments': [
            {
              'accountId': 'amex',
              'transferGroupId': 't1',
              'amount': '300.0000',
              'debtPaymentId': 'dp',
              'debtNotUpdated': null,
              'billPaid': {'billId': 'b', 'name': 'Amex payment'},
            },
          ],
        }),
        nameOf: (id) => id == 'amex' ? 'Amex' : '',
        fallbackCurrency: 'EUR',
        l: l,
        money: money,
      );

      expect(lines, [
        'Paid Amex USD 300.',
        'Counted in your debt plan.',
        'Amex payment bill marked paid.',
      ]);
    });

    test('a lump sum: the total, and each extra says whose card it is', () {
      final lines = lumpSumNotice(
        response({
          'groupId': 'g1',
          'total': '350.0000',
          'payments': [
            {
              'accountId': 'amex',
              'transferGroupId': 't1',
              'amount': '300.0000',
              'debtPaymentId': 'dp',
              'debtNotUpdated': null,
              'billPaid': null,
            },
            {
              'accountId': 'visa',
              'transferGroupId': 't2',
              'amount': '50.0000',
              'debtPaymentId': null,
              'debtNotUpdated': 'conflict',
              'billPaid': null,
            },
          ],
        }),
        nameOf: (id) => id == 'amex' ? 'Amex' : 'Visa',
        fallbackCurrency: 'EUR',
        l: l,
        money: money,
      );

      expect(lines, [
        'Paid 2 cards, EUR 350 in all.',
        'Amex: Counted in your debt plan.',
        "Visa: Your debt plan wasn't updated: that debt has as many payments as it can hold.",
      ]);
    });

    test('Pay from says its own sentence, then the same extras', () {
      final lines = payFromNotice(
        Money.fromWire('80.00', 'USD'),
        const CardPaymentEffects(debtPaymentId: 'dp'),
        l: l,
        money: money,
      );

      expect(lines, ['Payment of USD 80 recorded.', 'Counted in your debt plan.']);
    });

    test('an amount that is not one is refused rather than shown', () {
      expect(
        () => response({'groupId': null, 'total': '1e9', 'payments': <Object?>[]}),
        throwsA(isA<UnexpectedJson>()),
      );
    });
  });

  group('the fields a server a release behind does not send', () {
    test('a debt payment from a card payment names its account', () {
      final payment = DebtPayment.fromJson({
        'id': 'p',
        'paidDate': '2026-08-20',
        'currency': 'USD',
        'amount': '10.0000',
        'interest': '1.0000',
        'principal': '9.0000',
        'balanceAfter': '90.0000',
        'provenance': 'USER_LOGGED',
        'fromCardPayment': {'transferGroupId': 'tg', 'fromAccountName': 'SoFi Checking'},
      });

      expect(payment.fromCardPayment?.fromAccountName, 'SoFi Checking');
      expect(payment.fromCardPayment?.transferGroupId, 'tg');
    });

    test('a bill occurrence paid by a card payment says which and when', () {
      final occurrence = BillOccurrence.fromJson({
        'billId': 'b',
        'dueDate': '2026-08-03',
        'expectedAmount': '50.0000',
        'status': 'PAID',
        'statusSource': 'AUTO_MATCHED',
        'recorded': true,
        'overdue': false,
        'surprising': false,
        'paidByCardPayment': {'transferGroupId': 'tg', 'date': '2026-08-03'},
      });

      expect(occurrence.paidByCardPayment?.date.iso, '2026-08-03');
    });

    test('a check-in card due reads its figures, and a null minimum', () {
      final due = CardDue.fromJson({
        'accountId': 'amex',
        'name': 'Amex',
        'dueDate': '2026-08-24',
        'owed': {'amount': '412.8000', 'currency': 'USD'},
        'minimumPayment': null,
        'currency': 'USD',
      });

      expect(due.owed, Money.fromWire('412.8000', 'USD'));
      expect(due.minimumPayment, isNull);
      expect(due.dueDate.iso, '2026-08-24');
    });
  });
}
