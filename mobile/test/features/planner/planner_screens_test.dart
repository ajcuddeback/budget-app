import 'package:budget_owl/features/planner/data/planner_repository.dart';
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

  group('the list', () {
    testWidgets('Planner is under More, and the list reads the scenarios by page', (tester) async {
      final p = await openPlanner(tester);

      expect(find.text('Raise in October'), findsOneWidget);
      expect(find.text('Changes: 2'), findsOneWidget);
      expect(p.server.served, contains('GET /api/scenarios?page=0&size=50'));
      expect(p.server.served.where((s) => s.contains('household')), isEmpty);
      expect(p.writes, isEmpty);
    });

    testWidgets('an empty Planner says a new scenario starts as the real plan', (tester) async {
      await openPlanner(tester, state: 'empty');

      expect(find.text('No scenarios yet. A new one starts as your real plan.'), findsOneWidget);
      expect(find.text('New scenario'), findsOneWidget);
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

      expect(find.text('Needs a look: 1'), findsOneWidget);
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
      expect(find.text('Change income Salary'), findsOneWidget);
      expect(find.text('Add bill Gym'), findsOneWidget);
      expect(find.text('Apply to my budget…'), findsNWidgets(2));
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

      expect(find.text('Made by a newer version of Budget Owl.'), findsOneWidget);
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

    testWidgets("lines carry Added, and the figures are the server's", (tester) async {
      await openScenario(tester, month: true);

      await revealIn(tester, find.text('Gym'));
      expect(find.text('Added'), findsOneWidget);
      expect(find.text(r'$45.00'), findsWidgets);
    });

    testWidgets('picking October shows the raise as Changed, in words with a sign', (tester) async {
      final p = await openScenario(tester, month: true);

      await tapVisible(tester, find.byType(DropdownButtonFormField<YearMonth>));
      await tapVisible(tester, find.text('October 2026').last);

      expect(p.server.served, contains('GET /api/scenarios/$scenario/comparison?month=2026-10'));
      await revealIn(tester, find.text('Salary'));
      expect(find.text('Changed'), findsOneWidget);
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

      await revealIn(tester, find.text('Rent'));
      expect(find.text('Needs a look'), findsOneWidget);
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

      await revealIn(tester, find.text('Salary'));
      expect(find.text('Needs a look'), findsOneWidget);
      expect(find.text('Changed'), findsNothing);
      expect(find.text('Added'), findsOneWidget, reason: 'a change that applies keeps its word');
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

      await revealIn(tester, find.text('Salary'));
      expect(find.text('Changed'), findsOneWidget);
      expect(find.text('Needs a look'), findsNothing);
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
      await revealIn(tester, find.text('Gym'));
      expect(find.text('Gym'), findsOneWidget, reason: 'the last figures stay on screen');

      p.server.intercept = null;
      await p.tap('Try again');
      expect(find.text('Too many attempts. Wait 45 seconds and try again.'), findsNothing);
    });
  });

  group('the next 12 months', () {
    testWidgets('sit under the changes, and list each month in words', (tester) async {
      final p = await openScenario(tester);

      expect(p.server.served, contains('GET /api/scenarios/$scenario/months'));
      await revealIn(tester, find.text('Next 12 months'));
      expect(find.text('Next 12 months'), findsOneWidget);
      await revealIn(tester, find.text('July 2027'));
      expect(find.text('July 2027'), findsOneWidget);
      expect(find.text(r'+$355.00 more left'), findsWidgets);
    });

    testWidgets('are not on the month view', (tester) async {
      await openScenario(tester, month: true);

      expect(find.text('Next 12 months'), findsNothing);
    });

    testWidgets('a VIEWER reads the same run', (tester) async {
      await openScenario(tester, state: 'raise-added', who: 'viewer');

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
      await revealIn(tester, find.text('July 2027'));
      expect(find.text('July 2027'), findsOneWidget, reason: 'the last months stay on screen');
    });
  });
}
