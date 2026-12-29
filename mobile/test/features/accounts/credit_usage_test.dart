import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// Credit limits and usage (#64, #31 parts 1–2) against `cards.generated.json`: the card's usage,
/// the household's usage notes and who may move them, and the accounts list. A server a release
/// behind is every other recording, which has no `/api/card-usage`.
void main() {
  Future<FixtureServer> open(
    WidgetTester tester, {
    String state = 'card',
    String who = 'owner',
    bool toCard = true,
  }) async {
    final server = FixtureServer.load('cards', state: state);
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await tapVisible(tester, find.text('Accounts').last);
    if (!toCard) return server;
    await showAccountsTab(tester, 'Credit cards');
    await tapVisible(tester, find.text('Travel Card •8820').last);
    if (who != 'viewer') await tapVisible(tester, find.text('Open the card').last);
    return server;
  }

  Finder field(String label) => find.widgetWithText(TextFormField, label);

  /// The bar, as a screen reader hears it: a label and the sentence it reads as its value.
  Finder meter(String label, String value) => find.byWidgetPredicate(
    (w) => w is Semantics && w.properties.label == label && w.properties.value == value,
  );

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  testWidgets('a card with a limit shows what is available, a meter and the notes in force', (
    tester,
  ) async {
    await open(tester);

    expect(find.text('6% used'), findsOneWidget);
    expect(find.text(r'$4,681.56 available'), findsOneWidget);
    expect(find.text('Notes above 30%, 50% and 90% of a limit.'), findsOneWidget);
    expect(meter('Credit used', '6% of the limit used'), findsOneWidget);
    // 6% is under the first threshold: no note at all.
    expect(find.textContaining('Keeping it lower'), findsNothing);
    expect(find.text('Usage notes'), findsOneWidget);
  });

  testWidgets('moving the notes sends the web’s body, and the card then says how full it is', (
    tester,
  ) async {
    final server = await open(tester);

    await tapVisible(tester, find.text('Usage notes').last);
    await tester.enterText(field('Gentle note above (%)'), '1');
    await tester.enterText(field('Warning above (%)'), '2');
    await tester.enterText(field('Strong warning above (%)'), '5');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

    expect(writes(server), ['PUT /api/card-usage/thresholds']);
    expect(server.state, 'card-thresholds');
    expect(find.text('Usage notes saved.', skipOffstage: false), findsOneWidget);
    expect(find.text('Over 5% used. This is close to the limit.'), findsOneWidget);
    expect(find.text('Notes above 1%, 2% and 5% of a limit.'), findsOneWidget);
  });

  testWidgets('notes out of order are refused by the server, which says why', (tester) async {
    final server = await open(tester);

    await tapVisible(tester, find.text('Usage notes').last);
    await tester.enterText(field('Gentle note above (%)'), '50');
    await tester.enterText(field('Warning above (%)'), '40');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

    expect(server.state, 'card');
    expect(find.textContaining('Each level must be higher than the one before it.'), findsWidgets);
  });

  testWidgets('a viewer reads the usage and is offered no notes to move', (tester) async {
    final server = await open(tester, state: 'card-viewer', who: 'viewer');

    expect(find.text(r'$4,681.56 available'), findsOneWidget);
    expect(find.text('Notes above 30%, 50% and 90% of a limit.'), findsOneWidget);
    expect(find.text('Usage notes'), findsNothing);
    expect(writes(server), isEmpty);
  });

  testWidgets('the accounts list shows a card’s usage under its name', (tester) async {
    await open(tester, toCard: false);
    await showAccountsTab(tester, 'Credit cards');

    expect(find.text('6% used'), findsOneWidget);
    expect(find.text(r'$4,681.56 available'), findsOneWidget);
    expect(meter('Travel Card: credit used', '6% of the limit used'), findsOneWidget);
    // One card with a limit: the household's figure would only repeat it.
    expect(find.textContaining('Cards with a limit'), findsNothing);
  });

  testWidgets('with no card limit, or a server a release behind, the list shows nothing new', (
    tester,
  ) async {
    final server = FixtureServer.load('accounts', state: 'accounts');
    await pumpApp(tester, TestPhone(server: server)..signedIn('owner'));
    await tapVisible(tester, find.text('Accounts').last);

    expect(find.textContaining('% used'), findsNothing);
    expect(
      find.byWidgetPredicate(
        (w) =>
            w is Semantics &&
            w.properties.value != null &&
            (w.properties.value ?? '').contains('of the limit used'),
      ),
      findsNothing,
    );
  });
}
