import 'package:budget_owl/features/planner/data/planner_repository.dart';
import 'package:budget_owl/features/planner/presentation/change_list.dart';
import 'package:budget_owl/features/planner/presentation/comparison_lines.dart';
import 'package:budget_owl/features/planner/presentation/side_by_side.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import 'planner_hand.dart';

/// The Planner's lists, scenario and month, through the widget tree against
/// `planner.generated.json` (MobilePlannerFixtureIT). Each test starts in the state the recording
/// reached, and what it asserts is what the phone showed and sent.
void main() {
  const scenario = 'scn-raise-in-october';

  /// [finder] within the month's items, behind *Every figure for {month}*.
  Finder inLines(Finder finder) => find.descendant(of: find.byType(LinesSection), matching: finder);

  /// [finder] within the Changes list.
  Finder inChanges(Finder finder) => find.descendant(of: find.byType(ChangeList), matching: finder);

  /// The change row that names [name].
  Finder changeRow(String name) => find.ancestor(
    of: inChanges(find.text(name)),
    matching: find.byWidgetPredicate((w) => w.runtimeType.toString() == '_ChangeRow'),
  );

  /// Opens the next 12 months' blocks.
  Future<void> showTable(WidgetTester tester) async {
    await revealIn(tester, find.text('Show as a table'));
    await tapVisible(tester, find.text('Show as a table'));
    await settle(tester);
  }

  group('the list', () {
    testWidgets('Planner is under More, and the list reads the scenarios by page', (tester) async {
      final p = await openPlanner(tester);

      expect(find.text('What if…'), findsWidgets);
      expect(find.text('Raise in October'), findsOneWidget);
      // Who made it, from the members read, and how many changes.
      expect(find.text('Ada · 2 changes'), findsOneWidget);
      expect(find.text('Scenarios never change your real budget.'), findsOneWidget);
      expect(p.server.served, contains('GET /api/scenarios?page=0&size=50'));
      expect(p.writes, isEmpty);
    });

    testWidgets('without the members read, a row says its count alone', (tester) async {
      await openPlanner(tester, prepare: (s) => answerMembers(s, status: 403));

      expect(find.text('2 changes'), findsOneWidget);
      expect(find.textContaining('Ada ·'), findsNothing);
    });

    testWidgets('a maker who has left the household is not guessed at', (tester) async {
      await openPlanner(tester, prepare: (s) => answerMembers(s, members: const []));

      expect(find.text('2 changes'), findsOneWidget);
    });

    testWidgets('an empty Planner says a new scenario starts as the real plan', (tester) async {
      await openPlanner(tester, state: 'empty');

      expect(find.text('Nothing to compare yet'), findsOneWidget);
      expect(find.text('Try a cheaper flat, a new job or an extra debt payment.'), findsOneWidget);
      expect(find.text('New scenario'), findsOneWidget);
    });

    testWidgets('an empty Planner offers a VIEWER nothing to make', (tester) async {
      await openPlanner(tester, state: 'empty', who: 'viewer');

      expect(find.text('Nothing to compare yet'), findsOneWidget);
      expect(find.text('New scenario'), findsNothing);
    });

    testWidgets('a list that cannot be read says so and offers Try again', (tester) async {
      await openPlanner(
        tester,
        prepare: (s) =>
            (Hand()..answer('GET /api/scenarios', 500, problem(500, 'internal-error'))).attach(s),
      );

      expect(find.text('Try again'), findsOneWidget);
      expect(find.text('Raise in October'), findsNothing);
    });

    testWidgets('a scenario that needs a look says how many', (tester) async {
      await openPlanner(
        tester,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios' && body is Map<String, Object?>) {
            final rows = (body['content']! as List<Object?>).cast<Map<String, Object?>>();
            return {
              ...body,
              'content': [
                {...rows.first, 'needsLookCount': 1},
              ],
            };
          }
          return null;
        },
      );

      expect(find.text('1 needs a look'), findsOneWidget);
    });

    testWidgets('a VIEWER sees the list and no New, Duplicate, Rename or Delete', (tester) async {
      await openPlanner(tester, state: 'raise-added', who: 'viewer');

      expect(find.text('Raise in October'), findsOneWidget);
      expect(find.text('New scenario'), findsNothing);
      expect(find.byIcon(Icons.more_vert), findsNothing);
      expect(find.text('You can look, not change.'), findsOneWidget);
    });

    testWidgets('stops at ten scenarios, says so, and offers no New', (tester) async {
      await openPlanner(
        tester,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios' && body is Map<String, Object?>) {
            final one = (body['content']! as List<Object?>).cast<Map<String, Object?>>().first;
            return {
              ...body,
              'content': [
                for (var i = 0; i < 10; i++) {...one, 'id': 'scn-$i', 'name': 'Plan $i'},
              ],
            };
          }
          return null;
        },
      );

      expect(find.text('You have 10 scenarios. Delete one to add more.'), findsOneWidget);
      final button = tester.widget<FilledButton>(find.widgetWithText(FilledButton, 'New scenario'));
      expect(button.onPressed, isNull);
    });
  });

  group('a scenario', () {
    testWidgets('opens on its changes, by id, and lists each in words', (tester) async {
      final p = await openScenario(tester);

      expect(p.server.served, contains('GET /api/scenarios/$scenario'));
      // Each change: its item, its kind as a chip, and one line from its own fields.
      await revealIn(tester, inChanges(find.text('Salary')));
      expect(
        find.descendant(of: changeRow('Salary'), matching: find.text('Changed')),
        findsOneWidget,
      );
      expect(find.descendant(of: changeRow('Gym'), matching: find.text('Added')), findsOneWidget);
      expect(
        find.descendant(of: changeRow('Gym'), matching: find.textContaining(r'$45.00')),
        findsOneWidget,
      );
      expect(find.text('Apply to my budget…'), findsNWidgets(2));
      expect(find.text('Add a change'), findsOneWidget);
      expect(p.server.served.where((s) => s.contains('Raise')), isEmpty, reason: 'ids, not names');
    });

    testWidgets('one with no changes says it matches the real plan', (tester) async {
      await openScenario(tester, state: 'scenario-made');

      expect(find.text('No changes yet. This matches your real plan.'), findsOneWidget);
    });

    testWidgets('a change whose target moved offers Use real value, and a gone one Remove', (
      tester,
    ) async {
      await openScenario(
        tester,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios/$scenario' && body is Map<String, Object?>) {
            final changes = (body['changes']! as List<Object?>).cast<Map<String, Object?>>();
            return {
              ...body,
              'changes': [
                {...changes[0], 'status': 'TARGET_CHANGED'},
                {...changes[1], 'status': 'TARGET_GONE'},
              ],
            };
          }
          return null;
        },
      );

      expect(
        find.text('Salary changed in your real plan. The scenario keeps its value.'),
        findsOne,
      );
      expect(find.text('Gym is gone from your real plan.'), findsOneWidget);
      expect(find.text('Use real value'), findsOneWidget);
      expect(find.text('Remove'), findsOneWidget);
      // A change that cannot be applied is not offered for apply.
      expect(find.text('Apply to my budget…'), findsOneWidget);
    });

    testWidgets('a change a newer version made is shown and never applied', (tester) async {
      await openScenario(
        tester,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios/$scenario' && body is Map<String, Object?>) {
            final changes = (body['changes']! as List<Object?>).cast<Map<String, Object?>>();
            return {
              ...body,
              'changes': [
                {...changes[0], 'status': 'UNREADABLE'},
                changes[1],
              ],
            };
          }
          return null;
        },
      );

      expect(find.text('Made by a newer version of Nightjar Budget.'), findsOneWidget);
      expect(find.text('Apply to my budget…'), findsOneWidget);
    });

    testWidgets('one that is gone says so', (tester) async {
      await openScenario(
        tester,
        prepare: (s) =>
            (Hand()..answer('GET /api/scenarios/$scenario', 404, problem(404, 'not-found'))).attach(
              s,
            ),
      );

      expect(find.text('That scenario could not be found.'), findsOneWidget);
    });
  });

  group('the month', () {
    testWidgets('opens on next month and reads that one comparison', (tester) async {
      final p = await openScenario(tester, month: true);

      expect(find.text('September 2026'), findsWidgets);
      expect(p.server.served, contains('GET /api/scenarios/$scenario/comparison?month=2026-09'));
    });

    testWidgets("real, scenario and the server's difference are stacked, in words", (tester) async {
      await openScenario(tester, month: true);

      // September: Gym is added at $45.00; the raise starts in October.
      expect(find.text('Real'), findsWidgets);
      expect(find.text('Scenario'), findsWidgets);
      expect(find.text('Difference'), findsWidgets);
      await revealIn(tester, find.text(r'+$45.00 more'));
      expect(find.text(r'+$45.00 more'), findsOneWidget);
      expect(find.text('No change'), findsWidgets);
    });

    testWidgets("still free leads, real beside scenario, with the server's difference", (
      tester,
    ) async {
      await openScenario(tester);

      final sides = find.byType(SideBySide);
      expect(find.descendant(of: sides, matching: find.text('Real budget')), findsOneWidget);
      expect(find.descendant(of: sides, matching: find.text('This scenario')), findsOneWidget);
      // September: Gym is added at $45.00, so $45.00 less is still free. The sign is a character
      // and a word.
      expect(find.descendant(of: sides, matching: find.text(r'−$45.00')), findsOneWidget);
      expect(find.descendant(of: sides, matching: find.text('less still free')), findsOneWidget);
    });

    testWidgets('the difference is read from the server, never worked out', (tester) async {
      await openScenario(
        tester,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios/$scenario/comparison' && body is Map<String, Object?>) {
            final difference = body['difference']! as Map<String, Object?>;
            return {
              ...body,
              'difference': {...difference, 'left': '999.0000'},
            };
          }
          return null;
        },
      );

      final sides = find.byType(SideBySide);
      expect(find.descendant(of: sides, matching: find.text(r'+$999.00')), findsOneWidget);
      expect(find.descendant(of: sides, matching: find.text('more still free')), findsOneWidget);
      expect(find.descendant(of: sides, matching: find.text(r'−$45.00')), findsNothing);
    });

    testWidgets('Add a change opens every item of the month', (tester) async {
      await openScenario(tester);
      expect(find.byType(LinesSection), findsNothing);

      await revealIn(tester, find.text('Add a change'));
      await tapVisible(tester, find.text('Add a change'));
      await settle(tester);

      expect(find.byType(LinesSection), findsWidgets);
      expect(find.text('Add a bill'), findsOneWidget);
    });

    testWidgets("lines carry Added, and the figures are the server's", (tester) async {
      await openScenario(tester, month: true);

      await revealIn(tester, inLines(find.text('Gym')));
      expect(inLines(find.text('Added')), findsOneWidget);
      expect(find.text(r'$45.00'), findsWidgets);
    });

    testWidgets('picking October shows the raise as Changed, in words with a sign', (tester) async {
      final p = await openScenario(tester, month: true);

      await tapVisible(tester, find.byType(DropdownButtonFormField<YearMonth>));
      await tapVisible(tester, find.text('October 2026').last);

      expect(p.server.served, contains('GET /api/scenarios/$scenario/comparison?month=2026-10'));
      await revealIn(tester, inLines(find.text('Salary')));
      expect(inLines(find.text('Changed')), findsOneWidget);
      await revealIn(tester, find.textContaining('more left'));
      expect(find.text(r'+$355.00 more left'), findsOneWidget);
    });

    testWidgets('a note under the figures is worded from its code, and an unknown code is silent', (
      tester,
    ) async {
      await openScenario(
        tester,
        month: true,
        prepare: (s) => s.transform = (path, body) {
          if (path.endsWith('/comparison') && body is Map<String, Object?>) {
            return {
              ...body,
              'note': {'code': 'paid-off-debts-left-out', 'message': 'not shown'},
            };
          }
          return null;
        },
      );

      await revealIn(
        tester,
        find.text('A debt your plan pays off before this month is left out, with its bill.'),
      );
      expect(find.text('not shown'), findsNothing);
    });

    testWidgets('a line the scenario could not apply says Needs a look', (tester) async {
      await openScenario(
        tester,
        month: true,
        prepare: (s) => s.transform = (path, body) {
          if (path.endsWith('/comparison') && body is Map<String, Object?>) {
            final bills = (body['bills']! as List<Object?>).cast<Map<String, Object?>>();
            return {
              ...body,
              'bills': [
                {...bills.first, 'mark': 'STALE'},
                bills.last,
              ],
            };
          }
          return null;
        },
      );

      await revealIn(tester, inLines(find.text('Rent')));
      expect(inLines(find.text('Needs a look')), findsOneWidget);
    });

    testWidgets('a changed line whose real item moved says Needs a look, as Changes does (#91)', (
      tester,
    ) async {
      await openScenario(
        tester,
        month: true,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios/$scenario/comparison' && body is Map<String, Object?>) {
            final income = (body['income']! as List<Object?>).cast<Map<String, Object?>>();
            return {
              ...body,
              'income': [
                for (final line in income)
                  {...line, if (line['name'] == 'Salary') 'needsLook': true},
              ],
            };
          }
          return null;
        },
      );

      await revealIn(tester, inLines(find.text('Salary')));
      expect(inLines(find.text('Needs a look')), findsOneWidget);
      expect(inLines(find.text('Changed')), findsNothing);
      expect(
        inLines(find.text('Added')),
        findsOneWidget,
        reason: 'a change that applies keeps its word',
      );
    });

    testWidgets('a server without needsLook leaves a line its own word', (tester) async {
      await openScenario(
        tester,
        month: true,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios/$scenario/comparison' && body is Map<String, Object?>) {
            final income = (body['income']! as List<Object?>).cast<Map<String, Object?>>();
            return {
              ...body,
              'income': [
                for (final line in income) {...line, 'needsLook': true}..remove('needsLook'),
              ],
            };
          }
          return null;
        },
      );

      await revealIn(tester, inLines(find.text('Salary')));
      expect(inLines(find.text('Changed')), findsOneWidget);
      expect(inLines(find.text('Needs a look')), findsNothing);
    });

    testWidgets('a rate limit keeps the figures, says when to try again, and offers Try again', (
      tester,
    ) async {
      final hand = Hand();
      final p = await openScenario(tester, month: true);
      expect(find.text('September 2026'), findsWidgets);

      hand
        ..on(
          'GET /api/scenarios/$scenario/comparison',
          (_, _) => (status: 429, body: problem(429, 'rate-limited', {'retryAfterSeconds': 45})),
        )
        ..attach(p.server);
      await tester.runAsync(
        () => p.container
            .read(comparisonProvider(ComparisonQuery(scenario, YearMonth(2026, 9))).notifier)
            .refresh(),
      );
      await settle(tester);

      expect(find.text('Too many attempts. Wait 45 seconds and try again.'), findsOneWidget);
      expect(find.text('Try again'), findsOneWidget);
      await revealIn(tester, inLines(find.text('Gym')));
      expect(inLines(find.text('Gym')), findsOneWidget, reason: 'the last figures stay on screen');

      p.server.intercept = null;
      await p.tap('Try again');
      expect(find.text('Too many attempts. Wait 45 seconds and try again.'), findsNothing);
    });
  });

  group('the next 12 months', () {
    testWidgets('sit between the month and the changes, and list each month in words', (
      tester,
    ) async {
      final p = await openScenario(tester);

      expect(p.server.served, contains('GET /api/scenarios/$scenario/months'));
      await revealIn(tester, find.text('Next 12 months'));
      expect(find.text('Next 12 months'), findsOneWidget);
      final month = tester.getTopLeft(find.byType(SideBySide)).dy;
      final run = tester.getTopLeft(find.text('Next 12 months')).dy;
      final changes = tester.getTopLeft(find.byType(ChangeList)).dy;
      expect(month, lessThan(run));
      expect(run, lessThan(changes));
      await showTable(tester);
      await revealIn(tester, find.text('July 2027'));
      expect(find.text('July 2027'), findsOneWidget);
      expect(find.text(r'+$355.00 more left'), findsWidgets);
    });

    testWidgets('a VIEWER reads the same run', (tester) async {
      await openScenario(tester, state: 'raise-added', who: 'viewer');

      await showTable(tester);
      await revealIn(tester, find.text('October 2026'));
      expect(find.text(r'+$400.00 more left'), findsWidgets);
    });

    testWidgets('a rate limit keeps the months and says when to try again', (tester) async {
      final hand = Hand();
      final p = await openScenario(tester);

      hand
        ..on(
          'GET /api/scenarios/$scenario/months',
          (_, _) => (status: 429, body: problem(429, 'rate-limited', {'retryAfterSeconds': 45})),
        )
        ..attach(p.server);
      await tester.runAsync(() => p.container.read(runProvider(scenario).notifier).refresh());
      await settle(tester);

      expect(find.text('Too many attempts. Wait 45 seconds and try again.'), findsOneWidget);
      await showTable(tester);
      await revealIn(tester, find.text('July 2027'));
      expect(find.text('July 2027'), findsOneWidget, reason: 'the last months stay on screen');
    });
  });
}
