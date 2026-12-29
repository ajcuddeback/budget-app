import 'package:budget_owl/features/debt/domain/history.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/debt_history_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../plans_harness.dart';

/// *Balance to zero* with its past, and a debt's *Kept balances* (#73), through the widget tree.
/// The plan and the debts are recorded from the real API; the history routes are hand-written
/// shapes (`debt_history_shape.dart`), so a server a release behind (404) is simply what a test
/// that sets none gets.
void main() {
  Future<Plans> plan(
    WidgetTester tester, {
    void Function(FixtureServer server)? prepare,
    String state = 'plans',
    String who = 'owner',
  }) => Plans.open(
    tester,
    file: 'debt',
    state: state,
    who: who,
    prepare: prepare,
    on: (p) async {
      await p.tap('More');
      await p.tap('Debt plan');
    },
  );

  /// The Payments tab of the Visa, the debt on rung 1.
  Future<Plans> payments(
    WidgetTester tester, {
    void Function(FixtureServer server)? prepare,
    String state = 'plans',
    String who = 'owner',
  }) async {
    final p = await plan(tester, prepare: prepare, state: state, who: who);
    await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
    await p.tap('Payments');
    return p;
  }

  void withHistory(FixtureServer s) => s.planHistory = planHistoryShape();

  Finder text(String value) => find.text(value, skipOffstage: false);

  group('Balance to zero, with its past', () {
    testWidgets('draws the Actual line, marks Today and lists the milestones under the chart', (
      tester,
    ) async {
      final handle = tester.ensureSemantics();
      final p = await plan(tester, prepare: withHistory);

      expect(p.server.served, contains('GET /api/debt-plan/history?range=all'));
      expect(p.server.served.where((s) => s.contains('household')), isEmpty);
      await p.tap('Actual');
      // The markers' list is named, and worded from the server's own fields, each with its date.
      expect(find.bySemanticsLabel(RegExp('^Today, milestones and payoffs')), findsOneWidget);
      expect(
        find.textContaining(r'Switched to snowball · Monthly total $645.00 → $745.00 · '),
        findsOneWidget,
      );
      expect(find.textContaining('Store card paid off · '), findsOneWidget);
      expect(find.text('Today'), findsWidgets);
      // Where the line starts, in words.
      expect(
        find.textContaining("Actual progress starts Jan 31, 2026, when Visa's balance"),
        findsOneWidget,
      );
      // The chart is named for a screen reader by its two ends, the Actual line first.
      expect(
        find.bySemanticsLabel(
          RegExp(r'Actual: \$31,163\.30 on Jan 31, 2026, \$26,480\.00 on Aug 20, 2026\.'),
        ),
        findsOneWidget,
      );
      expect(p.server.misses, isEmpty);
      handle.dispose();
    });

    testWidgets("starts every projection at today, on the Actual line's last day", (tester) async {
      await plan(tester, prepare: withHistory);

      final chart = tester.widget<MonthsLineChart>(find.byType(MonthsLineChart).first);
      final actual = chart.series.firstWhere((s) => s.apart);
      final projections = chart.series.where((s) => !s.apart);

      expect(actual.points.last.day, '2026-08-20');
      for (final line in projections) {
        expect(line.points.first.day, '2026-08-20', reason: line.name);
        expect(line.points.every((point) => point.day != null), isTrue);
      }
      // The labelled marker is the first of the list under the chart's own, on today's day.
      expect(chart.markers.any((m) => m.short == 'Today' && m.day == '2026-08-20'), isTrue);
      expect(chart.markersLabel, 'Today, milestones and payoffs');
    });

    testWidgets('offers 1 year | All, defaults to All and asks the server again on a change', (
      tester,
    ) async {
      final p = await plan(tester, prepare: withHistory);
      final range = find.byType(SegmentedButton<PlanHistoryRange>, skipOffstage: false);

      expect(range, findsOneWidget);
      final before = tester.widget<SegmentedButton<PlanHistoryRange>>(range);
      expect(before.selected, {PlanHistoryRange.all});
      expect([for (final s in before.segments) (s.label! as Text).data], ['1 year', 'All']);

      await p.tap('1 year');

      expect(p.server.served, contains('GET /api/debt-plan/history?range=1y'));
      expect(tester.widget<SegmentedButton<PlanHistoryRange>>(range).selected, {
        PlanHistoryRange.oneYear,
      });
    });

    testWidgets('lists what was paid each month, most recent first', (tester) async {
      await plan(tester, prepare: withHistory);
      await tapVisible(tester, find.text('More about this plan', skipOffstage: false));

      expect(text('Paid each month'), findsOneWidget);
      // .last: Home, still in the tree behind the plan, names last month under its bars (0.9.1).
      final july = tester.getTopLeft(text('July 2026').last);
      final june = tester.getTopLeft(text('June 2026').last);
      final january = tester.getTopLeft(text('January 2026').last);
      expect(july.dy, lessThan(june.dy));
      expect(june.dy, lessThan(january.dy));
      expect(text(r'$795.00'), findsOneWidget);
      expect(text('Show all 6 months'), findsNothing, reason: 'six fit under the cap');
    });

    testWidgets('shows twelve months and a show-all when more have passed', (tester) async {
      final p = await plan(
        tester,
        prepare: (s) => s.planHistory = planHistoryShape(extraPaidMonths: 9),
      );
      await tapVisible(tester, find.text('More about this plan', skipOffstage: false));

      expect(text('Show all 16 months'), findsOneWidget);
      expect(text('May 2025'), findsNothing, reason: 'the thirteenth back, beyond the twelve');
      expect(text('August 2025'), findsOneWidget);

      await p.tap('Show all 16 months');

      expect(text('Show the last 12 months'), findsOneWidget);
      expect(text('May 2025'), findsOneWidget);
    });

    testWidgets('with no history yet shows the projections and one hint, never an error', (
      tester,
    ) async {
      final p = await plan(tester, prepare: (s) => s.planHistory = planHistoryShape(empty: true));

      expect(
        find.textContaining('The progress line appears once the plan has history'),
        findsOneWidget,
      );
      expect(find.textContaining('Actual progress starts'), findsNothing);
      expect(find.byType(SegmentedButton<PlanHistoryRange>, skipOffstage: false), findsNothing);
      expect(text('Paid each month'), findsNothing);
      final chart = tester.widget<MonthsLineChart>(find.byType(MonthsLineChart).first);
      expect(chart.series.any((s) => s.apart), isFalse);
      // The projections stay placed by month: no day on any point.
      expect(chart.series.every((s) => s.points.every((point) => point.day == null)), isTrue);
      // Only Today is marked.
      expect(chart.markers.any((m) => m.short == 'Today'), isTrue);
      expect(p.server.misses, isEmpty);
    });

    for (final (name, answer) in <(String, HistoryAnswer Function(String)?)>[
      ('a server a release behind (404)', null),
      ('a history that fails (500)', (_) => (status: 500, body: {'code': 'internal-error'})),
      ('a history of a body nobody can read', (_) => (status: 200, body: {'nonsense': true})),
    ]) {
      testWidgets('keeps the old chart exactly as it was for $name', (tester) async {
        await plan(tester, prepare: (s) => s.planHistory = answer);

        expect(find.byType(SegmentedButton<PlanHistoryRange>, skipOffstage: false), findsNothing);
        expect(text('Paid each month'), findsNothing);
        expect(text('Today'), findsNothing);
        final chart = tester.widget<MonthsLineChart>(find.byType(MonthsLineChart).first);
        expect(chart.series.any((s) => s.apart), isFalse);
        expect(chart.series.every((s) => s.points.every((point) => point.day == null)), isTrue);
        expect(chart.markersLabel, 'When each debt clears');
        expect(chart.markers.any((m) => m.short != null), isFalse);
        // No error is shown for it: the screen never fails for want of the history.
        expect(find.byIcon(Icons.error_outline), findsNothing);
      });
    }

    testWidgets('draws nothing of the history for a plan in another currency', (tester) async {
      await plan(tester, prepare: (s) => s.planHistory = planHistoryShape(currency: 'EUR'));

      expect(text('Paid each month'), findsNothing);
      expect(text('Today'), findsNothing);
    });

    testWidgets('a VIEWER reads the same history, with no control that writes', (tester) async {
      final p = await plan(tester, prepare: withHistory, state: 'viewer', who: 'viewer');
      await tapVisible(tester, find.text('More about this plan', skipOffstage: false));

      expect(text('Paid each month'), findsOneWidget);
      expect(p.writes, isEmpty);
      expect(p.server.misses, isEmpty);
    });
  });

  group('Kept balances', () {
    late List<Map<String, Object?>> kept;

    void withKept(FixtureServer s) {
      kept = demoKept();
      s
        ..keptBalances = ((_) => pageOf(kept))
        ..pastBalanceWrite = (method, id, anchor, body) {
          if (method == 'DELETE') {
            kept.removeWhere((b) => b['id'] == anchor);
            return (status: 204, body: null);
          }
          final sent = body! as Map<String, Object?>;
          kept.insert(1, keptBalance('anc-new', sent['date']! as String, '${sent['balance']}00'));
          return (status: 201, body: kept[1]);
        };
    }

    Future<void> typeBalance(WidgetTester tester, String value) async {
      final field = find.widgetWithText(TextFormField, 'Balance on that date');
      await tester.enterText(field, value);
      await tester.pump();
    }

    /// The picker's text entry, as the log-payment test drives it.
    Future<void> pickDate(WidgetTester tester, String us) async {
      await tapVisible(tester, find.byIcon(Icons.calendar_today_outlined));
      await tester.tap(find.byIcon(Icons.edit_outlined));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).last, us);
      await tester.tap(find.text('OK'));
      await tester.pumpAndSettle();
    }

    testWidgets('lists the kept balances newest first, and Remove only on an old statement', (
      tester,
    ) async {
      final p = await payments(tester, prepare: withKept);

      expect(p.server.served, contains('GET /api/debts/deb-0001/balances?page=0&size=50'));
      expect(text('Kept balances'), findsOneWidget);
      expect(text('Confirmed balance'), findsOneWidget);
      expect(text('Old statement'), findsNWidgets(2));
      expect(text('Aug 20, 2026'), findsWidgets);
      expect(text(r'$6,720.50'), findsOneWidget, reason: "the server's string, formatted");
      // Newest first, as the server sent them.
      expect(
        tester.getTopLeft(text(r'$6,410.00')).dy,
        lessThan(tester.getTopLeft(text(r'$6,720.50')).dy),
      );
      // Remove sits on the two old statements, each named for its date, and not on the confirmation.
      expect(find.widgetWithText(OutlinedButton, 'Remove', skipOffstage: false), findsNWidgets(2));
      expect(find.bySemanticsLabel('Remove the old statement from Mar 31, 2026'), findsOneWidget);
      expect(find.text('Add an old statement'), findsOneWidget);
      expect(p.server.misses, isEmpty);
    });

    testWidgets('is absent from a server a release behind, with no error', (tester) async {
      final p = await payments(tester);

      expect(text('Kept balances'), findsNothing);
      expect(text('Add an old statement'), findsNothing);
      expect(find.byIcon(Icons.error_outline), findsNothing);
      expect(text('Payment history'), findsOneWidget);
      expect(p.server.misses, isEmpty);
    });

    testWidgets('gives a VIEWER the list and neither Add nor Remove', (tester) async {
      final p = await payments(tester, prepare: withKept, state: 'viewer', who: 'viewer');

      expect(text('Kept balances'), findsOneWidget);
      expect(text('Old statement'), findsNWidgets(2));
      expect(text('Add an old statement'), findsNothing);
      expect(find.widgetWithText(OutlinedButton, 'Remove', skipOffstage: false), findsNothing);
      expect(p.writes, isEmpty);
    });

    testWidgets('offers no old statement for a debt that reads its balance from a card', (
      tester,
    ) async {
      final p = await payments(
        tester,
        prepare: (s) {
          withKept(s);
          s.transform = (path, body) {
            if (path != '/api/debts/deb-0001' || body is! Map<String, Object?>) return null;
            final debt = {...body['debt']! as Map<String, Object?>, 'balanceFromAccount': true};
            return {...body, 'debt': debt};
          };
        },
      );

      // The list is still there to read; the way to add to it is not.
      expect(text('Kept balances'), findsOneWidget);
      expect(text('Add an old statement'), findsNothing);
      expect(text('Log a payment'), findsNothing);
      expect(p.server.misses, isEmpty);
    });

    group('adding one', () {
      testWidgets('sends the date and the balance as the string typed, then reads again', (
        tester,
      ) async {
        final p = await payments(tester, prepare: withKept);

        await p.tap('Add an old statement');
        expect(find.textContaining("not today's balance"), findsOneWidget);
        expect(find.textContaining('Before Aug 20, 2026'), findsOneWidget);
        await pickDate(tester, '01/15/2020');
        await typeBalance(tester, '1200.50');
        await p.tap('Add statement');

        expect(p.writes, ['POST /api/debts/deb-0001/past-balances']);
        expect(p.server.handBodies, [
          {'date': '2020-01-15', 'balance': '1200.50'},
        ]);
        expect(p.server.handBodies.single, isA<Map<String, Object?>>());
        expect((p.server.handBodies.single! as Map<String, Object?>)['balance'], isA<String>());
        expect(
          text('Old statement added. Your history now reaches back to Jan 15, 2020.'),
          findsOneWidget,
        );
        expect(
          p.server.served.where((s) => s.startsWith('GET /api/debts/deb-0001/balances')),
          hasLength(2),
          reason: 'the card re-reads after a write',
        );
        expect(text('Jan 15, 2020'), findsOneWidget);
      });

      testWidgets('accepts zero, which is not negative', (tester) async {
        final p = await payments(tester, prepare: withKept);

        await p.tap('Add an old statement');
        await pickDate(tester, '01/15/2020');
        await typeBalance(tester, '0');
        await p.tap('Add statement');

        expect(p.writes, ['POST /api/debts/deb-0001/past-balances']);
      });

      testWidgets('asks for a date before anything is sent', (tester) async {
        final p = await payments(tester, prepare: withKept);

        await p.tap('Add an old statement');
        await typeBalance(tester, '10');
        await p.tap('Add statement');

        expect(text("Choose the statement's date."), findsOneWidget);
        expect(p.writes, isEmpty);
      });

      for (final balance in ['-5', '12.34567', 'abc', '']) {
        testWidgets('refuses the balance "$balance" without a round trip', (tester) async {
          final p = await payments(tester, prepare: withKept);

          await p.tap('Add an old statement');
          await pickDate(tester, '01/15/2020');
          await typeBalance(tester, balance);
          await p.tap('Add statement');

          expect(
            find.textContaining(
              balance.isEmpty ? 'This field is required.' : 'Enter an amount using digits',
            ),
            findsOneWidget,
          );
          expect(p.writes, isEmpty);
          expect(text('Add statement'), findsOneWidget, reason: 'the sheet stays open');
        });
      }

      for (final (name, status, code, params, said)
          in <(String, int, String, Map<String, Object?>, String)>[
            (
              'the most it can keep',
              409,
              'past-balance-limit-reached',
              {},
              'already has the most old statements it can keep',
            ),
            (
              'a debt read from a card',
              409,
              'debt-balance-from-account',
              {},
              'balance comes from its transactions',
            ),
            (
              'a field it did not accept',
              400,
              'validation-failed',
              {
                'fields': ['date'],
              },
              'Some of what you entered is not valid',
            ),
          ]) {
        testWidgets('says what the server refused for $name, in words', (tester) async {
          final p = await payments(
            tester,
            prepare: (s) {
              withKept(s);
              s.pastBalanceWrite = (_, _, _, _) =>
                  (status: status, body: {'status': status, 'code': code, 'params': params});
            },
          );

          await p.tap('Add an old statement');
          await pickDate(tester, '01/15/2020');
          await typeBalance(tester, '10');
          await p.tap('Add statement');

          expect(find.textContaining(said), findsOneWidget);
          // The sheet stays open with the sentence in it, and never the raw code.
          expect(text('Add statement'), findsOneWidget);
          expect(find.textContaining(code), findsNothing);
          if (params.isNotEmpty) {
            expect(text('This value was not accepted. Check it and try again.'), findsOneWidget);
          }
        });
      }
    });

    group('removing one', () {
      Finder confirm() =>
          find.descendant(of: find.byType(AlertDialog), matching: find.text('Remove'));

      testWidgets('asks before removing, and removes nothing when told no', (tester) async {
        final p = await payments(tester, prepare: withKept);

        await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Remove').first);

        expect(text('Remove this old statement?'), findsOneWidget);
        expect(find.textContaining(r'The balance of $6,410.00 on Mar 31, 2026'), findsOneWidget);
        await tapVisible(tester, find.text('Cancel'));

        expect(p.writes, isEmpty);
        expect(find.byType(AlertDialog), findsNothing);
      });

      testWidgets('removes the confirmed statement by its id, then reads again', (tester) async {
        final p = await payments(tester, prepare: withKept);

        await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Remove').first);
        await tapVisible(tester, confirm());

        expect(p.writes, ['DELETE /api/debts/deb-0001/past-balances/anc-0002']);
        expect(text('Old statement removed.'), findsOneWidget);
        expect(text(r'$6,410.00'), findsNothing);
        expect(
          p.server.served.where((s) => s.startsWith('GET /api/debts/deb-0001/balances')),
          hasLength(2),
        );
      });

      testWidgets('removes a replaced balance, such as a mistyped date, in its own words (#74)', (
        tester,
      ) async {
        final p = await payments(
          tester,
          prepare: (s) {
            withKept(s);
            kept
              ..removeRange(1, kept.length)
              ..add(keptBalance('anc-typo', '2002-08-20', '6900.0000', source: 'CONFIRMED'));
          },
        );

        expect(find.bySemanticsLabel(RegExp('Remove the balance from')), findsOneWidget);
        await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Remove').first);
        expect(text('Remove this balance?'), findsOneWidget);
        await tapVisible(tester, confirm());

        expect(p.writes, ['DELETE /api/debts/deb-0001/past-balances/anc-typo']);
        expect(text('Balance removed. Your history no longer reads it.'), findsOneWidget);
      });

      testWidgets('says a refused remove beside the list, in words', (tester) async {
        final p = await payments(
          tester,
          prepare: (s) {
            withKept(s);
            s.pastBalanceWrite = (_, _, _, _) =>
                (status: 409, body: {'status': 409, 'code': 'conflict'});
          },
        );

        await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Remove').first);
        await tapVisible(tester, confirm());

        expect(find.byType(AlertDialog), findsNothing);
        expect(find.textContaining('That conflicts with a change made elsewhere'), findsOneWidget);
        expect(p.writes, ['DELETE /api/debts/deb-0001/past-balances/anc-0002']);
      });

      testWidgets('is refused offline before anything is sent', (tester) async {
        final p = await payments(tester, prepare: withKept);
        await p.believeOffline();

        await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Remove').first);

        expect(find.byType(AlertDialog), findsNothing);
        expect(p.writes, isEmpty);
      });
    });
  });
}
