import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import '../../support/metal_fold_steps.dart';
import '../../support/metal_history_shape.dart';
import '../plans_harness.dart';

/// Bought and sold (#80): the models at the boundary, and the screen through the widget tree. The
/// entries' answers are a hand-written fake (MetalEntriesFake); the holding comes from the recorded
/// asset list, rewritten to the fake's sum after a write.
void main() {
  group('the models', () {
    Map<String, Object?> entry({Object? quantity = '10.500000', String date = '2026-07-01'}) => {
      'id': 'ent-1',
      'kind': 'SOLD',
      'date': date,
      'quantity': quantity,
      'createdAt': '2026-08-01T09:00:00Z',
    };

    test("keep a quantity as the server's string, exactly", () {
      final read = MetalEntry.fromJson(entry(quantity: '123456789.123456'));

      expect(read.quantity, '123456789.123456');
      expect(read.kind, MetalEntryKind.sold);
    });

    test('refuse a quantity that is a number, an exponent, or has too many places', () {
      for (final bad in <Object?>[10.5, '1e3', '1.1234567', '-1', '1,5', '']) {
        expect(() => MetalEntry.fromJson(entry(quantity: bad)), throwsA(isA<UnexpectedJson>()));
      }
      expect(() => MetalEntry.fromJson(entry(date: '2026-02-30')), throwsA(isA<UnexpectedJson>()));
      expect(
        () => MetalEntry.fromJson({...entry(), 'kind': 'GIFTED'}),
        throwsA(isA<UnexpectedJson>()),
      );
    });

    test('accept a weight above zero with up to six decimals, and nothing else', () {
      for (final good in ['1', '0.000001', ' 62.2 ', '123456789.123456']) {
        expect(isTypedQuantity(good), isTrue, reason: good);
      }
      for (final bad in [
        '',
        '0',
        '0.0',
        '0.000000',
        '-1',
        '1.1234567',
        '1e3',
        '1,5',
        'abc',
        '.5',
      ]) {
        expect(isTypedQuantity(bad), isFalse, reason: bad);
      }
    });

    test('send the quantity as the text typed, a string, with the date as written', () {
      final body = metalEntryBody(
        kind: MetalEntryKind.sold,
        date: CalendarDate(2026, 8, 20),
        quantity: ' 0.1 ',
      );

      expect(body, {'kind': 'SOLD', 'date': '2026-08-20', 'quantity': '0.1'});
      expect(body['quantity'], isA<String>());
    });
  });

  group('the screen', () {
    late MetalEntriesFake fake;

    Future<Plans> open(
      WidgetTester tester, {
      String who = 'owner',
      String state = 'plans',
      MetalEntriesFake? entries,
    }) {
      fake = entries ?? MetalEntriesFake(canWrite: who != 'viewer');
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: state,
        prepare: (server) {
          fake.installOn(server);
          server.metalHistory = metalHistoryShape();
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
          await toggleMetal(tester, 'GOLD');
          await tapVisible(tester, find.bySemanticsLabel('Bought and sold, Gold sovereigns'));
        },
      );
    }

    Finder row(String text) => find.textContaining(text, skipOffstage: false);

    testWidgets('lists the entries newest first, and says what the holding is now', (tester) async {
      final p = await open(tester);

      expect(find.text('Bought and sold'), findsWidgets);
      expect(find.text('Gold sovereigns'), findsOneWidget);
      expect(find.text('79.88 g'), findsOneWidget);
      final rows = [
        for (final t in ['Sold 10 g', 'Bought 40 g', 'Bought 49.88 g']) row(t),
      ];
      for (final r in rows) {
        await revealIn(tester, r.first);
        expect(r, findsOneWidget);
      }
      final tops = [for (final r in rows) tester.getTopLeft(r.first).dy];
      expect(tops, [...tops]..sort());
      expect(find.text('Jul 1, 2026', skipOffstage: false), findsOneWidget);
      expect(p.server.misses, isEmpty);
    });

    testWidgets('adds a Bought, kept as the typed string, and says the holding from the answer', (
      tester,
    ) async {
      final p = await open(tester);

      await tapVisible(tester, find.byType(TextFormField));
      await tester.enterText(find.byType(TextFormField), '0.125');
      await tapVisible(tester, find.text('Add entry'));

      expect(fake.bodies, [
        {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '0.125'},
      ]);
      expect((fake.bodies.single! as Map)['quantity'], isA<String>());
      expect(find.text('Added. You now hold 80.005 g.', skipOffstage: false), findsOneWidget);
      // The list and the holding are re-read.
      await revealIn(tester, find.text('Bought 0.125 g'));
      expect(find.text('80.005 g', skipOffstage: false), findsOneWidget);
      expect(p.writes, ['POST /api/assets/ast-0002/metal-entries']);
    });

    testWidgets('adds a Sold', (tester) async {
      await open(tester);

      await tapVisible(tester, find.text('Sold'));
      await tester.enterText(find.byType(TextFormField), '5.5');
      await tapVisible(tester, find.text('Add entry'));

      expect(fake.bodies, [
        {'kind': 'SOLD', 'date': '2026-08-20', 'quantity': '5.5'},
      ]);
      expect(find.text('Added. You now hold 74.38 g.', skipOffstage: false), findsOneWidget);
    });

    testWidgets('sends nothing for a weight that is empty, zero or has too many decimals', (
      tester,
    ) async {
      final p = await open(tester);

      for (final (typed, said) in [
        ('', 'This field is required.'),
        ('0', 'Enter a weight above zero'),
        ('1.1234567', 'Enter a weight above zero'),
        ('abc', 'Enter a weight above zero'),
      ]) {
        await tester.enterText(find.byType(TextFormField), typed);
        await tapVisible(tester, find.text('Add entry'));
        expect(find.textContaining(said, skipOffstage: false), findsOneWidget, reason: typed);
      }
      expect(fake.bodies, isEmpty);
      expect(p.writes, isEmpty);
    });

    Future<void> chooseDay(WidgetTester tester, String day) async {
      await tapVisible(tester, find.text('Aug 20, 2026'));
      expect(find.byType(DatePickerDialog), findsOneWidget);
      await tester.tap(
        find.descendant(of: find.byType(DatePickerDialog), matching: find.text(day)),
      );
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
    }

    testWidgets('offers tomorrow, for a household east of the server', (tester) async {
      await open(tester);

      await chooseDay(tester, '21');
      await tester.enterText(find.byType(TextFormField), '1');
      await tapVisible(tester, find.text('Add entry'));

      expect(fake.bodies, [
        {'kind': 'BOUGHT', 'date': '2026-08-21', 'quantity': '1'},
      ]);
    });

    testWidgets('offers no day after tomorrow', (tester) async {
      await open(tester);

      // Today is the 20th. The 22nd is not selectable, so the date stays today.
      await chooseDay(tester, '22');
      await tester.enterText(find.byType(TextFormField), '1');
      await tapVisible(tester, find.text('Add entry'));

      expect(fake.bodies, [
        {'kind': 'BOUGHT', 'date': '2026-08-20', 'quantity': '1'},
      ]);
    });

    testWidgets('names the date when an entry would take the holding below zero', (tester) async {
      await open(tester);
      fake.refuseNext = (
        status: 400,
        body: {
          'code': 'metal-quantity-negative',
          'params': {'field': 'quantity', 'date': '2026-07-01'},
        },
      );

      await tapVisible(tester, find.text('Sold'));
      await tester.enterText(find.byType(TextFormField), '500');
      await tapVisible(tester, find.text('Add entry'));

      expect(
        find.text(
          "You'd hold less than zero on Jul 1, 2026. Check the dates and weights.",
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      // Nothing changed.
      expect(find.text('79.88 g', skipOffstage: false), findsOneWidget);
    });

    testWidgets('says the limit when the holding has as many entries as it can', (tester) async {
      await open(tester);
      fake.refuseNext = (status: 409, body: {'code': 'asset-limit-reached'});

      await tester.enterText(find.byType(TextFormField), '1');
      await tapVisible(tester, find.text('Add entry'));

      expect(
        find.text(
          'This holding has 1,000 entries, the most it can have. Delete one first.',
          skipOffstage: false,
        ),
        findsOneWidget,
      );
    });

    testWidgets('deletes only after a confirmation, and says the holding afterwards', (
      tester,
    ) async {
      final p = await open(tester);

      await tapVisible(tester, find.bySemanticsLabel('Delete Sold 10 g, Jul 1, 2026'));
      expect(find.text('Delete this entry?'), findsOneWidget);
      expect(find.text('Sold 10 g on Jul 1, 2026 will be deleted.'), findsOneWidget);
      await tapVisible(tester, find.text('Cancel'));
      expect(p.writes, isEmpty);

      await tapVisible(tester, find.bySemanticsLabel('Delete Sold 10 g, Jul 1, 2026'));
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(p.writes, ['DELETE /api/assets/ast-0002/metal-entries/ent-0003']);
      expect(find.text('Deleted. You now hold 89.88 g.', skipOffstage: false), findsOneWidget);
      expect(row('Sold 10 g'), findsNothing);
    });

    testWidgets('names the date when a delete would take the holding below zero', (tester) async {
      await open(tester);
      fake.refuseNext = (
        status: 400,
        body: {
          'code': 'metal-quantity-negative',
          'params': {'field': 'quantity', 'date': '2026-07-01'},
        },
      );

      await tapVisible(tester, find.bySemanticsLabel('Delete Bought 40 g, May 12, 2026'));
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(
        find.text(
          "You'd hold less than zero on Jul 1, 2026. Check the dates and weights.",
          skipOffstage: false,
        ),
        findsOneWidget,
      );
      expect(row('Bought 40 g'), findsOneWidget);
    });

    testWidgets("says the shortfall in the holding's unit when the server names it (#90)", (
      tester,
    ) async {
      await open(tester);
      fake.refuseNext = (
        status: 400,
        body: {
          'code': 'metal-quantity-negative',
          'params': {'field': 'quantity', 'date': '2026-07-01', 'short': '2'},
        },
      );

      await tapVisible(tester, find.bySemanticsLabel('Delete Bought 40 g, May 12, 2026'));
      await tapVisible(
        tester,
        find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')),
      );

      expect(
        find.text(
          "You'd be 2 g short on Jul 1, 2026. Check the dates and weights.",
          skipOffstage: false,
        ),
        findsOneWidget,
      );
    });

    testWidgets('is read-only for a VIEWER: the entries, and no form and no Delete', (
      tester,
    ) async {
      final p = await open(tester, who: 'viewer', state: 'viewer');

      expect(find.text('79.88 g'), findsOneWidget);
      await revealIn(tester, row('Bought 49.88 g').first);
      expect(find.text('Add an entry', skipOffstage: false), findsNothing);
      expect(find.byType(TextFormField, skipOffstage: false), findsNothing);
      expect(find.text('Add entry', skipOffstage: false), findsNothing);
      expect(find.text('Delete', skipOffstage: false), findsNothing);
      expect(p.server.authorizations.last, 'Bearer fixture-token-viewer');
      expect(p.writes, isEmpty);
    });

    testWidgets('does not send a write while the phone knows it is offline', (tester) async {
      final p = await open(tester);

      await p.goOffline();
      await tester.enterText(find.byType(TextFormField), '1');
      await tester.pumpAndSettle();

      final button = find.widgetWithText(FilledButton, 'Add entry');
      await revealIn(tester, button);
      expect(tester.widget<FilledButton>(button).onPressed, isNull);
      expect(fake.bodies, isEmpty);
      // What was loaded stays on screen.
      expect(find.text('79.88 g', skipOffstage: false), findsOneWidget);
    });

    testWidgets('says the holding is not here for an asset that is not a metal', (tester) async {
      final p = await open(tester);

      p.container.read(routerProvider).go('/more/assets/ast-0001/entries');
      await settle(tester);

      expect(
        find.text("That metal holding isn't here. It may have been deleted.", skipOffstage: false),
        findsOneWidget,
      );
      expect(find.text('Add an entry', skipOffstage: false), findsNothing);
    });
  });
}
