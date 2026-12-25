import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/moves.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/investment_shape.dart';
import '../plans_harness.dart';

/// Money moved to and from an investment (#161): the models at the boundary, and the investment's
/// growth line and *Add or take out money* sheet through the widget tree.
void main() {
  group('the models', () {
    test("keep every amount as the server's string, and read an unknown rule as a value entry", () {
      final moves = Moves.fromJson(InvestmentFake(moves: true).movesBody);

      expect(moves.putIn.amount.toString(), '500');
      expect(moves.growth!.amount.toString(), '212.01');
      expect(moves.valueRule, ValueRule.cashLine);
      expect(moves.moves.first.contribution, isFalse);
      expect(moves.count, 2);
      expect(ValueRule.parse('SOMETHING_NEW'), ValueRule.valueEntry);
      expect(ValueRule.parse('FROM_BANK'), ValueRule.fromBank);
    });

    test('refuse an amount sent as a number, and read a missing growth as unknown', () {
      final number = InvestmentFake(moves: true).movesBody..['putIn'] = 500;
      expect(() => Moves.fromJson(number), throwsA(isA<UnexpectedJson>()));

      final unknown = InvestmentFake(moves: true).movesBody..['growth'] = null;
      expect(Moves.fromJson(unknown).growth, isNull);
    });
  });

  group('the screen', () {
    late InvestmentFake fake;

    Future<Plans> open(WidgetTester tester, {InvestmentFake? investments, String who = 'owner'}) {
      fake = investments ?? InvestmentFake(canWrite: who != 'viewer', moves: true);
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: who == 'viewer' ? 'viewer' : 'plans',
        prepare: (FixtureServer s) => fake.installOn(s),
        on: (p) async {
          await p.tap('More');
          await p.tap('Assets');
          await tapVisible(tester, find.widgetWithText(Tab, 'Investments'));
          await tapVisible(tester, find.widgetWithText(TextButton, 'Holdings').first);
        },
      );
    }

    const sentence =
        r'Since Jul 20, 2026 you put in $500.00, took out $100.00, and it grew $212.01 (worked out).';

    testWidgets('says in one sentence what went in, came out and grew, and it opens the moves', (
      tester,
    ) async {
      await open(tester);

      expect(find.text(sentence), findsOneWidget);
      await tapVisible(tester, find.text(sentence));
      expect(find.text('Added from Everyday Checking'), findsOneWidget);
      expect(find.text('Taken out to Everyday Checking'), findsOneWidget);
    });

    testWidgets('Add money records the account, the amount and the day, and says what it did', (
      tester,
    ) async {
      await open(tester);

      await revealIn(tester, find.widgetWithText(OutlinedButton, 'Add or take out money'));
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Add or take out money'));
      expect(find.text('Its cash goes up or down by this.'), findsOneWidget);
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount (USD)'), '500');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Add money'));

      final (route, sent) = fake.writes.single;
      expect(route, 'POST /api/assets/ast-0201/moves');
      expect(sent, containsPair('kind', 'CONTRIBUTION'));
      expect(sent, containsPair('amount', '500'));
      expect(sent, containsPair('date', '2026-08-20'));
      expect(find.textContaining(r'Added $500.00 from'), findsOneWidget);
    });

    testWidgets('Take money out sends a withdrawal', (tester) async {
      await open(tester);

      await revealIn(tester, find.widgetWithText(OutlinedButton, 'Add or take out money'));
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Add or take out money'));
      await tapVisible(tester, find.text('Take money out'));
      await tester.enterText(find.widgetWithText(TextFormField, 'Amount (USD)'), '40.5');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Take money out'));

      expect(fake.writes.single.$2, containsPair('kind', 'WITHDRAWAL'));
    });

    testWidgets('undoes a move from the list', (tester) async {
      await open(tester);

      await tapVisible(tester, find.text(sentence));
      await tapVisible(tester, find.widgetWithText(TextButton, 'Undo').first);

      expect(fake.writes.single.$1, 'DELETE /api/assets/ast-0201/moves/mov-2');
      expect(find.text('Undone.'), findsOneWidget);
    });

    testWidgets('a viewer reads the sentence and has nothing that moves money', (tester) async {
      await open(tester, who: 'viewer');

      expect(find.text(sentence), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Add or take out money'), findsNothing);
      await tapVisible(tester, find.text(sentence));
      expect(find.widgetWithText(TextButton, 'Undo'), findsNothing);
    });

    testWidgets('a server without moves shows none of it', (tester) async {
      await open(tester, investments: InvestmentFake());

      expect(find.text(sentence), findsNothing);
      expect(find.widgetWithText(OutlinedButton, 'Add or take out money'), findsNothing);
    });
  });
}
