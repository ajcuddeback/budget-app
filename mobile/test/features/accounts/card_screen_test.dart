import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/cards.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// A card's page against `cards.generated.json` (money-flow.md, "Card items"): what it shows, what
/// it sends, and what a viewer is not offered.
void main() {
  Future<FixtureServer> open(
    WidgetTester tester, {
    String state = 'card',
    String who = 'owner',
  }) async {
    final server = FixtureServer.load('cards', state: state);
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await tapVisible(tester, find.text('Accounts').last);
    await tapVisible(tester, find.text('Travel Card •8820').last);
    if (who != 'viewer') await tapVisible(tester, find.text('Open the card').last);
    return server;
  }

  Future<void> tap(WidgetTester tester, String text) => tapVisible(tester, find.text(text).last);

  Finder field(String label) => find.widgetWithText(TextFormField, label);

  List<String> writes(FixtureServer server) =>
      server.served.where((line) => !line.startsWith('GET ')).toList();

  testWidgets('shows what the card owes against its limit, and each unpaid item’s age', (
    tester,
  ) async {
    await open(tester);

    expect(find.text(r'$318.44'), findsOneWidget);
    expect(find.text(r'6% of your $5,000.00 limit'), findsOneWidget);
    expect(find.textContaining('Unpaid 15 days'), findsOneWidget);
    expect(find.textContaining('Unpaid 11 days'), findsOneWidget);
    expect(find.text('Pay from…'), findsOneWidget);
  });

  testWidgets('lists the bills paid with the card and what they come to this month', (
    tester,
  ) async {
    await open(tester);

    await tester.scrollUntilVisible(find.text('Bills paid with this card'), 200);
    expect(find.text('Streaming'), findsOneWidget);
    expect(find.textContaining(r'$15.99 this month'), findsOneWidget);
  });

  testWidgets('a viewer reads the card and is offered nothing to do', (tester) async {
    final server = await open(tester, state: 'card-viewer', who: 'viewer');

    expect(find.text(r'$318.44'), findsOneWidget);
    expect(find.text('Pay from…'), findsNothing);
    expect(find.text('Add to debt plan'), findsNothing);
    expect(writes(server), isEmpty);
  });

  testWidgets('pay from ticks the oldest item the amount covers and sends the web’s body', (
    tester,
  ) async {
    final server = await open(tester);

    await tap(tester, 'Pay from…');
    await tap(tester, 'Choose an account');
    await tap(tester, 'Everyday Checking •4417');
    await tester.enterText(field('Amount'), '80.00');
    await tester.pump();
    final boxes = tester.widgetList<CheckboxListTile>(find.byType(CheckboxListTile)).toList();
    expect(boxes.map((box) => box.value), [true, false]);
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Record payment'));

    expect(writes(server), [startsWith('POST /api/accounts/')]);
    expect(server.state, 'card-paid');
    expect(find.text(r'Payment of $80.00 recorded.', skipOffstage: false), findsOneWidget);
    expect(find.text('Undo'), findsOneWidget);
  });

  testWidgets('logging interest sends the amount, dated today', (tester) async {
    final server = await open(tester, state: 'card-paid');

    await tap(tester, 'Log interest');
    await tester.enterText(field('Amount'), '4.85');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Log it'));

    expect(server.state, 'card-interest');
    expect(find.text(r'Interest of $4.85 logged.', skipOffstage: false), findsOneWidget);
  });

  testWidgets('add to debt plan opens on the card’s APR, then says the card is in the plan', (
    tester,
  ) async {
    final server = await open(tester, state: 'card-interest');

    await tap(tester, 'Add to debt plan');
    expect(find.widgetWithText(TextFormField, '22.9'), findsOneWidget);
    await tester.enterText(field('Minimum payment'), '35.00');
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Add to debt plan'));

    expect(server.state, 'card-in-plan');
    expect(find.text('In your debt plan'), findsOneWidget);
    expect(find.text('Add to debt plan'), findsNothing);
  });

  testWidgets('undo deletes the payment’s transfer after asking', (tester) async {
    final server = await open(tester, state: 'card-in-plan');

    await tap(tester, 'Undo');
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Undo payment'));

    expect(writes(server), [startsWith('DELETE /api/transfers/')]);
    expect(server.state, 'card-undone');
  });

  test('ticks the oldest items the amount covers, and stops at the first it cannot', () {
    CardItem item(String id, String owed) => CardItem(
      transactionId: id,
      date: CalendarDate.parse('2026-08-01'),
      payeeName: null,
      note: null,
      charge: null,
      amount: Money(-Decimal.parse(owed), 'USD'),
      owed: Money(Decimal.parse(owed), 'USD'),
    );
    final items = [item('a', '40'), item('b', '30'), item('c', '5')];

    expect(ticksFor(items, Decimal.parse('50')), {'a'});
    expect(ticksFor(items, Decimal.parse('75')), {'a', 'b', 'c'});
    expect(ticksFor(items, Decimal.parse('39.99')), isEmpty);
    expect(ageInDays(CalendarDate.parse('2028-02-28'), CalendarDate.parse('2028-03-01')), 2);
    expect(ageInDays(CalendarDate.parse('2026-08-21'), CalendarDate.parse('2026-08-20')), 0);
  });
}
