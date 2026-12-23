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
    expect(find.text('Same one?'), findsOneWidget);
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

  testWidgets('Skip asks first, and a stale question says so', (tester) async {
    final shape = BankShape(questions: [question()])
      ..refusals['/answer'] = problem(409, 'bank-match-stale');
    await bankPhone(tester, shape);
    await openBank(tester);
    await tapVisible(tester, find.text('Skip'));
    expect(shape.writes, isEmpty);
    await tester.tap(find.descendant(of: find.byType(AlertDialog), matching: find.text('Skip')));
    await settle(tester);
    await revealIn(tester, find.text('The bank rows changed. Check your choice and try again.'));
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
