import 'package:budget_owl/features/import/data/statement_file.dart';
import 'package:budget_owl/features/import/domain/import_questions.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/import_questions_shape.dart';
import 'import_test.dart' show FakePicker, recordedFile;

/// The two questions an import asks per row (#57 Same one / New one / Skip, #65 card payments;
/// file-import.md rule 13), against the recorded OFX preview with the new fields added by hand
/// (import_questions_shape.dart). What the phone **sent** is read from the commit it was
/// answered by: the recordings hold only the older protocol's.
void main() {
  const confirm3 = 'Import 3 transactions into Everyday Checking •4417';
  const confirm4 = 'Import 4 transactions into Everyday Checking •4417';

  /// Opens Import and previews the recorded OFX file, with [shape] applied to the preview.
  Future<(FixtureServer, ImportCommits)> preview(
    WidgetTester tester, {
    Object? Function(String path, Object? body)? shape,
    Map<String, Object?>? batch,
    int? undoStatus,
  }) async {
    final server = FixtureServer.load('import', state: 'ready')..transform = shape;
    final commits = ImportCommits(server, batch: batch, undoStatus: undoStatus);
    await pumpApp(
      tester,
      TestPhone(server: server)..signedIn('owner'),
      overrides: [
        statementPickerProvider.overrideWithValue(
          FakePicker(PickedStatement(bytes: recordedFile('OFX'), name: 'aug.ofx')),
        ),
      ],
    );
    await tester.tap(find.text('More'));
    await settle(tester);
    await tapVisible(tester, find.text('Import'));
    await tapVisible(tester, find.text('Choose an account'));
    await tapVisible(tester, find.text('Everyday Checking •4417').last);
    await tapVisible(tester, find.text('Choose a file'));
    await tapVisible(tester, find.text('Preview the import'));
    return (server, commits);
  }

  Future<void> tapText(WidgetTester tester, String text) =>
      tapVisible(tester, find.text(text).last);

  FilledButton confirm(WidgetTester tester, String label) =>
      tester.widget<FilledButton>(find.widgetWithText(FilledButton, label));

  String? chosen(WidgetTester tester) =>
      tester.widget<RadioGroup<String>>(find.byType(RadioGroup<String>).first).groupValue;

  SameOne? answerShown(WidgetTester tester) =>
      tester.widget<RadioGroup<SameOne>>(find.byType(RadioGroup<SameOne>)).groupValue;

  Future<void> typeAmount(WidgetTester tester, int part, String text) async {
    await tester.enterText(find.widgetWithText(TextField, 'Amount for part $part'), text);
    await tester.pump();
  }

  Object? Function(String, Object?) cards({
    String? suggested,
    List<Map<String, Object?>> some = const [travelCard, visaCard],
    bool truncated = false,
    int row = 3,
    String amount = '-300.0000',
  }) => previewWith(
    cardPayments: [bankCardRow(row: row, amount: amount, suggested: suggested, cards: some)],
    truncated: truncated,
  );

  group('Same one, New one or Skip', () {
    testWidgets('names both rows, and Skip is the answer until the person gives another', (
      tester,
    ) async {
      final (server, commits) = await preview(tester);

      expect(find.text('Same one?'), findsOneWidget);
      expect(find.text('Is this the one you recorded?'), findsOneWidget);
      expect(find.text('On the statement'), findsOneWidget);
      expect(find.text('You recorded'), findsOneWidget);
      expect(find.text('CORNER KITCHEN'), findsOneWidget);
      expect(find.text('Corner Kitchen'), findsOneWidget);
      expect(answerShown(tester), SameOne.skip);
      expect(find.text('Same one'), findsOneWidget);
      expect(find.text('New one'), findsOneWidget);
      expect(find.text('Skip'), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsNothing, reason: 'asked, not ticked');
      expect(confirm(tester, confirm3).onPressed, isNotNull);

      await tapText(tester, confirm3);

      expect(commits.sent.single['answers'], [
        {'row': 2, 'sameOne': 'SKIP'},
      ]);
      expect(commits.sent.single.containsKey('overrides'), isFalse);
      expect(server.state, 'imported');
    });

    testWidgets('Same one says what the recorded row keeps, and is sent', (tester) async {
      final (_, commits) = await preview(tester);

      await tapVisible(tester, find.text('Same one'));

      expect(answerShown(tester), SameOne.same);
      expect(
        find.text("Your row keeps its category and note, and takes the statement's date."),
        findsOneWidget,
      );
      expect(find.text('Import 3 transactions into Everyday Checking •4417'), findsOneWidget);
      await tapText(tester, confirm3);
      expect(commits.sent.single['answers'], [
        {'row': 2, 'sameOne': 'SAME'},
      ]);
    });

    testWidgets('New one counts the row, and a changed mind goes back to Skip', (tester) async {
      await preview(tester);

      await tapVisible(tester, find.text('New one'));
      expect(find.text(confirm4), findsOneWidget);
      await tapVisible(tester, find.text('Skip'));
      expect(find.text(confirm3), findsOneWidget);
    });

    testWidgets('Same one is hidden when the server will not take it, and says why', (
      tester,
    ) async {
      final (_, commits) = await preview(tester, shape: previewWith(sameOffered: false));

      expect(find.text('Same one'), findsNothing);
      expect(find.text('New one'), findsOneWidget);
      expect(find.text('Skip'), findsOneWidget);
      expect(
        find.text("The recorded row came from a statement, so it can't be matched again."),
        findsOneWidget,
      );
      await tapText(tester, confirm3);
      expect(commits.sent.single['answers'], [
        {'row': 2, 'sameOne': 'SKIP'},
      ]);
    });

    testWidgets('a server a release behind asks nothing: the checkbox, and the older request', (
      tester,
    ) async {
      // No ImportCommits here: the recorded commit is the older protocol's, `overrides` and no
      // `answers`, and the fake matches a body exactly, so a match is the proof.
      final server = FixtureServer.load('import', state: 'ready')
        ..transform = previewWith(olderServer: true);
      await pumpApp(
        tester,
        TestPhone(server: server)..signedIn('owner'),
        overrides: [
          statementPickerProvider.overrideWithValue(
            FakePicker(PickedStatement(bytes: recordedFile('OFX'), name: 'aug.ofx')),
          ),
        ],
      );
      await tester.tap(find.text('More'));
      await settle(tester);
      await tapVisible(tester, find.text('Import'));
      await tapVisible(tester, find.text('Choose an account'));
      await tapVisible(tester, find.text('Everyday Checking •4417').last);
      await tapVisible(tester, find.text('Choose a file'));
      await tapVisible(tester, find.text('Preview the import'));

      expect(find.text('Same one?'), findsNothing);
      expect(find.text('Card payments'), findsNothing);
      await tapVisible(tester, find.byType(CheckboxListTile).first);
      await tapText(tester, confirm4);

      expect(server.state, 'imported');
      expect(server.misses, isEmpty);
    });
  });

  group('card payments', () {
    testWidgets('a suggested card is pre-selected, marked, and sent without the person asking', (
      tester,
    ) async {
      final (_, commits) = await preview(tester, shape: cards(suggested: 'acc-travel-card'));

      expect(find.text('Card payments'), findsOneWidget);
      expect(find.text(r'Card payment, $300.00 on Aug 5, 2026: which card?'), findsOneWidget);
      expect(find.text('AMEX EPAYMENT'), findsOneWidget);
      expect(chosen(tester), 'card:acc-travel-card');
      expect(find.text('suggested'), findsOneWidget);
      expect(find.text('Split across cards'), findsOneWidget);
      expect(find.text('Not a card payment'), findsOneWidget);
      expect(find.textContaining('more to import'), findsNothing);

      await tapText(tester, confirm3);

      expect(commits.sent.single['cardPayments'], [
        {'row': 3, 'kind': 'CARD', 'cardAccountId': 'acc-travel-card'},
      ]);
    });

    testWidgets("a card with its own matching row asks 'same payment?', ticked, and sends PAIR", (
      tester,
    ) async {
      final (_, commits) = await preview(tester, shape: cards(suggested: 'acc-visa'));

      const label = 'Same payment as the one on Everyday Visa on Aug 6, 2026';
      expect(find.text(label), findsOneWidget);
      expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isTrue);
      await tapText(tester, confirm3);
      expect(commits.sent.single['cardPayments'], [
        {'row': 3, 'kind': 'PAIR', 'cardAccountId': 'acc-visa'},
      ]);
    });

    testWidgets('unticking the pairing sends CARD for that card instead', (tester) async {
      final (_, commits) = await preview(tester, shape: cards(suggested: 'acc-visa'));

      await tapVisible(tester, find.byType(CheckboxListTile));
      await tapText(tester, confirm3);

      expect(commits.sent.single['cardPayments'], [
        {'row': 3, 'kind': 'CARD', 'cardAccountId': 'acc-visa'},
      ]);
    });

    testWidgets('with no suggestion nothing is selected, and the commit waits', (tester) async {
      final (_, commits) = await preview(tester, shape: cards());

      expect(chosen(tester), isNull);
      expect(find.text('Answer 1 more to import.'), findsOneWidget);
      expect(confirm(tester, confirm3).onPressed, isNull);

      await tapVisible(tester, find.text('Travel Card •8820'));

      expect(find.textContaining('more to import'), findsNothing);
      expect(confirm(tester, confirm3).onPressed, isNotNull);
      await tapText(tester, confirm3);
      expect(commits.sent.single['cardPayments'], [
        {'row': 3, 'kind': 'CARD', 'cardAccountId': 'acc-travel-card'},
      ]);
    });

    testWidgets('Not a card payment is an answer, and is sent', (tester) async {
      final (_, commits) = await preview(tester, shape: cards(suggested: 'acc-travel-card'));

      await tapVisible(tester, find.text('Not a card payment'));
      await tapText(tester, confirm3);

      expect(commits.sent.single['cardPayments'], [
        {'row': 3, 'kind': 'NOT_CARD'},
      ]);
    });

    testWidgets('a split waits until its parts add up exactly, then sends them as strings', (
      tester,
    ) async {
      final (_, commits) = await preview(tester, shape: cards(suggested: 'acc-travel-card'));

      await tapVisible(tester, find.text('Split across cards'));
      expect(find.text('Card for part 1'), findsOneWidget);
      expect(find.text('Card for part 2'), findsOneWidget);
      expect(find.text(r'Left to assign: $300.00'), findsOneWidget);
      expect(confirm(tester, confirm3).onPressed, isNull);
      expect(find.text('Answer 1 more to import.'), findsOneWidget);
      expect(find.text('Remove part'), findsNothing, reason: 'two is the least');

      await typeAmount(tester, 1, '100');
      expect(find.text(r'Left to assign: $200.00'), findsOneWidget);
      await typeAmount(tester, 2, '250.50');
      expect(
        find.text('Left to assign: \u2212\u2060\$50.50'),
        findsOneWidget,
        reason: 'over, said so',
      );
      expect(confirm(tester, confirm3).onPressed, isNull);

      await typeAmount(tester, 2, '200');
      expect(find.text('The parts add up.'), findsOneWidget);
      expect(confirm(tester, confirm3).onPressed, isNotNull);

      await tapText(tester, confirm3);
      expect(commits.sent.single['cardPayments'], [
        {
          'row': 3,
          'kind': 'SPLIT',
          'parts': [
            {'cardAccountId': 'acc-travel-card', 'amount': '100'},
            {'cardAccountId': 'acc-visa', 'amount': '200'},
          ],
        },
      ]);
    });

    testWidgets('a split is exact where a double is not: 0.1 and 0.2 make 0.30', (tester) async {
      final (_, commits) = await preview(
        tester,
        shape: cards(suggested: 'acc-travel-card', amount: '-0.3000'),
      );

      await tapVisible(tester, find.text('Split across cards'));
      await typeAmount(tester, 1, '0.1');
      await typeAmount(tester, 2, '0.2');

      expect(find.text('The parts add up.'), findsOneWidget);
      await tapText(tester, confirm3);
      expect(
        (commits.sent.single['cardPayments']! as List<Object?>).single,
        containsPair('kind', 'SPLIT'),
      );
    });

    testWidgets('parts must be positive decimals with at most four places, and cards differ', (
      tester,
    ) async {
      await preview(tester, shape: cards(suggested: 'acc-travel-card'));

      await tapVisible(tester, find.text('Split across cards'));
      for (final bad in ['abc', '-100', '0', '100.12345', '1e2', '']) {
        await typeAmount(tester, 1, bad);
        await typeAmount(tester, 2, '200');
        expect(find.text('The parts add up.'), findsNothing, reason: '"$bad" is not a part');
        expect(confirm(tester, confirm3).onPressed, isNull);
      }
    });

    testWidgets('a split takes up to five cards, one part each, and parts can be removed', (
      tester,
    ) async {
      const third = {'accountId': 'acc-third', 'name': 'Third Card', 'lastFour': null};
      await preview(
        tester,
        shape: cards(suggested: 'acc-travel-card', some: [travelCard, visaCard, third]),
      );

      await tapVisible(tester, find.text('Split across cards'));
      expect(find.text('Add a card'), findsOneWidget);
      await tapVisible(tester, find.text('Add a card'));
      expect(find.text('Card for part 3'), findsOneWidget);
      expect(find.text('Add a card'), findsNothing, reason: 'every card has a part');
      expect(find.text('Remove part'), findsNWidgets(3));

      await typeAmount(tester, 1, '100');
      await typeAmount(tester, 2, '100');
      await typeAmount(tester, 3, '100');
      expect(find.text('The parts add up.'), findsOneWidget);

      await tapVisible(tester, find.text('Remove part').first);
      expect(find.text('Card for part 3'), findsNothing);
      expect(find.text(r'Left to assign: $100.00'), findsOneWidget);
      // The second part's text moved up to be the first's, not left behind in the removed one.
      final first = tester.widget<TextField>(find.widgetWithText(TextField, 'Amount for part 1'));
      expect(first.controller!.text, '100');
    });

    testWidgets("on a card's own statement 'same payment?' defaults to No and sends nothing", (
      tester,
    ) async {
      final (_, commits) = await preview(
        tester,
        shape: previewWith(cardPayments: [cardSideRow(row: 3, amount: '300.0000')]),
      );

      expect(
        find.text('Payment from Everyday Checking on Aug 3, 2026: same payment?'),
        findsOneWidget,
      );
      expect(find.text('Same payment'), findsOneWidget);
      expect(find.text('Not the same'), findsOneWidget);
      expect(find.textContaining('more to import'), findsNothing, reason: 'No is not unanswered');
      expect(confirm(tester, confirm3).onPressed, isNotNull);

      await tapText(tester, confirm3);
      expect(commits.sent.single.containsKey('cardPayments'), isFalse);
    });

    testWidgets("Yes on a card's own statement sends PAIR with no card named", (tester) async {
      final (_, commits) = await preview(
        tester,
        shape: previewWith(cardPayments: [cardSideRow(row: 3, amount: '300.0000')]),
      );

      await tapVisible(tester, find.text('Same payment'));
      await tapText(tester, confirm3);

      expect(commits.sent.single['cardPayments'], [
        {'row': 3, 'kind': 'PAIR'},
      ]);
    });

    testWidgets('a card question on a likely match is asked, and sent, only as a New one', (
      tester,
    ) async {
      final (_, commits) = await preview(tester, shape: cards(row: 2, amount: '-4.5000'));

      expect(find.text('Card payments'), findsNothing, reason: 'Skip writes no row to ask about');

      await tapVisible(tester, find.text('Same one'));
      expect(find.text('Card payments'), findsNothing);

      await tapVisible(tester, find.text('New one'));
      expect(find.text('Card payments'), findsOneWidget);
      expect(confirm(tester, confirm4).onPressed, isNull);
      await tapVisible(tester, find.text('Travel Card •8820'));
      await tapText(tester, confirm4);

      expect(commits.sent.single['answers'], [
        {'row': 2, 'sameOne': 'NEW'},
      ]);
      expect(commits.sent.single['cardPayments'], [
        {'row': 2, 'kind': 'CARD', 'cardAccountId': 'acc-travel-card'},
      ]);
    });

    testWidgets('only the first 500 are asked, and the preview says so', (tester) async {
      await preview(tester, shape: cards(suggested: 'acc-travel-card', truncated: true));

      expect(
        find.text(
          'Only the first 500 card payments are asked about. The rest import as ordinary rows.',
        ),
        findsOneWidget,
      );
    });
  });

  group('after the commit', () {
    testWidgets('the result counts what was matched and what was recorded as card payments', (
      tester,
    ) async {
      final (_, _) = await preview(
        tester,
        shape: cards(suggested: 'acc-travel-card'),
        batch: {
          ...recordedBody(state: 'ready', method: 'POST', path: '/api/imports')!
              as Map<String, Object?>,
          'adopted': 1,
          'cardPayments': 2,
        },
      );

      await tapText(tester, confirm3);

      expect(find.textContaining("1 matched rows you'd already recorded."), findsOneWidget);
      expect(find.textContaining('2 card payments recorded.'), findsOneWidget);
    });

    testWidgets('a batch from an older server has neither count', (tester) async {
      await preview(tester);

      await tapText(tester, confirm3);

      expect(find.textContaining('matched rows'), findsNothing);
      expect(find.textContaining('card payments recorded'), findsNothing);
    });

    testWidgets('an undo the server blocks says why, and the import stays', (tester) async {
      await preview(tester, undoStatus: 409);
      await tapText(tester, confirm3);

      await tapText(tester, 'Undo this import');
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Undo this import').last);

      expect(
        find.textContaining("Can't undo this import. A card payment it wrote has since been used"),
        findsOneWidget,
      );
      expect(find.widgetWithText(OutlinedButton, 'Undo this import'), findsOneWidget);
      expect(find.textContaining('Import undone'), findsNothing);
    });
  });
}
