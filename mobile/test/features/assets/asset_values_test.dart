import 'dart:async';

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/features/assets/data/asset_values_repository.dart';
import 'package:budget_owl/features/assets/domain/asset_values.dart';
import 'package:budget_owl/features/assets/presentation/asset_values_screen.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/asset_values_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../plans_harness.dart';

/// Value history (#102): a home, vehicle or other asset's dated values. The routes are the hand-written
/// [ValuesFake] served through `FixtureServer.intercept`; the asset list is the recording's, with
/// each value rewritten to the fake's latest entry after a write.
void main() {
  group('the models', () {
    Map<String, Object?> entry({Object? value = '410000.0000', String date = '2026-05-02'}) => {
      'id': 'val-1',
      'value': value,
      'currency': 'USD',
      'date': date,
      'source': 'MANUAL',
      'createdAt': '2026-08-01T09:00:00Z',
    };

    test("keep a value as the server's string, exactly", () {
      expect(ValueEntry.fromJson(entry(value: '123456789.1234')).value, '123456789.1234');
    });

    test('refuse a value that is a number, and a date that is not a day', () {
      expect(() => ValueEntry.fromJson(entry(value: 410000.5)), throwsA(anything));
      expect(() => ValueEntry.fromJson(entry(date: '2026-02-30')), throwsA(anything));
    });

    test('send the value as the text typed, a string, with the date as written', () {
      final body = valueEntryBody(date: CalendarDate(2026, 8, 1), value: ' 1234.50 ');

      expect(body, {'date': '2026-08-01', 'value': '1234.50'});
      expect(body['value'], isA<String>());
    });
  });

  group('the screen', () {
    late ValuesFake fake;
    late FixtureServer server;

    Future<Plans> open(
      WidgetTester tester, {
      ValuesFake? values,
      String who = 'owner',
      String state = 'plans',
      String tab = 'Property',
    }) {
      fake = values ?? ValuesFake(canWrite: who != 'viewer');
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: state,
        prepare: (s) {
          server = s;
          fake.installOn(s);
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
          await tapVisible(tester, find.widgetWithText(Tab, tab));
          await tapVisible(tester, find.widgetWithText(TextButton, 'Value history').first);
        },
      );
    }

    List<String> mine() => [
      for (final a in fake.asked)
        if (a.startsWith('ast-')) a,
    ];

    Finder text(String t) => find.text(t, skipOffstage: false);

    testWidgets('shows the value now, the step chart, and the entries newest first', (
      tester,
    ) async {
      await open(tester);

      expect(find.text('Family home'), findsOneWidget);
      expect(find.text('Value now'), findsOneWidget);
      expect(find.text(r'$410,000.00', skipOffstage: false), findsWidgets);
      final chart = tester.widget<MonthsLineChart>(
        find.descendant(
          of: find.byType(AssetValuesScreen),
          matching: find.byType(MonthsLineChart, skipOffstage: false),
        ),
      );
      expect(chart.series.single.id, 'ast-0101');
      expect(chart.series.single.points.length, 6, reason: 'three values, three steps');
      expect(mine(), ['ast-0101 1m']);
      final rows = [r'$410,000.00', r'$400,000.00', r'$380,000.00'];
      for (final r in rows) {
        await revealIn(tester, find.text(r).last);
      }
      final tops = [for (final r in rows) tester.getTopLeft(find.text(r).last).dy];
      expect(tops, [...tops]..sort());
      expect(text('May 2, 2026 · Entered by you'), findsOneWidget);
      expect(server.misses, isEmpty);
    });

    testWidgets('asks again for each range', (tester) async {
      await open(tester);

      await tapVisible(tester, find.widgetWithText(ChoiceChip, '1 year'));
      await tapVisible(tester, find.widgetWithText(ChoiceChip, 'All'));

      expect(mine(), ['ast-0101 1m', 'ast-0101 1y', 'ast-0101 all']);
    });

    testWidgets('adds a value for today, kept as the typed string, and says the new value', (
      tester,
    ) async {
      final p = await open(tester);

      await tapVisible(tester, find.byType(TextFormField));
      await tester.enterText(find.byType(TextFormField), '425000.50');
      await tapVisible(tester, find.text('Add value'));

      expect(fake.bodies, [
        {'date': '2026-08-20', 'value': '425000.50'},
      ]);
      expect((fake.bodies.single! as Map)['value'], isA<String>());
      expect(p.writes, ['POST /api/assets/ast-0101/value-entries']);
      expect(find.text('Value added.', skipOffstage: false), findsOneWidget);
      // The value now and the list are the server's, asked again.
      expect(find.text(r'$425,000.50', skipOffstage: false), findsWidgets);
      await revealIn(tester, find.text('Aug 20, 2026 · Entered by you'));
    });

    testWidgets('picks a date, none later than today', (tester) async {
      await open(tester);

      await tapVisible(tester, find.byIcon(Icons.calendar_today_outlined));
      final picker = tester.widget<CalendarDatePicker>(find.byType(CalendarDatePicker));
      expect(DateUtils.dateOnly(picker.lastDate), DateTime(2026, 8, 20));
      await tapVisible(tester, find.text('15'));
      await tapVisible(tester, find.text('OK'));
      await tester.enterText(find.byType(TextFormField), '1000');
      await tapVisible(tester, find.text('Add value'));

      expect(fake.bodies, [
        {'date': '2026-08-15', 'value': '1000'},
      ]);
    });

    testWidgets('asks for a value, and one that is an amount', (tester) async {
      await open(tester);

      await tapVisible(tester, find.text('Add value'));
      expect(text('This field is required.'), findsOneWidget);
      await tester.enterText(find.byType(TextFormField), '12,5');
      await tapVisible(tester, find.text('Add value'));

      expect(fake.bodies, isEmpty);
      expect(text('This field is required.'), findsNothing);
      expect(find.textContaining('Enter an amount using', skipOffstage: false), findsOneWidget);
    });

    testWidgets('deletes an entry after asking, and not the last one', (tester) async {
      final p = await open(tester);

      await revealIn(tester, find.text(r'$380,000.00').last);
      await tapVisible(tester, find.widgetWithText(TextButton, 'Delete').last);
      expect(find.text('Delete this value?'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete'));

      expect(p.writes, ['DELETE /api/assets/ast-0101/value-entries/val-h1']);
      expect(text('Value deleted.'), findsOneWidget);
      expect(find.text(r'$380,000.00', skipOffstage: false), findsNothing);
    });

    testWidgets('keeps the last value: Delete is off and says why', (tester) async {
      final p = await open(tester, tab: 'Other');

      await revealIn(tester, find.text(r'$4,200.00').last);
      final delete = find.widgetWithText(TextButton, 'Delete');
      expect(tester.widget<TextButton>(delete).onPressed, isNull);
      expect(
        text('An asset keeps at least one value. Delete the asset to remove them all.'),
        findsOneWidget,
      );
      expect(p.writes, isEmpty);
    });

    testWidgets('words asset-value-last, should another device have deleted first', (tester) async {
      await open(tester);
      fake.refuseNext = (status: 409, body: {'code': 'asset-value-last'});

      await revealIn(tester, find.text(r'$380,000.00').last);
      await tapVisible(tester, find.widgetWithText(TextButton, 'Delete').last);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete'));

      expect(
        text("An asset keeps at least one value, so this one can't be deleted."),
        findsOneWidget,
      );
      expect(text(r'$380,000.00'), findsWidgets);
    });

    testWidgets('words the asset limit and a refused date', (tester) async {
      await open(tester);
      fake.refuseNext = (status: 409, body: {'code': 'asset-limit-reached'});

      await tester.enterText(find.byType(TextFormField), '1');
      await tapVisible(tester, find.text('Add value'));

      expect(find.textContaining('as one household can hold'), findsOneWidget);
      fake.refuseNext = (
        status: 400,
        body: {
          'code': 'validation-failed',
          'params': {'field': 'date'},
        },
      );
      await tapVisible(tester, find.text('Add value'));
      expect(fake.bodies.length, 2);
    });

    testWidgets('is read-only for a VIEWER: the values, and no form and no Delete', (tester) async {
      final p = await open(tester, who: 'viewer', state: 'viewer');

      expect(find.text(r'$410,000.00', skipOffstage: false), findsWidgets);
      await revealIn(tester, find.text(r'$380,000.00').last);
      expect(find.text('Add a value', skipOffstage: false), findsNothing);
      expect(find.byType(TextFormField, skipOffstage: false), findsNothing);
      expect(find.text('Add value', skipOffstage: false), findsNothing);
      expect(find.text('Delete', skipOffstage: false), findsNothing);
      expect(
        find.text(
          'An asset keeps at least one value. Delete the asset to remove them all.',
          skipOffstage: false,
        ),
        findsNothing,
      );
      expect(p.server.authorizations.last, 'Bearer fixture-token-viewer');
      expect(p.writes, isEmpty);
    });

    testWidgets('does not send a write while the phone knows it is offline', (tester) async {
      final p = await open(tester);

      await p.goOffline();
      await tester.enterText(find.byType(TextFormField), '1');
      await tester.pumpAndSettle();

      final button = find.widgetWithText(FilledButton, 'Add value');
      await revealIn(tester, button);
      expect(tester.widget<FilledButton>(button).onPressed, isNull);
      expect(fake.bodies, isEmpty);
      // What was loaded stays on screen.
      expect(find.text(r'$410,000.00', skipOffstage: false), findsWidgets);
    });

    testWidgets('labels what it shows as stale when a refresh fails', (tester) async {
      final p = await open(tester);

      await p.goOffline();
      unawaited(p.container.read(valueEntriesProvider('ast-0101').notifier).refresh());
      await settle(tester);

      expect(find.textContaining("you're offline", skipOffstage: false), findsOneWidget);
      expect(find.textContaining('Last updated', skipOffstage: false), findsOneWidget);
      expect(find.text(r'$410,000.00', skipOffstage: false), findsWidgets);
      expect(find.text('Try again', skipOffstage: false), findsNothing);
    });

    testWidgets('says the asset is not here for a metal, and for a server a release behind', (
      tester,
    ) async {
      final p = await open(tester);

      p.container.read(routerProvider).go('/more/assets/ast-0002/values');
      await settle(tester);
      const gone = "That asset isn't here, or it has no value history.";
      expect(text(gone), findsOneWidget);
      expect(find.text('Add a value', skipOffstage: false), findsNothing);

      p.container.read(routerProvider).go('/more/assets/ast-9999/values');
      await settle(tester);
      expect(text(gone), findsOneWidget);
    });

    testWidgets('says so, with no error, on a server a release behind', (tester) async {
      fake = ValuesFake(unsupported: true);
      final p = await Plans.open(
        tester,
        file: 'assets',
        prepare: (s) {
          server = s;
          fake.installOn(s);
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
        },
      );

      p.container.read(routerProvider).go('/more/assets/ast-0001/values');
      await settle(tester);

      expect(text("That asset isn't here, or it has no value history."), findsOneWidget);
      expect(text('Try again'), findsNothing);
    });
  });
}
