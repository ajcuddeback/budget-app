import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/features/assets/domain/net_worth_history.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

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

    test('says where history starts only when it starts after the range reaches', () {
      NetWorthHistory startingOn(String day, {bool named = true}) =>
          NetWorthHistory.fromJson({...body(), 'startsOn': day, if (!named) 'startsWith': null});
      final today = CalendarDate(2026, 8, 20);

      expect(rangeStart(HistoryRange.threeMonths, today).iso, '2026-05-20');
      expect(rangeStart(HistoryRange.oneYear, today).iso, '2025-08-20');
      // The shorter month wins over the day: 31 May less three months is 28 February.
      expect(rangeStart(HistoryRange.threeMonths, CalendarDate(2026, 5, 31)).iso, '2026-02-28');
      expect(startsAfterRange(startingOn('2026-01-22'), HistoryRange.oneYear, today), isTrue);
      expect(startsAfterRange(startingOn('2026-01-22'), HistoryRange.threeMonths, today), isFalse);
      expect(startsAfterRange(startingOn('2025-08-20'), HistoryRange.oneYear, today), isFalse);
      expect(startsAfterRange(startingOn('2026-01-22'), HistoryRange.all, today), isFalse);
      expect(
        startsAfterRange(startingOn('2026-01-22', named: false), HistoryRange.oneYear, today),
        isFalse,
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
      await pumpApp(tester, phone);
      // Net worth is not listed under More (0.8.0): Assets' button is a way in, as on the web.
      await tapVisible(tester, find.text('More'));
      await tapVisible(tester, find.text('Things you own'));
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Net worth'));
      return server;
    }

    Future<void> press(WidgetTester tester, String label) async {
      await tapVisible(
        tester,
        find.descendant(of: find.byType(SegmentedButton<HistoryRange>), matching: find.text(label)),
      );
    }

    const startSaid = "History starts January 2026, when Car loan's balance was first recorded.";
    const emptySaid = 'Your net worth history starts today. Check back tomorrow.';

    testWidgets('asks for one year first, and says where history starts and each month end', (
      tester,
    ) async {
      final server = await open(tester, history: historyShape());

      expect(server.historyRanges, ['1y']);
      expect(find.text('Net worth over time'), findsOneWidget);
      expect(find.text(startSaid, skipOffstage: false), findsOneWidget);
      expect(find.text(emptySaid, skipOffstage: false), findsNothing);
      // The month-end list is the chart's readable equivalent: first month, and today's figure.
      await revealIn(tester, find.text('August 2026').last);
      expect(find.text('January 2026'), findsOneWidget);
      expect(find.text(r'$2,071.58'), findsWidgets);
      // The segment for one year is the chosen one.
      final switcher = tester.widget<SegmentedButton<HistoryRange>>(
        find.byType(SegmentedButton<HistoryRange>),
      );
      expect(switcher.selected, {HistoryRange.oneYear});
      expect(
        [for (final s in switcher.segments) (s.label! as Text).data],
        ['3 months', '1 year', 'All'],
      );
      expect(server.misses, isEmpty);
    });

    testWidgets('names its chart from its two ends, for a screen reader', (tester) async {
      final handle = tester.ensureSemantics();
      await open(tester, history: historyShape(crossesZero: true));

      await revealIn(tester, find.text('Net worth over time'));
      // The card reads as one: its heading, then the chart's name and the sentence of its two ends
      // (the minus is the locale's, so only the figures are matched).
      expect(
        find.bySemanticsLabel(
          RegExp(
            r'Net worth: [^$]*\$2,968\.42 in January 2026 to \$2,071\.58 in August 2026',
            dotAll: true,
          ),
        ),
        findsOneWidget,
      );
      handle.dispose();
    });

    testWidgets('asks again for each range, and drops the sentence when the range is shorter', (
      tester,
    ) async {
      final server = await open(tester, history: historyShape());
      expect(find.text(startSaid, skipOffstage: false), findsOneWidget);

      await press(tester, '3 months');
      expect(server.historyRanges, ['1y', '3m']);
      // Three months back is May: the history started well before, so there is nothing to say.
      expect(find.text(startSaid, skipOffstage: false), findsNothing);
      expect(find.text('May 2026', skipOffstage: false), findsOneWidget);
      expect(find.text('January 2026', skipOffstage: false), findsNothing);

      await press(tester, 'All');
      expect(server.historyRanges, ['1y', '3m', 'all']);
      expect(find.text('January 2026', skipOffstage: false), findsOneWidget);
      expect(find.text(startSaid, skipOffstage: false), findsNothing);

      await press(tester, '1 year');
      // Nothing else holds one year now Home draws no sparkline, so choosing it again asks again.
      expect(server.historyRanges, ['1y', '3m', 'all', '1y']);
      expect(find.text(startSaid, skipOffstage: false), findsOneWidget);
      expect(server.misses, isEmpty);
    });

    testWidgets('says history starts today, and draws no chart, with fewer than two points', (
      tester,
    ) async {
      await open(tester, history: historyShape(onlyToday: true));

      expect(find.text(emptySaid, skipOffstage: false), findsOneWidget);
      expect(find.byType(MonthsLineChart, skipOffstage: false), findsNothing);
      expect(find.text('August 2026', skipOffstage: false), findsNothing);
    });

    testWidgets('has no section, and no error, on a server a release behind', (tester) async {
      final server = await open(tester);

      expect(find.text('Net worth', skipOffstage: false), findsWidgets);
      expect(find.text('Net worth over time', skipOffstage: false), findsNothing);
      expect(find.byType(SegmentedButton<HistoryRange>, skipOffstage: false), findsNothing);
      expect(find.text('Try again', skipOffstage: false), findsNothing);
      expect(server.historyRanges, isEmpty);
    });

    testWidgets('shows the usual inline error with a retry when the read fails, and recovers', (
      tester,
    ) async {
      final server = await open(
        tester,
        history: (range) => (status: 500, body: {'code': 'internal-error'}),
      );

      expect(find.text('Net worth over time'), findsOneWidget);
      await revealIn(tester, find.text('Try again'));
      expect(find.text('Try again'), findsOneWidget);
      // The rest of the screen is untouched by it.
      expect(find.text('Assets by kind', skipOffstage: false), findsOneWidget);

      server.history = historyShape();
      await tapVisible(tester, find.text('Try again'));
      expect(find.text('Try again'), findsNothing);
      expect(server.historyRanges, ['1y', '1y']);
      await revealIn(tester, find.text('August 2026').last);
      expect(find.text('August 2026'), findsOneWidget);
    });

    testWidgets('is the same for a VIEWER, who only reads', (tester) async {
      final server = await open(tester, history: historyShape(), who: 'viewer', state: 'viewer');

      expect(find.text('Net worth over time'), findsOneWidget);
      expect(find.text(startSaid, skipOffstage: false), findsOneWidget);
      expect(server.authorizations.last, 'Bearer fixture-token-viewer');
      expect(server.served.where((s) => !s.startsWith('GET ')), isEmpty);
    });
  });
}
