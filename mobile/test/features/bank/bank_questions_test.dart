import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import 'bank_test_support.dart';

void main() {
  testWidgets('Same one sends the token it was shown, and the list empties', (tester) async {
    final shape = BankShape(questions: [question()]);
    await bankPhone(tester, shape);
    await openBank(tester);
    expect(find.text('Needs you'), findsOneWidget);
    expect(find.text('Skip keeps the bank row out for good.'), findsOneWidget);
    expect(find.text('SQ *BLUE BOTTLE'), findsOneWidget);
    expect(find.text("Same one takes the bank's date."), findsOneWidget);
    await tapVisible(tester, find.text('Same one'));
    expect(shape.writes.single.$1, 'POST /api/bank-matches/q-1/answer');
    expect(shape.writes.single.$2, {'answer': 'SAME', 'matchToken': 'token-of-q-1'});
    expect(find.text('SQ *BLUE BOTTLE'), findsNothing);
    expect(find.text('Matched to your entry.'), findsOneWidget);
  });

  testWidgets('a match that cannot be adopted offers only New one and Skip', (tester) async {
    await bankPhone(tester, BankShape(questions: [question(matched: false)]));
    await openBank(tester);
    expect(find.text('Same one'), findsNothing);
    expect(find.text('The entry it looked like has changed or gone.'), findsOneWidget);
    expect(find.text('New one'), findsOneWidget);
  });

  testWidgets("a changed amount shows yours and the bank's, and Same one takes it", (tester) async {
    final shape = BankShape(questions: [question(recordedAmount: '-36.0000', adoptsAmount: true)]);
    await bankPhone(tester, shape);
    await openBank(tester);
    expect(find.textContaining("Your \$36.00 \uFFFC bank's \$42.50"), findsOneWidget);
    await tapVisible(tester, find.text('Same one'));
    expect(shape.writes.single.$2, {'answer': 'SAME', 'matchToken': 'token-of-q-1'});
  });

  testWidgets('a bill payment keeps its amount: one line says why, and no Same one', (
    tester,
  ) async {
    await bankPhone(
      tester,
      BankShape(
        questions: [question(recordedAmount: '-36.0000', sameOffered: false, amountHeldBy: 'BILL')],
      ),
    );
    await openBank(tester);
    expect(find.textContaining("Your \$36.00 \uFFFC bank's \$42.50"), findsOneWidget);
    expect(
      find.text('It paid a bill, so its amount stays. Change it on the bill first.'),
      findsOneWidget,
    );
    expect(find.text('That entry already came from a bank or file.'), findsNothing);
    expect(find.text('Same one'), findsNothing);
    expect(find.text('New one'), findsOneWidget);
  });

  testWidgets('an exact match shows no change', (tester) async {
    await bankPhone(tester, BankShape(questions: [question()]));
    await openBank(tester);
    expect(find.textContaining('→'), findsNothing);
  });

  testWidgets('Skip asks first, and a stale question says so', (tester) async {
    final shape = BankShape(questions: [question()])
      ..refusals['/answer'] = problem(409, 'bank-match-stale');
    await bankPhone(tester, shape);
    await openBank(tester);
    await tapVisible(tester, find.text('Skip for good'));
    expect(shape.writes, isEmpty);
    expect(find.bySemanticsLabel('Skip this for good?'), findsOneWidget);
    await tapVisible(tester, find.text('Cancel'));
    expect(find.text('Yes, skip it'), findsNothing);
    expect(shape.writes, isEmpty);

    await tapVisible(tester, find.text('Skip for good'));
    await tapVisible(tester, find.text('Yes, skip it'));
    expect(shape.writes.single.$2, {'answer': 'SKIP', 'matchToken': 'token-of-q-1'});
    await revealIn(tester, find.text('The bank rows changed. Check your choice and try again.'));
  });

  testWidgets('a row recorded after the bank brought it in says so, and keeping yours', (
    tester,
  ) async {
    final shape = BankShape(questions: [question(bankRowId: 'row-bank')]);
    await bankPhone(tester, shape);
    await openBank(tester);
    expect(find.text('You recorded this after the bank brought it in.'), findsOneWidget);
    expect(find.text('Keep both'), findsOneWidget);
    expect(find.text("Remove the bank's copy"), findsOneWidget);
    // The hint is about held rows, and there are none.
    expect(find.text('Skip keeps the bank row out for good.'), findsNothing);
    await tapVisible(tester, find.text("Keep yours, with the bank's details"));
    expect(shape.writes.single.$2, {'answer': 'SAME', 'matchToken': 'token-of-q-1'});
    expect(find.text("Kept yours and removed the bank's copy."), findsOneWidget);
  });

  testWidgets("removing the bank's copy asks first", (tester) async {
    final shape = BankShape(questions: [question(bankRowId: 'row-bank')]);
    await bankPhone(tester, shape);
    await openBank(tester);
    await tapVisible(tester, find.text("Remove the bank's copy"));
    expect(find.textContaining('with any category you gave it'), findsOneWidget);
    expect(shape.writes, isEmpty);
    await tester.tap(find.widgetWithText(OutlinedButton, "Remove the bank's copy"));
    await settle(tester);
    expect(shape.writes.single.$2, {'answer': 'SKIP', 'matchToken': 'token-of-q-1'});
  });

  testWidgets('rows that no longer match can only both be kept', (tester) async {
    await bankPhone(
      tester,
      BankShape(questions: [question(bankRowId: 'row-bank', matched: false)]),
    );
    await openBank(tester);
    expect(find.text('Keep both'), findsOneWidget);
    expect(find.text("Remove the bank's copy"), findsNothing);
    expect(find.text("Keep yours, with the bank's details"), findsNothing);
  });

  testWidgets('the weekly check-in asks them in its first step', (tester) async {
    final shape = BankShape(questions: [question()]);
    final server = FixtureServer.load('check-in', state: 'prepaid')..bank = shape.call;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('SQ *BLUE BOTTLE'));
    await tapVisible(tester, find.text('New one'));
    expect(shape.writes.single.$1, 'POST /api/bank-matches/q-1/answer');
  });

  testWidgets("the step heading and Home's card count the bank's questions", (tester) async {
    final shape = BankShape(questions: [question()]);
    final server = FixtureServer.load('check-in', state: 'not-started')
      ..bank = shape.call
      ..transform = (path, body) =>
          path == '/api/check-ins/current' ? withBankQuestions(body, 1) : null;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await revealIn(tester, find.textContaining('4 waiting on you.'));
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('2 things to look at'));
  });
}
