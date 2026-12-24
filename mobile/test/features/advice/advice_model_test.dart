import 'package:budget_owl/features/advice/domain/advice.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';

import '../../support/advice_shape.dart';

/// The advice as the phone reads it (#30, #31): amounts stay decimals, an unknown kind is skipped,
/// and a card's tips and line are found by its id.
void main() {
  MoneyAdvice read(Map<String, Object?> advice) => MoneyAdvice.fromJson({
    'period': '2026-08',
    'currency': 'USD',
    'today': '2026-08-20',
    ...advice,
  });

  test('reads Over by line by line, in decimals and never doubles', () {
    final advice = read({
      'overBy': overByOf(
        checkingId: 'c',
        checkingName: 'Checking',
        savingsId: 's',
        savingsName: 'Savings',
        cardId: 'amex',
        cardName: 'AMEX',
      ),
      'tips': <Object?>[],
    });

    final over = advice.overBy!;
    expect(over.amount.amount, Decimal.parse('250'));
    expect(over.planned.amount, Decimal.parse('20'));
    expect(over.accounts.first.coverFrom!.accountName, 'Savings');
    expect(over.accounts.first.isCard, isFalse);
    final card = advice.lineFor('amex')!;
    expect(card.isCard, isTrue);
    expect(card.flagged, isTrue);
    expect(card.owed!.amount, Decimal.parse('318.44'));
    expect(advice.lineFor('other'), isNull);
  });

  test('skips a kind it does not know, and finds a card’s tips', () {
    final advice = read({
      'overBy': null,
      'tips': [
        payCardTip(cardId: 'amex', cardName: 'AMEX', fromId: 'c', fromName: 'Checking'),
        cardSpendingTip(cardId: 'amex', cardName: 'AMEX'),
        {...cardSpendingTip(cardId: 'amex', cardName: 'AMEX'), 'kind': 'SOMETHING_NEWER'},
      ],
    });

    expect(advice.overBy, isNull);
    expect(advice.tips.map((t) => t.kind), [
      TipKind.payCardToAvoidInterest,
      TipKind.cardSpendingPastLeft,
    ]);
    expect(advice.tips.first.interest!.amount, Decimal.parse('7'));
    expect(advice.tips.first.days, 35);
    expect(advice.tips.every((t) => t.concerns('amex')), isTrue);
    expect(advice.tips.any((t) => t.concerns('visa')), isFalse);
  });
}
