import 'dart:ui' show Tristate;

import 'package:budget_owl/core/routing/router.dart';
import 'package:budget_owl/features/assets/domain/asset_values.dart';
import 'package:budget_owl/features/assets/presentation/metal_history_card.dart';
import 'package:budget_owl/features/assets/presentation/value_history_card.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/asset_values_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/metal_history_shape.dart';
import '../plans_harness.dart';

/// The Assets screen's tabs (#101) and the Value over time card (#102): one tab for each kind the
/// household holds, remembered while moving around, with the kind's total, its chart, then its assets.
void main() {
  group('the models', () {
    test('draw a step: the value holds until the day it changes', () {
      const points = [
        ValuePoint(day: '2026-01-10', value: '400000.0000'),
        ValuePoint(day: '2026-05-02', value: '410000.0000'),
        ValuePoint(day: '2026-08-20', value: '410000.0000'),
      ];

      final steps = stepPoints(points);

      expect(
        [for (final p in steps) '${p.day} ${p.value}'],
        [
          '2026-01-10 400000.0000',
          '2026-05-02 400000.0000',
          '2026-05-02 410000.0000',
          '2026-08-20 410000.0000',
        ],
      );
    });

    test('keep a single point and an empty line as they are', () {
      expect(stepPoints(const []), isEmpty);
      expect(stepPoints(const [ValuePoint(day: '2026-08-20', value: '1.0000')]).length, 1);
    });

    test('keep every amount as the server wrote it, and refuse a number', () {
      final series = AssetValueSeries.fromJson({
        'assetId': 'a',
        'name': 'Home',
        'kind': 'PROPERTY',
        'currency': 'USD',
        'points': [
          {'day': '2026-08-20', 'value': '0.1000'},
        ],
      });
      expect(series.points.single.value, '0.1000');
      expect(
        () => AssetValueSeries.fromJson({
          'assetId': 'a',
          'name': 'Home',
          'kind': 'PROPERTY',
          'currency': 'USD',
          'points': [
            {'day': '2026-08-20', 'value': 0.1},
          ],
        }),
        throwsA(anything),
      );
    });

    test('put the tabs in order and name them for the address', () {
      expect(assetTabKinds, ['PRECIOUS_METAL', 'PROPERTY', 'VEHICLE', 'INVESTMENT', 'OTHER']);
      expect(
        [for (final k in assetTabKinds) assetTabName(k)],
        ['metals', 'property', 'vehicles', 'investments', 'other'],
      );
      expect(assetTabKindNamed('vehicles'), 'VEHICLE');
      expect(assetTabKindNamed('nonsense'), isNull);
      expect(assetTabKindNamed(null), isNull);
    });
  });

  group('the screen', () {
    late ValuesFake fake;
    late FixtureServer server;

    Future<Plans> open(
      WidgetTester tester, {
      ValuesFake? values,
      Set<String>? only,
      String who = 'owner',
      String state = 'plans',
      bool metalHistory = true,
    }) {
      fake = values ?? ValuesFake(canWrite: who != 'viewer');
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: state,
        prepare: (s) {
          server = s;
          fake.installOn(s, only: only);
          if (metalHistory) s.metalHistory = metalHistoryShape();
        },
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
        },
      );
    }

    Finder tab(String label) => find.widgetWithText(Tab, label);

    Future<void> choose(WidgetTester tester, String label) => tapVisible(tester, tab(label));

    testWidgets('shows a tab for each kind held, in the order Metals, Property, Vehicles, Other', (
      tester,
    ) async {
      await open(tester);

      final labels = [for (final t in tester.widgetList<Tab>(find.byType(Tab))) t.text];
      expect(labels, ['Metals', 'Property', 'Vehicles', 'Other']);
      final lefts = [for (final l in labels) tester.getTopLeft(tab(l!)).dx];
      expect(lefts, [...lefts]..sort());
      expect(server.misses, isEmpty);
    });

    testWidgets('leaves out the tab of a kind that is not held', (tester) async {
      await open(tester, only: {'PRECIOUS_METAL', 'VEHICLE'});

      expect(
        [for (final t in tester.widgetList<Tab>(find.byType(Tab))) t.text],
        ['Metals', 'Vehicles'],
      );
    });

    testWidgets('has no tabs when only one kind is held, and the same content', (tester) async {
      await open(tester, only: {'VEHICLE'});

      expect(find.byType(Tab), findsNothing);
      expect(find.byType(TabBar), findsNothing);
      expect(find.text('Total'), findsOneWidget);
      expect(find.text(r'$16,500.00', skipOffstage: false), findsWidgets);
      await revealIn(tester, find.text('Value over time'));
      expect(find.text('Subaru Outback', skipOffstage: false), findsWidgets);
    });

    testWidgets('opens on Metals, with the total, then Metals over time, then the metals', (
      tester,
    ) async {
      await open(tester);

      expect(find.text('Total'), findsWidgets);
      expect(find.text(r'$5,511.58', skipOffstage: false), findsWidgets);
      final total = tester.getTopLeft(find.text('Total').first).dy;
      final chart = tester.getTopLeft(find.byType(MetalHistoryCard, skipOffstage: false)).dy;
      final list = tester.getTopLeft(find.text('Precious metals', skipOffstage: false)).dy;
      expect(total, lessThan(chart));
      expect(chart, lessThan(list));
      // The other kinds' content is not on this tab.
      expect(find.byType(ValueHistoryCard, skipOffstage: false), findsNothing);
      expect(find.text('Subaru Outback', skipOffstage: false), findsNothing);
    });

    testWidgets('shows a kind: its total, then Value over time, then its assets', (tester) async {
      await open(tester);

      await choose(tester, 'Property');

      // Two homes: 410,000 + 90,000.
      expect(find.text(r'$500,000.00', skipOffstage: false), findsWidgets);
      final total = tester.getTopLeft(find.text('Total').first).dy;
      final chart = tester.getTopLeft(find.byType(ValueHistoryCard, skipOffstage: false)).dy;
      final list = tester.getTopLeft(find.text('Family home', skipOffstage: false).last).dy;
      expect(total, lessThan(chart));
      expect(chart, lessThan(list));
      expect(find.byType(MetalHistoryCard, skipOffstage: false), findsNothing);
      expect(find.text('Gold sovereigns', skipOffstage: false), findsNothing);
      expect(find.text('Subaru Outback', skipOffstage: false), findsNothing);
      expect(find.text('Holiday cabin', skipOffstage: false), findsWidgets);
    });

    testWidgets('draws one line for each asset, as steps, on the range chosen', (tester) async {
      await open(tester);

      await choose(tester, 'Property');

      expect(fake.asked, ['PROPERTY 1m']);
      final charts = tester
          .widgetList<MonthsLineChart>(
            find.descendant(
              of: find.byType(ValueHistoryCard),
              matching: find.byType(MonthsLineChart, skipOffstage: false),
            ),
          )
          .toList();
      // The total, then each home on its own scale.
      expect(
        [for (final c in charts) c.series.single.name],
        ['Total', 'Family home', 'Holiday cabin'],
      );
      expect(charts.every((c) => c.scale == ChartScale.fit), isTrue);
      expect(charts.first.series.single.points.last.amount, '500000.0000');
      // 410,000 from 2 May, held to today: the server's two points, and a step between 10 Jan and
      // 2 May that holds 400,000 until the day it rose.
      final home = charts[1].series.single;
      expect(
        [for (final p in home.points) '${p.day} ${p.amount}'],
        [
          '2025-06-01 380000.0000',
          '2026-01-10 380000.0000',
          '2026-01-10 400000.0000',
          '2026-05-02 400000.0000',
          '2026-05-02 410000.0000',
          '2026-08-20 410000.0000',
        ],
      );

      await tapVisible(tester, find.widgetWithText(ChoiceChip, '1 year'));
      await tapVisible(tester, find.widgetWithText(ChoiceChip, 'All'));
      expect(fake.asked, ['PROPERTY 1m', 'PROPERTY 1y', 'PROPERTY all']);
      expect(server.misses, isEmpty);
    });

    testWidgets('lists an asset in another currency without a line beside the rest', (
      tester,
    ) async {
      await open(tester, values: ValuesFake(euroVilla: true));

      await choose(tester, 'Property');

      final charts = tester.widgetList<MonthsLineChart>(
        find.descendant(
          of: find.byType(ValueHistoryCard),
          matching: find.byType(MonthsLineChart, skipOffstage: false),
        ),
      );
      expect(
        [for (final c in charts) c.series.single.name],
        ['Total', 'Family home', 'Holiday cabin'],
      );
      expect(charts.first.series.single.points.last.amount, '500000.0000');
      expect(
        find.text('Villa is in EUR, so it has no line here.', skipOffstage: false),
        findsOneWidget,
      );
    });

    testWidgets('says there is no history yet when a kind has no line to draw', (tester) async {
      await open(tester);

      await choose(tester, 'Other');

      // One entry, dated before today: the server's two points make a flat line. A line of one
      // point (an entry dated today) is not drawn.
      expect(find.byType(ValueHistoryCard, skipOffstage: false), findsOneWidget);
      fake.entries['ast-0003'] = [
        {...fake.entries['ast-0003']!.first, 'date': '2026-08-20'},
      ];
      await tapVisible(tester, find.widgetWithText(ChoiceChip, '1 year'));
      expect(
        find.text('One value so far. Add earlier values to draw a line.', skipOffstage: false),
        findsOneWidget,
      );
    });

    testWidgets('remembers the tab while moving around, and links open one', (tester) async {
      final p = await open(tester);

      await choose(tester, 'Vehicles');
      expect(find.text('Subaru Outback', skipOffstage: false), findsWidgets);
      // Into an asset's Value history and back.
      await tapVisible(tester, find.widgetWithText(TextButton, 'Value history').first);
      expect(find.text('Value now', skipOffstage: false), findsOneWidget);
      await tapVisible(tester, find.byTooltip('Assets'));

      expect(find.text('Subaru Outback', skipOffstage: false), findsWidgets);
      expect(find.text('Gold sovereigns', skipOffstage: false), findsNothing);
      // Out to Net worth and back by the sidebar-less route: still Vehicles.
      p.container.read(routerProvider).go('/more/net-worth');
      await settle(tester);
      p.container.read(routerProvider).go('/more/assets');
      await settle(tester);
      expect(find.text('Subaru Outback', skipOffstage: false), findsWidgets);

      // A link names the tab; one that is not held falls back to the first.
      p.container.read(routerProvider).go('/more/assets?tab=other');
      await settle(tester);
      expect(find.text('1968 Gibson guitar', skipOffstage: false), findsWidgets);
      expect(find.text('Subaru Outback', skipOffstage: false), findsNothing);
      p.container.read(routerProvider).go('/more/assets?tab=nonsense');
      await settle(tester);
      expect(find.text('Gold sovereigns', skipOffstage: false), findsNothing);
    });

    testWidgets('names the tabs and the selected one for a screen reader, 48 dp tall', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      await open(tester);

      expect(find.bySemanticsLabel('Kinds of asset'), findsOneWidget);
      var node = tester.getSemantics(tab('Metals'));
      expect(node.label, contains('Metals'));
      expect(node.getSemanticsData().flagsCollection.isSelected, Tristate.isTrue);
      node = tester.getSemantics(tab('Property'));
      expect(node.getSemanticsData().flagsCollection.isSelected, Tristate.isFalse);
      for (final label in ['Metals', 'Property', 'Vehicles', 'Other']) {
        expect(tester.getSize(tab(label)).height, greaterThanOrEqualTo(48), reason: label);
      }
      expect(find.bySemanticsLabel(r'Precious metals total, $5,511.58'), findsOneWidget);
      handle.dispose();
    });

    testWidgets('keeps the add action reachable on every tab', (tester) async {
      await open(tester);

      for (final label in ['Metals', 'Property', 'Vehicles', 'Other']) {
        await choose(tester, label);
        expect(find.widgetWithText(FilledButton, 'Add an asset'), findsOneWidget, reason: label);
      }
    });

    testWidgets('has no card, no link and no error on a server a release behind', (tester) async {
      await open(tester, values: ValuesFake(unsupported: true));

      await choose(tester, 'Vehicles');

      expect(find.text('Subaru Outback', skipOffstage: false), findsWidgets);
      expect(find.text('Value over time', skipOffstage: false), findsNothing);
      expect(find.byType(MonthsLineChart, skipOffstage: false), findsNothing);
      expect(find.text('Value history', skipOffstage: false), findsNothing);
      expect(find.text('Try again', skipOffstage: false), findsNothing);
      expect(server.misses, isEmpty);
      // Metals are untouched.
      await choose(tester, 'Metals');
      expect(find.byType(MetalHistoryCard, skipOffstage: false), findsOneWidget);
    });

    testWidgets('shows the usual inline error and a retry when the read fails, and recovers', (
      tester,
    ) async {
      await open(tester);
      server.intercept = (method, uri, body) => uri.path == '/api/assets/values/history'
          ? (status: 500, body: {'code': 'internal-error'})
          : fake.answer(method, uri, body);

      await choose(tester, 'Vehicles');
      await revealIn(tester, find.text('Try again'));
      expect(find.text('Try again'), findsOneWidget);
      expect(find.text('Subaru Outback', skipOffstage: false), findsWidgets);

      server.intercept = fake.answer;
      await tapVisible(tester, find.text('Try again'));
      expect(find.text('Try again'), findsNothing);
    });

    testWidgets('is the same for a VIEWER, who sees the links and no control', (tester) async {
      await open(tester, who: 'viewer', state: 'viewer');

      await choose(tester, 'Vehicles');

      expect(find.text('Value over time', skipOffstage: false), findsOneWidget);
      expect(find.text('Value history', skipOffstage: false), findsOneWidget);
      expect(find.text('Add an asset', skipOffstage: false), findsNothing);
      expect(find.text('Edit', skipOffstage: false), findsNothing);
      expect(find.text('Delete', skipOffstage: false), findsNothing);
      expect(server.served.where((s) => !s.startsWith('GET ')), isEmpty);
    });
  });
}
