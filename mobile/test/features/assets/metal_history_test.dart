import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/features/assets/domain/metal_history.dart';
import 'package:nightjar/features/assets/presentation/assets_screen.dart';
import 'package:nightjar/features/assets/presentation/metal_history_card.dart';
import 'package:nightjar/shared/widgets/months_line_chart.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/metal_history_shape.dart';

/// Metals over time (#80): the models at the boundary, and the card on the Assets screen through the
/// widget tree. The history's answers are hand-written shapes (FixtureServer.metalHistory); the
/// rest of the screen is what the real API recorded.
/// The metals card's own charts: Things you own draws Value over time above it too (0.9.1).
Finder metalCharts() => find.descendant(
  of: find.byType(MetalHistoryCard, skipOffstage: false),
  matching: find.byType(MonthsLineChart, skipOffstage: false),
  skipOffstage: false,
);

void main() {
  group('the models', () {
    JsonMap body({String value = '5511.5800'}) => {
      'resolution': 'daily',
      'livePrices': true,
      'currency': 'USD',
      'series': [
        {
          'metal': 'GOLD',
          'points': [
            {'at': '2026-08-19T12:00:00Z', 'value': '5000.0000'},
            {'at': '2026-08-20T12:00:00Z', 'value': value},
          ],
        },
        {'metal': 'SILVER', 'points': <Object?>[]},
      ],
    };

    test("keep every amount as the server's string, exactly", () {
      final history = MetalHistory.fromJson(body(value: '123456789012345.6789'));

      expect(history.series.first.points.last.value, '123456789012345.6789');
      expect(history.series.first.points.last.day, '2026-08-20');
      expect(history.resolution, MetalResolution.daily);
      expect(history.livePrices, isTrue);
      expect(history.series.last.points, isEmpty);
    });

    test('refuse an amount, an instant, a resolution or a shape they cannot read', () {
      expect(() => MetalHistory.fromJson(body(value: '1e5')), throwsA(isA<UnexpectedJson>()));
      expect(() => MetalHistory.fromJson(body(value: '1,5')), throwsA(isA<UnexpectedJson>()));
      expect(
        () => MetalHistory.fromJson({...body(), 'resolution': 'hourly'}),
        throwsA(isA<UnexpectedJson>()),
      );
      final badAt = body();
      ((badAt['series']! as List<Object?>).first! as Map<String, Object?>)['points'] = [
        {'at': 'yesterday', 'value': '1.0000'},
      ];
      expect(() => MetalHistory.fromJson(badAt), throwsA(isA<UnexpectedJson>()));
      expect(() => MetalHistory.fromJson({'currency': 'USD'}), throwsA(isA<UnexpectedJson>()));
    });

    test('leave out a metal a newer server adds, rather than refusing the answer', () {
      final history = MetalHistory.fromJson({
        ...body(),
        'series': [
          {'metal': 'RHODIUM', 'points': <Object?>[]},
          ...(body()['series']! as List<Object?>),
        ],
      });

      expect([for (final s in history.series) s.metal], ['GOLD', 'SILVER']);
    });

    test('work out change and total in decimals, never doubles', () {
      final figures = metalFigures([
        const MetalSeries(
          metal: 'GOLD',
          points: [
            MetalPoint(at: '2026-08-19T12:00:00Z', value: '0.1000'),
            MetalPoint(at: '2026-08-20T12:00:00Z', value: '0.4000'),
          ],
        ),
        const MetalSeries(
          metal: 'SILVER',
          points: [
            MetalPoint(at: '2026-08-19T12:00:00Z', value: '0.2000'),
            MetalPoint(at: '2026-08-20T12:00:00Z', value: '0.1000'),
          ],
        ),
        const MetalSeries(metal: 'PLATINUM', points: []),
      ]);

      expect(figures.rows.map((r) => r.change), ['0.3000', '-0.1000', null]);
      expect(figures.rows.map((r) => r.now), ['0.4000', '0.1000', null]);
      expect(figures.totalChange, '0.2000');
      // 0.4 + 0.1 and 0.3 - 0.1 are exact here; as doubles they are 0.5 and 0.19999999999999998.
      expect(figures.totalNow, '0.5000');
    });

    test('say a total with nothing priced as nothing', () {
      final figures = metalFigures([const MetalSeries(metal: 'GOLD', points: [])]);

      expect(figures.totalNow, isNull);
      expect(figures.totalChange, isNull);
    });
  });

  group('the card', () {
    Future<FixtureServer> open(
      WidgetTester tester, {
      HistoryAnswer Function(String range)? history,
      String who = 'owner',
      String state = 'plans',
    }) async {
      final server = FixtureServer.load('assets', state: state)..metalHistory = history;
      final phone = TestPhone(server: server)..signedIn(who);
      await pumpApp(tester, phone);
      await tapVisible(tester, find.text('More'));
      await tapVisible(tester, find.text('Things you own').last);
      return server;
    }

    Future<void> press(WidgetTester tester, String label) =>
        tapVisible(tester, find.widgetWithText(ChoiceChip, label));

    testWidgets('asks for one month first, and draws a chart for each metal on its own scale', (
      tester,
    ) async {
      final server = await open(tester, history: metalHistoryShape());

      expect(server.metalHistoryRanges, ['1m']);
      await revealIn(tester, find.text('Metals over time'));
      // Two metals, two charts: one shared scale would flatten the cheaper one.
      expect(metalCharts(), findsNWidgets(2));
      final charts = tester.widgetList<MonthsLineChart>(metalCharts());
      expect(charts.every((c) => c.scale == ChartScale.fit && c.series.length == 1), isTrue);
      expect(charts.map((c) => c.series.single.id), ['GOLD', 'SILVER']);
      // The range switch: one month is the chosen one.
      final chips = tester.widgetList<ChoiceChip>(
        // The card's range chips, not the Accounts tabs above the screen.
        find.descendant(
          of: find.byType(AssetsScreen, skipOffstage: false),
          matching: find.byType(ChoiceChip, skipOffstage: false),
        ),
      );
      expect(
        [for (final c in chips) ((c.label as Text).data!, c.selected)],
        [
          ('1 week', false),
          ('1 month', true),
          ('3 months', false),
          ('1 year', false),
          ('All', false),
        ],
      );
      expect(server.misses, isEmpty);
    });

    testWidgets('heads each chart with the metal, its value now and its change', (tester) async {
      await open(tester, history: metalHistoryShape());

      await revealIn(tester, find.text('Metals over time'));
      // The card's own headers: the Precious metals list above it has a Gold heading too.
      final gold = find.descendant(
        of: find.byType(MetalHistoryCard, skipOffstage: false),
        matching: find.byWidgetPredicate(
          (w) =>
              w is Semantics &&
              w.properties.header == true &&
              find
                  .descendant(
                    of: find.byWidget(w),
                    matching: find.text('Gold', skipOffstage: false),
                  )
                  .evaluate()
                  .isNotEmpty &&
              find
                  .descendant(
                    of: find.byWidget(w),
                    matching: find.text(r'$5,511.58', skipOffstage: false),
                  )
                  .evaluate()
                  .isNotEmpty,
        ),
      );
      expect(gold, findsOneWidget);
      // Gold rose over the range: an explicit plus, not colour alone.
      expect(
        find.descendant(of: gold, matching: find.textContaining(r'+$', skipOffstage: false)),
        findsOneWidget,
      );
      // Silver fell over the range, and says so with the minus sign.
      expect(find.textContaining('\u2212', skipOffstage: false), findsWidgets);
      expect(find.text(r'$812.40', skipOffstage: false), findsWidgets);
    });

    testWidgets('names each chart from its two ends, for a screen reader', (tester) async {
      final handle = tester.ensureSemantics();
      await open(tester, history: metalHistoryShape());

      await revealIn(tester, find.text('Metals over time'));
      expect(
        find.bySemanticsLabel(
          RegExp(
            r'Gold value over time[^$]*Gold: \$[\d,.]+ on [A-Z][a-z]{2} \d+, 2026 to \$5,511\.58 on Aug 20, 2026',
            dotAll: true,
          ),
        ),
        findsOneWidget,
      );
      handle.dispose();
    });

    testWidgets('says the resolution and the currency, and tables each metal and the total', (
      tester,
    ) async {
      await open(tester, history: metalHistoryShape());

      await revealIn(tester, find.text('One point a day · Values in USD'));
      expect(find.text('One point a day · Values in USD'), findsOneWidget);
      expect(find.text('Live prices are off, so this uses the daily prices stored.'), findsNothing);
      // Gold + silver now: 5511.58 + 812.40.
      await revealIn(tester, find.text('Total').last);
      expect(find.text(r'$6,323.98'), findsOneWidget);
      // On this screen: Home, offstage under it, has a "Now" of its own (the payoff line's axis).
      for (final heading in ['Metal', 'Now', 'Over this range']) {
        expect(find.text(heading), findsOneWidget, reason: heading);
      }
    });

    testWidgets('says that live prices are off', (tester) async {
      await open(tester, history: metalHistoryShape(livePrices: false));

      await revealIn(
        tester,
        find.text('Live prices are off, so this uses the daily prices stored.'),
      );
      expect(
        find.text('Live prices are off, so this uses the daily prices stored.'),
        findsOneWidget,
      );
    });

    testWidgets('asks again for each range, and says its resolution', (tester) async {
      final server = await open(tester, history: metalHistoryShape());

      await press(tester, '1 week');
      expect(server.metalHistoryRanges, ['1m', '1w']);
      expect(find.text('Every price update · Values in USD', skipOffstage: false), findsOneWidget);

      await press(tester, 'All');
      expect(server.metalHistoryRanges, ['1m', '1w', 'all']);
      expect(find.text('One point a week · Values in USD', skipOffstage: false), findsOneWidget);

      await press(tester, '3 months');
      await press(tester, '1 year');
      expect(server.metalHistoryRanges, ['1m', '1w', 'all', '3m', '1y']);
      expect(server.misses, isEmpty);
    });

    testWidgets('has one metal with no total row, and a metal with no price says so', (
      tester,
    ) async {
      await open(tester, history: metalHistoryShape(silver: false));

      await revealIn(tester, find.text('Now'));
      // No table row for a total of one metal.
      expect(find.text('Total', skipOffstage: false), findsNothing);
      expect(metalCharts(), findsOneWidget);
    });

    testWidgets('says a metal has no price yet, and draws only the metals that have one', (
      tester,
    ) async {
      await open(tester, history: metalHistoryShape(silver: false, unpriced: true));

      await revealIn(tester, find.text('No price yet'));
      expect(find.text('No price yet'), findsOneWidget);
      expect(metalCharts(), findsOneWidget);
      expect(find.text('Platinum', skipOffstage: false), findsOneWidget);
    });

    testWidgets('says there is no price history yet, with no chart, when there is none', (
      tester,
    ) async {
      await open(tester, history: metalHistoryShape(empty: true));

      await revealIn(tester, find.text('No price history yet. It builds as prices come in.'));
      expect(metalCharts(), findsNothing);
      expect(find.text('Try again', skipOffstage: false), findsNothing);
    });

    testWidgets('says the same with one reading, which is no line', (tester) async {
      await open(tester, history: metalHistoryShape(onlyToday: true));

      await revealIn(tester, find.text('No price history yet. It builds as prices come in.'));
      expect(metalCharts(), findsNothing);
    });

    testWidgets('has no card, and no error, on a server a release behind', (tester) async {
      final server = await open(tester);

      expect(find.text('Gold sovereigns', skipOffstage: false), findsOneWidget);
      expect(find.text('Metals over time', skipOffstage: false), findsNothing);
      expect(
        find.descendant(
          of: find.byType(AssetsScreen, skipOffstage: false),
          matching: find.byType(ChoiceChip, skipOffstage: false),
        ),
        findsNothing,
      );
      expect(find.text('Try again', skipOffstage: false), findsNothing);
      expect(server.metalHistoryRanges, isEmpty);
      expect(server.misses, isEmpty);
    });

    testWidgets('has no card, and asks for nothing, for a household that holds no metal', (
      tester,
    ) async {
      final server = await open(tester, history: metalHistoryShape(), state: 'empty');

      expect(find.text('Metals over time', skipOffstage: false), findsNothing);
      expect(server.metalHistoryRanges, isEmpty);
    });

    testWidgets('shows the usual inline error with a retry when the read fails, and recovers', (
      tester,
    ) async {
      final server = await open(
        tester,
        history: (range) => (status: 500, body: {'code': 'internal-error'}),
      );

      await revealIn(tester, find.text('Metals over time'));
      await revealIn(tester, find.text('Try again'));
      expect(find.text('Try again'), findsOneWidget);
      // The rest of the screen is untouched by it.
      expect(find.text('Gold sovereigns', skipOffstage: false), findsOneWidget);

      server.metalHistory = metalHistoryShape();
      await tapVisible(tester, find.text('Try again'));
      expect(find.text('Try again'), findsNothing);
      await revealIn(tester, find.text('Total').last);
      expect(find.text('Total', skipOffstage: false), findsOneWidget);
    });

    testWidgets('is the same for a VIEWER, who only reads', (tester) async {
      final server = await open(
        tester,
        history: metalHistoryShape(),
        who: 'viewer',
        state: 'viewer',
      );

      await revealIn(tester, find.text('Metals over time'));
      expect(metalCharts(), findsNWidgets(2));
      expect(server.authorizations.last, 'Bearer fixture-token-viewer');
      expect(server.served.where((s) => !s.startsWith('GET ')), isEmpty);
    });
  });
}
