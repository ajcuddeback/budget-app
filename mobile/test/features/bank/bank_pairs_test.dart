import 'package:flutter_test/flutter_test.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/features/bank/domain/bank_pairs.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import 'bank_test_support.dart';

/// Card payments and transfers matched between bank-linked accounts (ADR-0082).
void main() {
  testWidgets('Needs you lists what was matched, with Undo', (tester) async {
    final shape = BankShape(pairs: busyPairs());
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.text('Matched from your bank'));
    expect(
      find.textContaining(r'Paired the $500.00 card payment from Everyday Checking'),
      findsOneWidget,
    );
    await tapVisible(tester, find.text('Undo'));
    expect(shape.writes.single.$1, 'POST /api/bank-pairs/p-1/undo');
    await revealIn(tester, find.text('Undone. Both are back as they were.'));
    expect(find.text('Matched from your bank'), findsNothing);
  });

  testWidgets('Which account paid this? opens the accounts only when asked', (tester) async {
    final shape = BankShape(pairs: busyPairs());
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.text('Which account paid this?'));
    expect(find.textContaining(r'$250.00 into Citi'), findsOneWidget);
    expect(find.textContaining('Vault savings ·'), findsNothing);
    await tapVisible(tester, find.text('Choose the account'));
    await tapVisible(tester, find.textContaining('Vault savings ·'));
    expect(shape.writes.single.$1, 'POST /api/bank-pairs/rows/credit/answer');
    expect(shape.writes.single.$2, {'answer': 'PAIR', 'withTransactionId': 'from-savings'});
    await revealIn(tester, find.textContaining('Paired.'));
  });

  /// The overdraft from savings into checking whose checking side a rule filed (2026-12-30).
  Map<String, Object?> transferQuestion() => pairOverview(
    questions: [
      {
        'row': pairRow('overdraft-out', accountName: 'Joint Savings', amount: '-612.4000'),
        'candidates': [pairRow('overdraft-in', accountName: 'Joint Checking', amount: '612.4000')],
        'kind': 'IS_TRANSFER',
      },
    ],
  );

  test("a bank's card payment waiting for the card's side is a label, never a question", () {
    final overview = BankPairOverview.fromJson(
      pairOverview(
        waiting: [
          {
            'row': pairRow('bank-side', amount: '-184.2000'),
            'state': 'WAITING',
            'askFrom': '2026-08-25',
            'side': 'BANK',
          },
          {
            'row': pairRow('card-side', accountName: 'Citi', amount: '40.0000'),
            'state': 'WAITING',
            'askFrom': '2026-08-25',
          },
        ],
      ),
    );

    expect(overview.waitingForCardIds, {'bank-side'});
    expect(overview.waitingIds, {'card-side'});
    expect(overview.waitingAskFrom.keys, ['card-side']);
    expect(overview.needsYou, 0);
  });

  testWidgets('Is this a transfer to {account}? pairs it with one tap', (tester) async {
    final shape = BankShape(pairs: transferQuestion());
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.text('Is this a transfer to Joint Checking?'));
    expect(find.textContaining(r'$612.40 from Joint Savings'), findsOneWidget);
    expect(find.text('Choose the account'), findsNothing);
    await tapVisible(tester, find.text('Yes, pair them'));
    expect(shape.writes.single.$1, 'POST /api/bank-pairs/rows/overdraft-out/answer');
    expect(shape.writes.single.$2, {'answer': 'PAIR', 'withTransactionId': 'overdraft-in'});
    await revealIn(tester, find.textContaining('Paired.'));
  });

  testWidgets('No to Is this a transfer is None of these, remembered', (tester) async {
    final shape = BankShape(pairs: transferQuestion());
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.text('Is this a transfer to Joint Checking?'));
    await tapVisible(tester, find.text('No'));
    expect(shape.writes.single.$2, {'answer': 'NONE', 'withTransactionId': null});
  });

  testWidgets('a viewer reads Is this a transfer and has nothing to press', (tester) async {
    final shape = BankShape(pairs: transferQuestion());
    await bankPhone(tester, shape, who: 'viewer');
    await openBank(tester);
    await revealIn(tester, find.text('Is this a transfer to Joint Checking?'));
    expect(find.text('Yes, pair them'), findsNothing);
  });

  testWidgets('None of these and paid from outside are one tap each', (tester) async {
    final shape = BankShape(pairs: busyPairs());
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.text("Paid from an account Nightjar Budget doesn't track?"));
    // The one still waiting for the bank's side is not a question.
    expect(find.textContaining(r'$40.00'), findsNothing);
    await tapVisible(tester, find.text('Yes, mark it'));
    expect(shape.writes.single.$1, 'POST /api/bank-pairs/rows/ask/answer');
    expect(shape.writes.single.$2, {'answer': 'OUTSIDE', 'withTransactionId': null});
    await revealIn(tester, find.text('Marked as paid from outside. Card charges stay unpaid.'));
  });

  testWidgets('a stale answer says so in words', (tester) async {
    final shape = BankShape(pairs: busyPairs())
      ..refusals['/bank-pairs/rows'] = problem(409, 'bank-pair-stale');
    await bankPhone(tester, shape);
    await openBank(tester);
    await revealIn(tester, find.text('None of these'));
    await tapVisible(tester, find.text('None of these'));
    await revealIn(tester, find.text('That changed since you looked. Check the list again.'));
  });

  testWidgets('a viewer reads every question and has nothing to press', (tester) async {
    final shape = BankShape(pairs: busyPairs());
    await bankPhone(tester, shape, who: 'viewer');
    await openBank(tester);
    await revealIn(tester, find.text('Which account paid this?'));
    expect(find.text('Choose the account'), findsNothing);
    expect(find.text('Undo'), findsNothing);
    expect(find.text('Yes, mark it'), findsNothing);
  });

  testWidgets('a server a release behind draws none of it', (tester) async {
    await bankPhone(tester, BankShape());
    await openBank(tester);
    expect(find.text('Matched from your bank'), findsNothing);
    expect(find.text('Which account paid this?'), findsNothing);
  });

  testWidgets('Home says once what was matched, and a member may hide the line', (tester) async {
    final shape = BankShape(pairs: busyPairs());
    await bankPhone(tester, shape);
    await revealIn(tester, find.text('Nightjar Budget matched 1 thing from your bank'));
    await tapVisible(tester, find.text('Hide'));
    expect(shape.writes.single.$1, 'POST /api/bank-pairs/dismiss');
    expect(shape.writes.single.$2, {
      'ids': ['p-1'],
    });
    await settle(tester);
    expect(find.text('Nightjar Budget matched 1 thing from your bank'), findsNothing);
  });

  testWidgets('Home gives a viewer the line and nothing to hide', (tester) async {
    await bankPhone(tester, BankShape(pairs: busyPairs()), who: 'viewer');
    await revealIn(tester, find.text('Nightjar Budget matched 1 thing from your bank'));
    expect(find.text('Hide'), findsNothing);
  });

  testWidgets('the ledger says a card payment is waiting for the bank', (tester) async {
    final page =
        fixtureBody('demo', state: 'demo', path: '/api/transactions?page=0&size=50')! as JsonMap;
    final first = (page['content']! as List<Object?>).first! as JsonMap;
    final id = first['id']! as String;
    final shape = BankShape(
      pairs: pairOverview(
        waiting: [
          {
            'row': pairRow(id, accountName: 'Citi', amount: '40.0000'),
            'state': 'WAITING',
            'askFrom': '2026-08-25',
          },
        ],
      ),
    );
    final (_, server) = await bankPhone(tester, shape);
    server.transform = (path, body) {
      if (path != '/api/transactions' || body is! Map) return null;
      final rows = (body as JsonMap)['content']! as List<Object?>;
      return {
        ...body,
        'content': [
          {...rows.first! as JsonMap, 'categoryId': null, 'categoryName': null, 'synced': true},
          ...rows.skip(1),
        ],
      };
    };
    await openTab(tester, 'Transactions');
    await revealIn(tester, find.textContaining('Card payment · waiting for your bank account'));
    // The sheet says how it gets paired, and the day it asks (`askFrom`, the window's end).
    await tester.tap(find.textContaining('Card payment · waiting for your bank account'));
    await tester.pumpAndSettle();
    expect(
      find.textContaining('If nothing matches within 5 days, it asks you on Aug 25'),
      findsOneWidget,
    );
  });
}
