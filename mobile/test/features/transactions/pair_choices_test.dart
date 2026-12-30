import 'package:flutter_test/flutter_test.dart';
import 'package:nightjar/features/transactions/domain/pair_choices.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';

import '../../support/pair_shape.dart';

/// The hand pairing's list (rule 12, amended 2026-12-30): the same rules as the web's pair-choices.
void main() {
  Transaction row(Map<String, Object?> json, [Map<String, Object?> over = const {}]) =>
      Transaction.fromJson({...json, ...over});

  final out = row(overdraftOut);
  final exact = row(overdraftIn);
  final further = row(overdraftIn, {'id': 'further', 'date': '2026-08-11'});
  final refund = row(overdraftIn, {'id': 'refund', 'amount': '4.2000', 'date': '2026-08-21'});
  final card = row(cardSpend);
  final leg = row(overdraftIn, {'id': 'leg', 'transfer': true, 'transferGroupId': 'g1'});
  final correction = row(overdraftIn, {'id': 'fix', 'balanceCorrection': true});
  final sameAccount = row(overdraftOut, {'id': 'same', 'amount': '612.4000'});
  final typed = row(overdraftIn, {'id': 'typed', 'synced': false});
  final ledger = [refund, card, exact, leg, correction, sameAccount, typed, further];

  test('lists only rows the pair would take: another account, the other way, not a leg', () {
    final ids = [for (final c in pairChoices(out, ledger)) c.row.id];

    expect(ids, isNot(contains(cardSpendId)));
    expect(ids, isNot(contains('leg')));
    expect(ids, isNot(contains('fix')));
    expect(ids, isNot(contains('same')));
    expect(couldPair(out, card), isFalse);
  });

  test('puts the exact other half first, nearest date first, tagged; then ledger order', () {
    final choices = pairChoices(out, ledger);

    expect([for (final c in choices) c.row.id], [overdraftInId, 'further', 'refund', 'typed']);
    expect([for (final c in choices) c.sameAmount], [true, true, false, false]);
  });

  test("takes the server's suggestion, so a match off the page still leads", () {
    final choices = pairChoices(out, [refund], suggestions: [exact]);

    expect(
      [for (final c in choices) (c.row.id, c.sameAmount)],
      [(overdraftInId, true), ('refund', false)],
    );
  });

  test('never ranks for a typed or imported row (rule 12)', () {
    final typedOut = row(overdraftOut, {'id': 'typed-out', 'synced': false});

    final choices = pairChoices(typedOut, ledger, suggestions: [exact]);

    expect(choices.every((c) => !c.sameAmount), isTrue);
    expect([for (final c in choices) c.row.id], ['refund', overdraftInId, 'typed', 'further']);
  });

  test('keeps a row in another currency listed, unranked: a transfer may cross currencies', () {
    final euros = row(overdraftIn, {'id': 'eur', 'currency': 'EUR'});

    final choices = pairChoices(out, [euros]);

    expect(choices.single.row.id, 'eur');
    expect(choices.single.sameAmount, isFalse);
  });
}
