import 'package:decimal/decimal.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/features/accounts/data/cards.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';

/// A card's page against `cards.generated.json` (money-flow.md, "Card items"): what it shows, what
/// it sends, and what a viewer is not offered.
void main() {
  Future<FixtureServer> open(
    WidgetTester tester, {
    String state = 'card',
    String who = 'owner',
    void Function(FixtureServer server)? setup,
  }) async {
    final server = FixtureServer.load('cards', state: state);
    setup?.call(server);
    await pumpApp(tester, TestPhone(server: server)..signedIn(who));
    await tapVisible(tester, find.text('Accounts').last);
    await showAccountsTab(tester, 'Credit cards');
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
    // The notice sits at the top of the card's list, which builds lazily: Log interest is far
    // enough down (0.9.0's taller type) that the top has scrolled out of what is built.
    await tester.scrollUntilVisible(
      find.text(r'Interest of $4.85 logged.'),
      -200,
      scrollable: find.byType(Scrollable).first,
    );
    expect(find.text(r'Interest of $4.85 logged.'), findsOneWidget);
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

  group('import rules (#65)', () {
    Map<String, Object?> rule(String id, String pattern) => {
      'id': id,
      'cardAccountId': 'acc-travel-card',
      'pattern': pattern,
      'createdAt': '2026-08-10T12:00:00Z',
    };

    /// A server that has the route: the list, and a Remove that takes the rule off it.
    List<Map<String, Object?>> serve(FixtureServer server, List<Map<String, Object?>> rules) {
      server.cardRules = (method, accountId, ruleId, body) {
        if (method == 'DELETE') {
          rules.removeWhere((r) => r['id'] == ruleId);
          return (status: 204, body: null);
        }
        return (
          status: 200,
          body: {
            'content': rules,
            'page': 0,
            'size': 200,
            'totalElements': rules.length,
            'totalPages': 1,
          },
        );
      };
      return rules;
    }

    testWidgets('lists what an import has learned, with Remove, and removing sends the DELETE', (
      tester,
    ) async {
      final server = await open(
        tester,
        setup: (s) => serve(s, [rule('r-1', 'CITI EPAYMENT'), rule('r-2', 'NORTHBANK AUTOPAY')]),
      );

      await tester.scrollUntilVisible(find.text('Import rules'), 200);
      expect(find.text('CITI EPAYMENT'), findsOneWidget);
      expect(find.text('NORTHBANK AUTOPAY'), findsOneWidget);
      expect(find.textContaining('Saved Aug 10, 2026'), findsNWidgets(2));
      expect(find.text('Remove'), findsNWidgets(2));
      expect(find.bySemanticsLabel('Remove CITI EPAYMENT'), findsOneWidget);

      await tapVisible(tester, find.text('Remove').first);

      expect(writes(server), ['DELETE /api/accounts/acc-travel-card/import-card-rules/r-1']);
      // The notice is at the top of the page.
      await tester.drag(find.byType(Scrollable).last, const Offset(0, 3000));
      await settle(tester);
      expect(find.text('Rule removed.'), findsOneWidget);
      await tester.scrollUntilVisible(find.text('Import rules'), 200);
      expect(find.text('CITI EPAYMENT'), findsNothing, reason: 'the list is read again');
      expect(find.text('NORTHBANK AUTOPAY'), findsOneWidget);
    });

    testWidgets('says so when there are none', (tester) async {
      await open(tester, setup: (s) => serve(s, []));

      await tester.scrollUntilVisible(find.text('Import rules'), 200);
      expect(
        find.text(
          'No import rules yet. One is saved when you choose this card for a payment in an import.',
        ),
        findsOneWidget,
      );
      expect(find.text('Remove'), findsNothing);
    });

    testWidgets('a viewer reads the rules and is offered no Remove', (tester) async {
      final server = await open(
        tester,
        state: 'card-viewer',
        who: 'viewer',
        setup: (s) => serve(s, [rule('r-1', 'CITI EPAYMENT')]),
      );

      await tester.scrollUntilVisible(find.text('Import rules'), 200);
      expect(find.text('CITI EPAYMENT'), findsOneWidget);
      expect(find.text('Remove'), findsNothing);
      expect(writes(server), isEmpty);
    });

    testWidgets('a server a release behind has no such list: no section, and the page loads', (
      tester,
    ) async {
      await open(tester);

      expect(find.text(r'$318.44'), findsOneWidget);
      expect(find.text('Pay from…'), findsOneWidget);
      expect(find.text('Import rules', skipOffstage: false), findsNothing);
    });

    testWidgets('a rule the server will not remove says why, and stays', (tester) async {
      await open(
        tester,
        setup: (s) {
          serve(s, [rule('r-1', 'CITI EPAYMENT')]);
          final list = s.cardRules!;
          s.cardRules = (method, accountId, ruleId, body) => method == 'DELETE'
              ? (status: 403, body: {'code': 'read-only-role', 'status': 403})
              : list(method, accountId, ruleId, body);
        },
      );

      await tester.scrollUntilVisible(find.text('Import rules'), 200);
      await tapVisible(tester, find.text('Remove'));

      await tester.drag(find.byType(Scrollable).last, const Offset(0, 3000));
      await settle(tester);
      expect(find.text('Your role in this household is read-only.'), findsOneWidget);
      await tester.scrollUntilVisible(find.text('Import rules'), 200);
      expect(find.text('CITI EPAYMENT'), findsOneWidget);
    });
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
