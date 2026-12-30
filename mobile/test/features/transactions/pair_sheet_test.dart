import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/l10n/gen/app_localizations_en.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/pair_shape.dart';
import '../../support/splits_shape.dart' show withRows;

final AppLocalizationsEn _l = AppLocalizationsEn();

/// "This is a transfer…" on a synced row (ADR-0082's 2026-12-30 amendment): the exact other half is
/// first and tagged, a card purchase is never offered, and nothing is chosen for the person.
void main() {
  Future<(FixtureServer, List<String>)> openPairSheet(WidgetTester tester, String payee) async {
    final asked = <String>[];
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = withPairRows
      ..intercept = ((method, uri, body) => pairSuggestions(method, uri, asked: asked));
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    await tapVisible(tester, find.text(payee).first);
    await tapVisible(tester, find.text(_l.transactions_pair));
    await settle(tester);
    return (server, asked);
  }

  testWidgets('lists the exact other half first, tagged, and never a card purchase', (
    tester,
  ) async {
    final (_, asked) = await openPairSheet(tester, 'Overdraft to Everyday Checking');

    expect(asked, ['/api/bank-pairs/rows/$overdraftOutId/suggestions']);
    // Short: a title, the row on one line, "Other half", the list, one line on what it clears.
    expect(find.text(_l.pairing_title), findsOneWidget);
    expect(
      tester.widget<Text>(find.byKey(const ValueKey('pair-this-row'))).data,
      allOf(contains('Emergency Fund'), contains('612.40')),
    );
    expect(find.text(_l.pairing_candidatesLabel), findsOneWidget);
    expect(find.text(_l.pairing_loss), findsOneWidget);
    final tiles = tester.widgetList<RadioListTile<String>>(find.byType(RadioListTile<String>));
    expect(tiles.first.value, overdraftInId);
    expect(find.text(_l.pairing_sameAmount), findsOneWidget);
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('pair-choice-$overdraftInId')),
        matching: find.text(_l.pairing_sameAmount),
      ),
      findsOneWidget,
    );
    expect(find.byKey(const ValueKey('pair-choice-$cardSpendId')), findsNothing);
    // Nothing is chosen, and the button waits for the person.
    expect(tester.widget<RadioGroup<String>>(find.byType(RadioGroup<String>)).groupValue, isNull);
    expect(
      tester.widget<FilledButton>(find.widgetWithText(FilledButton, _l.pairing_confirm)).onPressed,
      isNull,
    );
  });

  testWidgets('a row the household typed is never ranked and asks for no suggestions', (
    tester,
  ) async {
    final asked = <String>[];
    final typed = ledgerPairRow(
      'row-typed-out',
      accountId: 'acc-0002',
      accountName: 'Emergency Fund',
      amount: '-612.4000',
      payee: 'Typed transfer',
      synced: false,
    );
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = ((path, body) => withRows(path, body, [typed, overdraftIn]))
      ..intercept = ((method, uri, body) => pairSuggestions(method, uri, asked: asked));
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Transactions');
    await tapVisible(tester, find.text('Typed transfer').first);
    await tapVisible(tester, find.text(_l.transactions_pair));
    await settle(tester);

    // The equal and opposite synced row is listed in ledger order, untagged (rule 12).
    expect(find.byKey(const ValueKey('pair-choice-$overdraftInId')), findsOneWidget);
    expect(find.text(_l.pairing_sameAmount), findsNothing);
    expect(asked, isEmpty);
  });
}
