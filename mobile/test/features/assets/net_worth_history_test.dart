import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/core/routing/router.dart';
import 'package:nightjar/features/assets/domain/net_worth_history.dart';
import 'package:nightjar/features/assets/presentation/net_worth_screen.dart';
import 'package:nightjar/shared/widgets/hero_card.dart';
import 'package:nightjar/shared/widgets/months_line_chart.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/net_worth_history_shape.dart';

/// Net worth over time: the models at the boundary, and the screen through the widget tree. The
/// history's answers are hand-written shapes (see FixtureServer.history); everything else on the
/// screen is what the real API recorded.
void main() {
  group('the models', () {
    JsonMap body({String amount = '12.3400'}) => {
      'currency': 'USD',
      'startsOn': '2026-03-01',
      'startsWith': {'part': 'ASSET', 'name': 'Gold'},
      'points': [
        {
          'day': '2026-03-30',
          'netWorth': '-1.0000',
          'assets': '2.0000',
          'accounts': '3.0000',
          'debts': '4.0000',
        },
        {
          'day': '2026-03-31',
          'netWorth': amount,
          'assets': '2.0000',
          'accounts': '3.0000',
          'debts': '4.0000',
        },
        {
          'day': '2026-04-02',
          'netWorth': '5.5000',
          'assets': '2.0000',
          'accounts': '3.0000',
          'debts': '4.0000',
        },
      ],
      'parts': [
        {'part': 'DEBT', 'type': 'MORTGAGE', 'amount': '9.0000'},
      ],
    };

    test("keep every amount as the server's string, exactly", () {
      final history = NetWorthHistory.fromJson(body(amount: '123456789012345.6789'));

      expect(history.points[1].netWorth, '123456789012345.6789');
      expect(history.points[0].netWorth, '-1.0000');
      expect(history.parts.single.amount, '9.0000');
      expect(history.startsWith!.isAsset, isTrue);
      expect(history.startsOn, '2026-03-01');
    });

    test('read a history that has not started, with no breakdown', () {
      final history = NetWorthHistory.fromJson({
        'currency': 'USD',
        'startsOn': null,
        'startsWith': null,
        'points': <Object?>[],
      });

      expect(history.isEmpty, isTrue);
      expect(history.startsWith, isNull);
      expect(history.parts, isEmpty);
    });

    test('list each month by its last point, oldest first', () {
      final ends = NetWorthHistory.fromJson(body()).monthEnds;

      expect([for (final p in ends) p.day], ['2026-03-31', '2026-04-02']);
    });

    test('refuse an amount, a day or a shape they cannot read', () {
      expect(() => NetWorthHistory.fromJson(body(amount: '1e5')), throwsA(isA<UnexpectedJson>()));
      expect(() => NetWorthHistory.fromJson(body(amount: '1,5')), throwsA(isA<UnexpectedJson>()));
      final badDay = body();
      (badDay['points']! as List<Object?>).add({
        'day': '2026-02-30',
        'netWorth': '1.0000',
        'assets': '1.0000',
        'accounts': '1.0000',
        'debts': '1.0000',
      });
      expect(() => NetWorthHistory.fromJson(badDay), throwsA(isA<UnexpectedJson>()));
      expect(() => NetWorthHistory.fromJson({'currency': 'USD'}), throwsA(isA<UnexpectedJson>()));
    });

    test('read the change the server may send, and say the first point without it', () {
      final without = NetWorthHistory.fromJson(body());
      expect(without.change, isNull);
      expect(heroLine(without), (kind: HeroLineKind.was, amount: '-1.0000', day: '2026-03-30'));

      final up = NetWorthHistory.fromJson({...body(), 'change': '2140.3000'});
      expect(heroLine(up), (kind: HeroLineKind.up, amount: '2140.3000', day: '2026-03-30'));
      final down = NetWorthHistory.fromJson({...body(), 'change': '-12.5000'});
      expect(heroLine(down), (kind: HeroLineKind.down, amount: '12.5000', day: '2026-03-30'));
      expect(
        () => NetWorthHistory.fromJson({...body(), 'change': '1e3'}),
        throwsA(isA<UnexpectedJson>()),
      );
    });
  });

  group('the screen', () {
    Future<FixtureServer> open(
      WidgetTester tester, {
      HistoryAnswer Function(String range)? history,
      String who = 'owner',
      String state = 'plans',
    }) async {
      final server = FixtureServer.load('assets', state: state)..history = history;
      final phone = TestPhone(server: server)..signedIn(who);
      final container = await pumpApp(tester, phone);
      // Reached from Home's card and the place's tabs; the route is what matters here.
      // Home asked for its own line (`all`) before the screen opened; what is pinned below is
      // what this screen asks for.
      server.historyRanges.clear();
      container.read(routerProvider).go('/more/net-worth');
      await settle(tester);
      return server;
    }

    HistoryAnswer Function(String range) withChange(String change) => (range) {
      final answer = historyShape()(range);
      return (
        status: answer.status,
        body: {...answer.body! as Map<String, Object?>, 'change': change},
      );
    };

    // Home stays offstage under the route: find only what this screen draws.
    Finder here(String text) => find.descendant(
      of: find.byType(NetWorthScreen, skipOffstage: false),
      matching: find.text(text, skipOffstage: false),
    );

    Future<void> press(WidgetTester tester, String label) async {
      await tapVisible(
        tester,
        find.descendant(of: find.byType(ChoiceChip), matching: find.text(label)),
      );
    }

    // 210 days before 20 August 2026, at $601.58.
    const startSaid = r'On January 22 it was $601.58.';
    const emptySaid = 'The line starts tomorrow.';

    testWidgets('leads with today in the currency, the start, the line and the three parts', (
      tester,
    ) async {
      final server = await open(tester, history: historyShape());

      expect(server.historyRanges, ['1y']);
      expect(find.byType(HeroCard), findsOneWidget);
      expect(find.text('Today, in USD'), findsOneWidget);
      expect(find.text(r'$2,071.58'), findsOneWidget);
      expect(find.text(startSaid), findsOneWidget);
      expect(find.byType(MonthsLineChart), findsOneWidget);
      // The year is the range shown first.
      // The range's chips, not the place's tab strip above the page.
      final chips = tester
          .widgetList<ChoiceChip>(
            find.descendant(
              of: find.byType(NetWorthScreen, skipOffstage: false),
              matching: find.byType(ChoiceChip, skipOffstage: false),
            ),
          )
          .toList();
      expect([for (final c in chips) (c.label as Text).data], ['3 months', 'Year', 'All']);
      expect([for (final c in chips) c.selected], [false, true, false]);
      // The parts: the server's figures, what is owed as the minus it takes off.
      expect(find.text('In your accounts', skipOffstage: false), findsOneWidget);
      expect(here(r'$2,340.00'), findsOneWidget);
      expect(here('Things you own'), findsOneWidget);
      expect(find.text(r'$26,211.58', skipOffstage: false), findsOneWidget);
      expect(find.text('1 vehicle, 1 metal and 1 other', skipOffstage: false), findsOneWidget);
      expect(find.text('What you owe', skipOffstage: false), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(NetWorthScreen, skipOffstage: false),
          matching: find.textContaining(r'$26,480.00', skipOffstage: false),
        ),
        findsOneWidget,
      );
      expect(server.misses, isEmpty);
    });

    testWidgets('says up or down since the first month once the server sends the change', (
      tester,
    ) async {
      await open(tester, history: withChange('1470.0000'));
      expect(find.text(r'Up $1,470.00 since January'), findsOneWidget);
      expect(find.text(startSaid), findsNothing);
    });

    testWidgets('says down by the size of a fall', (tester) async {
      await open(tester, history: withChange('-25.5000'));
      expect(find.text(r'Down $25.50 since January'), findsOneWidget);
    });

    testWidgets('opens each part', (tester) async {
      await open(tester, history: historyShape());
      await tapVisible(tester, here('Things you own'));
      expect(find.text('By type', skipOffstage: false), findsWidgets);
    });

    testWidgets('shows the points as a list on request, the chart being only a picture', (
      tester,
    ) async {
      await open(tester, history: historyShape());

      expect(find.text('August 2026', skipOffstage: false), findsNothing);
      await tapVisible(tester, find.text('Show as a table'));
      await revealIn(tester, find.text('August 2026'));
      expect(find.text('January 2026', skipOffstage: false), findsOneWidget);
      expect(find.text('Hide the table', skipOffstage: false), findsOneWidget);
      // The picture is hidden from a screen reader; the list says the same.
      expect(
        find.ancestor(of: find.byType(MonthsLineChart), matching: find.byType(ExcludeSemantics)),
        findsWidgets,
      );
    });

    testWidgets('asks again for each range', (tester) async {
      final server = await open(tester, history: historyShape());

      await press(tester, '3 months');
      expect(server.historyRanges, ['1y', '3m']);
      // 92 days back from 20 August, at $1,427.58.
      expect(find.text(r'On May 20 it was $1,427.58.'), findsOneWidget);
      await press(tester, 'All');
      // All is the copy Home's net worth line already holds (one provider, one cached copy).
      expect(server.historyRanges, ['1y', '3m']);
      await press(tester, 'Year');
      // Nothing else holds one year (Home's line reads All), so choosing it again asks again.
      expect(server.historyRanges, ['1y', '3m', '1y']);
      expect(find.text(startSaid), findsOneWidget);
      expect(server.misses, isEmpty);
    });

    testWidgets('says the line starts tomorrow, and draws no chart, with fewer than two points', (
      tester,
    ) async {
      await open(tester, history: historyShape(onlyToday: true));

      expect(find.text(emptySaid), findsOneWidget);
      expect(find.byType(MonthsLineChart, skipOffstage: false), findsNothing);
      expect(find.text('Show as a table', skipOffstage: false), findsNothing);
    });

    testWidgets('shows today alone, and no error, on a server a release behind', (tester) async {
      final server = await open(tester);

      expect(find.text(r'$2,071.58'), findsOneWidget);
      expect(find.byType(MonthsLineChart, skipOffstage: false), findsNothing);
      expect(find.text('Try again', skipOffstage: false), findsNothing);
      expect(here('Things you own'), findsOneWidget);
      expect(server.historyRanges, isEmpty);
    });

    testWidgets('shows the usual inline error with a retry when the read fails, and recovers', (
      tester,
    ) async {
      final server = await open(
        tester,
        history: (range) => (status: 500, body: {'code': 'internal-error'}),
      );

      await revealIn(tester, find.text('Try again'));
      // The rest of the screen is untouched by it.
      expect(here(r'$2,071.58'), findsOneWidget);
      expect(find.text('What you owe', skipOffstage: false), findsOneWidget);

      server.history = historyShape();
      await tapVisible(tester, find.text('Try again'));
      expect(find.text('Try again'), findsNothing);
      expect(server.historyRanges, ['1y', '1y']);
      expect(find.text(startSaid), findsOneWidget);
    });

    testWidgets('is the same for a VIEWER, who only reads', (tester) async {
      final server = await open(tester, history: historyShape(), who: 'viewer', state: 'viewer');

      expect(find.text(startSaid), findsOneWidget);
      expect(here('Things you own'), findsOneWidget);
      expect(server.authorizations.last, 'Bearer fixture-token-viewer');
      expect(server.served.where((s) => !s.startsWith('GET ')), isEmpty);
    });
  });

  testWidgets('says each thing another currency leaves out, word for word', (tester) async {
    final server = FixtureServer.load('assets', state: 'plans')
      ..history = historyShape()
      ..transform = (path, body) => path == '/api/net-worth'
          ? {
              ...body! as Map<String, Object?>,
              'notInTotal': [
                {
                  'part': 'ACCOUNT',
                  'id': 'acc-9',
                  'name': 'Berlin Savings',
                  'amount': '1200.0000',
                  'currency': 'EUR',
                },
              ],
            }
          : null;
    final phone = TestPhone(server: server)..signedIn('owner');
    final container = await pumpApp(tester, phone);
    container.read(routerProvider).go('/more/net-worth');
    await settle(tester);

    await revealIn(tester, find.text("Berlin Savings isn't in this total."));
    expect(
      find.text(
        "It's €1,200.00 in EUR. Nightjar Budget never mixes currencies.",
        skipOffstage: false,
      ),
      findsOneWidget,
    );
  });
}
