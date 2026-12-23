import 'package:budget_owl/features/accounts/domain/signed_balance.dart';
import 'package:budget_owl/features/accounts/presentation/balance_field.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

/// A balance as a figure and a side (#147): the same rules as the web's `signed-balance.spec.ts`.
void main() {
  group('toLedger', () {
    test("stores a card owing 523.10 as the ledger's negative", () {
      expect(toLedger('523.10', negative: true), '-523.10');
    });

    test('stores a card in credit as positive, and an overdrawn account as negative', () {
      expect(toLedger('12.50', negative: false), '12.50');
      expect(toLedger('80', negative: true), '-80');
    });

    test('leaves the figure as typed and never puts a minus on zero or nothing', () {
      expect(toLedger(' 12345678901234.5678 ', negative: true), '-12345678901234.5678');
      expect(toLedger('0.00', negative: true), '0.00');
      expect(toLedger('', negative: true), '');
      expect(toLedger('1,00', negative: true), '-1,00', reason: 'for the validator to refuse');
    });
  });

  group('fromLedger', () {
    test("reads a card's negative balance as owed, and positive as in credit", () {
      expect(fromLedger('-215.24', card: true), (figure: '215.24', negative: true));
      expect(fromLedger('40.00', card: true), (figure: '40.00', negative: false));
    });

    test('gives zero the side the type starts on', () {
      expect(fromLedger('0.0000', card: true), (figure: '0.0000', negative: true));
      expect(fromLedger('', card: false), (figure: '', negative: false));
    });

    test('round-trips with toLedger', () {
      for (final ledger in ['-523.10', '523.10', '0', '-0.5000']) {
        final split = fromLedger(ledger, card: true);
        expect(toLedger(split.figure, negative: split.negative), ledger);
      }
    });
  });

  group('readTypedSign', () {
    test('a minus on a balance is overdrawn; on what is owed, in credit', () {
      expect(readTypedSign('-50', card: false), (figure: '50', negative: true));
      expect(readTypedSign('-12.50', card: true), (figure: '12.50', negative: false));
    });

    test("a plus is the label's own side, and no sign leaves the figure alone", () {
      expect(readTypedSign('+12', card: true), (figure: '12', negative: true));
      expect(readTypedSign('523.10', card: true), (figure: '523.10', negative: null));
      expect(readTypedSign('5-2', card: false), (figure: '5-2', negative: null));
    });
  });

  group('BalanceController', () {
    test('follows the type until a side is chosen, then keeps it', () {
      final balance = BalanceController()..figure.text = '400';
      expect(balance.ledger, '400');
      balance.card = true;
      expect(balance.ledger, '-400', reason: 'a new card owes what was typed');
      balance
        ..choose(negative: false)
        ..card = false
        ..card = true;
      expect(balance.ledger, '400', reason: 'in credit was chosen, and stays');
      balance.dispose();
    });

    test('a figure filled with a sign keeps it whatever the type', () {
      final balance = BalanceController(card: true)..fill('-215.24');
      expect(balance.figure.text, '215.24');
      balance.card = false;
      expect(balance.ledger, '-215.24');
      balance.dispose();
    });

    test('a typed minus moves to the choice and leaves the box', () {
      final balance = BalanceController()
        ..figure.value = const TextEditingValue(
          text: '-75',
          selection: TextSelection.collapsed(offset: 3),
        )
        ..takeTypedSign();
      expect(balance.figure.text, '75');
      expect(balance.figure.selection.baseOffset, 2);
      expect(balance.negative, isTrue);
      expect(balance.ledger, '-75');
      balance.dispose();
    });
  });
}
