import 'package:budget_owl/features/planner/data/planner_repository.dart';
import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/presentation/change_list.dart';
import 'package:budget_owl/features/planner/presentation/comparison_lines.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../plans_harness.dart';
import 'planner_hand.dart';

/// What the Planner writes, and what it refuses to. A write is checked against the recorded
/// exchange it matches (an unrecorded body is a fixture miss, which fails the test), or against a
/// hand-written route in `planner_hand.dart` where the recording never sent that body.
void main() {
  const scenario = 'scn-raise-in-october';
  const changes = '/api/scenarios/$scenario/changes';

  Future<void> type(WidgetTester tester, String label, String text) async {
    final field = find.widgetWithText(TextFormField, label);
    await revealIn(tester, field);
    await tester.enterText(field, text);
    await tester.pump();
  }

  /// The open scenario's app bar menu: Duplicate and Delete.
  Future<void> menu(WidgetTester tester, String item) async {
    await tapVisible(tester, find.byIcon(Icons.more_vert));
    await tapVisible(tester, find.text(item).last);
  }

  group('scenarios', () {
    testWidgets('a new one is named, made, and opened', (tester) async {
      final p = await openPlanner(tester, state: 'empty');

      await p.tap('New scenario');
      await type(tester, 'Name', '  Raise in October ');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'New scenario').last);

      expect(p.writes, ['POST /api/scenarios']);
      expect(p.server.state, 'scenario-made');
      expect(p.server.served, contains('GET /api/scenarios/$scenario'));
      expect(find.text('No changes yet. This matches your real plan.'), findsOneWidget);
    });

    testWidgets('a name must be given, and one that is taken is said in words', (tester) async {
      final p = await openPlanner(tester, state: 'raise-applied');

      await p.tap('New scenario');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'New scenario').last);
      expect(find.text('This field is required.'), findsOneWidget);
      expect(p.writes, isEmpty);

      await type(tester, 'Name', 'Raise in October');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'New scenario').last);

      expect(find.text('You already have a scenario with that name.'), findsOneWidget);
      expect(find.text('New scenario'), findsWidgets, reason: 'the dialog stays open');
    });

    testWidgets('rename, on the open scenario, carries the version it read', (tester) async {
      final p = await openScenario(tester, state: 'raise-applied');

      await p.tapTooltip('Rename Raise in October');
      await type(tester, 'Name', 'Raise in November');
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Rename'));

      expect(p.writes, ['PATCH /api/scenarios/$scenario']);
      expect(find.text('Renamed.'), findsOneWidget);
    });

    testWidgets('duplicate starts from the scenario it copies, and opens the copy', (tester) async {
      // The recording never read the copy back: it is answered with the original's bodies.
      final p = await openScenario(
        tester,
        state: 'raise-applied',
        prepare: (s) {
          const copy = '/api/scenarios/scn-raise-in-october-copy';
          Map<String, Object?> recorded(String path) =>
              fixtureBody('planner', state: 'raise-applied', path: path)! as Map<String, Object?>;
          (Hand()
                ..on('GET $copy', (_, _) {
                  final body = recorded('/api/scenarios/$scenario');
                  return (status: 200, body: {...body, 'id': 'scn-raise-in-october-copy'});
                })
                ..on(
                  'GET $copy/comparison',
                  (_, uri) => (
                    status: 200,
                    body: recorded(
                      '/api/scenarios/$scenario/comparison?month=${uri.queryParameters['month']}',
                    ),
                  ),
                )
                ..on(
                  'GET $copy/months',
                  (_, _) => (status: 200, body: recorded('/api/scenarios/$scenario/months')),
                ))
              .attach(s);
        },
      );

      await menu(tester, 'Duplicate');
      expect(find.widgetWithText(TextFormField, 'Raise in October copy'), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Duplicate'));

      expect(p.writes, ['POST /api/scenarios']);
      expect(p.server.served, contains('GET /api/scenarios?page=0&size=50'));
      expect(find.byTooltip('Rename Raise in October'), findsOneWidget, reason: 'the copy is open');
    });

    testWidgets('delete is confirmed, says the real budget is not affected, and goes back', (
      tester,
    ) async {
      final p = await openScenario(tester, state: 'raise-applied');

      await menu(tester, 'Delete');
      expect(find.text('Delete Raise in October?'), findsOneWidget);
      expect(find.text("Your real budget isn't affected."), findsOneWidget);
      await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Delete'));

      expect(p.writes, ['DELETE /api/scenarios/$scenario']);
      expect(find.text('What if…'), findsWidgets, reason: 'back on the list');
    });

    testWidgets('cancelling a delete sends nothing', (tester) async {
      final p = await openScenario(tester, state: 'raise-applied');

      await menu(tester, 'Delete');
      await tapVisible(tester, find.text('Cancel'));

      expect(p.writes, isEmpty);
    });

    testWidgets('offline, a new scenario says it needs a connection and sends nothing', (
      tester,
    ) async {
      final p = await openPlanner(tester, state: 'empty');
      await p.believeOffline();

      expect(find.text("You're offline — this needs a connection"), findsWidgets);
      await p.tap('New scenario');

      expect(find.text('Name'), findsNothing, reason: 'no dialog opens');
      expect(p.writes, isEmpty);
    });
  });

  group('changes', () {
    testWidgets('add a bill sends the schedule, and the amount as the string typed', (
      tester,
    ) async {
      final p = await openScenario(tester, state: 'raise-added', month: true);

      await p.tap('Add a bill');
      expect(find.text("Scenario: your real budget won't change."), findsOneWidget);
      await type(tester, 'Name', 'Gym');
      await type(tester, 'Amount', '45.00');
      await tapVisible(tester, find.text('Choose…'));
      await tapVisible(tester, find.text('10').last);
      await p.press('Save');

      // The recorded POST: this exact body, and the server moves to the state it left.
      expect(p.writes, ['POST $changes']);
      expect(p.server.state, 'bill-and-extra-added');
      expect(find.text('Gym'), findsWidgets);
    });

    testWidgets('a bill needs a day before it is sent', (tester) async {
      final p = await openScenario(tester, state: 'raise-added', month: true);

      await p.tap('Add a bill');
      await type(tester, 'Name', 'Gym');
      await type(tester, 'Amount', '45.00');
      await p.press('Save');

      expect(find.text('This field is required.'), findsOneWidget);
      expect(p.writes, isEmpty);
    });

    testWidgets('an amount that is not an amount is not sent', (tester) async {
      final p = await openScenario(tester, state: 'raise-added', month: true);

      await p.tap('Add a bill');
      await type(tester, 'Name', 'Gym');
      await type(tester, 'Amount', '-1');
      await p.press('Save');

      expect(
        find.text('Enter an amount using digits and a dot, like 200 or 49.99. No minus sign.'),
        findsOneWidget,
      );
      expect(p.writes, isEmpty);
    });

    testWidgets('editing an added item replaces its change with what the sheet holds', (
      tester,
    ) async {
      final p = await openScenario(tester, state: 'raise-applied', month: true);

      await tapVisible(tester, named('Edit Gym').first);
      expect(find.widgetWithText(TextFormField, '45'), findsOneWidget);
      await type(tester, 'Amount', '50.00');
      await p.press('Save');

      expect(p.writes, ['PATCH $changes/chg-2-add']);
    });

    testWidgets('undo takes the change out of the scenario only', (tester) async {
      final p = await openScenario(tester, state: 'raise-applied', month: true);

      await tapVisible(tester, named('Undo change to Gym').first);

      expect(p.writes, ['DELETE $changes/chg-2-add']);
    });

    testWidgets('editing a changed income starts from the change and sends only what differs', (
      tester,
    ) async {
      final hand = Hand();
      final p = await openScenario(
        tester,
        month: true,
        prepare: (s) => hand
          ..answer(
            'PATCH $changes/chg-1-edit',
            200,
            changeBody('chg-1-edit', 'EDIT', 'INCOME', 'inc-salary', 'Salary', {'amount': '3700'}),
          )
          ..attach(s),
      );

      await tapVisible(tester, named('Edit Salary').first);
      expect(find.widgetWithText(TextFormField, '3600'), findsOneWidget, reason: 'the change');
      await type(tester, 'Amount', '3700');
      await p.press('Save');

      expect(hand.sent('PATCH $changes/chg-1-edit'), [
        {
          'payload': {'amount': '3700', 'effectiveFrom': '2026-10-01'},
        },
      ]);
    });

    testWidgets('the debt plan\'s extra says "Change something first" until it differs', (
      tester,
    ) async {
      final hand = Hand();
      final p = await openScenario(
        tester,
        month: true,
        prepare: (s) => hand
          ..answer(
            'POST $changes',
            201,
            changeBody('chg-9', 'EDIT', 'DEBT_PLAN', null, '', {'extraAmount': '200'}),
          )
          ..attach(s),
      );

      await tapVisible(tester, named('Edit Extra each month').first);
      await p.press('Save');
      expect(find.text('Change something first.'), findsOneWidget);
      expect(hand.sent('POST $changes'), isEmpty);

      await type(tester, 'Extra each month', '200');
      await p.press('Save');

      expect(hand.sent('POST $changes'), [
        {
          'kind': 'EDIT',
          'targetType': 'DEBT_PLAN',
          'payload': {'extraAmount': '200'},
        },
      ], reason: 'no target id, and the amount a string');
    });

    testWidgets('removing a bill is one tap and one request', (tester) async {
      final hand = Hand();
      final p = await openScenario(
        tester,
        state: 'scenario-made',
        month: true,
        prepare: (s) => hand
          ..answer(
            'POST $changes',
            201,
            changeBody('chg-9', 'REMOVE', 'BILL', 'bill-rent', 'Rent', {}),
          )
          ..attach(s),
      );

      await tapVisible(tester, named('Remove Rent from this scenario').first);

      expect(hand.sent('POST $changes'), [
        {
          'kind': 'REMOVE',
          'targetType': 'BILL',
          'targetId': 'bill-rent',
          'payload': <String, Object?>{},
        },
      ]);
      expect(p.writes, ['POST $changes'], reason: 'one request, and no DELETE: nothing to replace');
    });

    testWidgets('retiring income asks for its last pay date', (tester) async {
      final hand = Hand();
      final p = await openScenario(
        tester,
        state: 'scenario-made',
        month: true,
        prepare: (s) => hand
          ..answer(
            'POST $changes',
            201,
            changeBody('chg-9', 'REMOVE', 'INCOME', 'inc-salary', 'Salary', {
              'endDate': '2026-08-28',
            }),
          )
          ..attach(s),
      );

      await tapVisible(tester, named('Remove Salary from this scenario').first);
      expect(find.text('Retire income'), findsWidgets);
      await p.press('Save');
      expect(find.text('This field is required.'), findsOneWidget);
      expect(hand.sent('POST $changes'), isEmpty);

      await tapVisible(tester, find.text('Last pay date'));
      await tapVisible(tester, find.text('28'));
      await tapVisible(tester, find.text('OK'));
      await p.press('Save');

      expect(hand.sent('POST $changes'), [
        {
          'kind': 'REMOVE',
          'targetType': 'INCOME',
          'targetId': 'inc-salary',
          'payload': {'endDate': '2026-08-28'},
        },
      ]);
    });

    testWidgets('an envelope is added for the month on screen', (tester) async {
      final hand = Hand();
      final p = await openScenario(
        tester,
        month: true,
        prepare: (s) => hand
          ..answer(
            'POST $changes',
            201,
            changeBody('chg-9', 'ADD', 'ENVELOPE', 'gen-9', 'Gifts', {'name': 'Gifts'}),
          )
          ..attach(s),
      );

      await p.tap('Add an envelope');
      expect(find.text('For September 2026.'), findsOneWidget);
      await type(tester, 'Name', 'Gifts');
      await type(tester, 'Amount', '80');
      await p.press('Save');

      expect(hand.sent('POST $changes'), [
        {
          'kind': 'ADD',
          'targetType': 'ENVELOPE',
          'payload': {'name': 'Gifts', 'month': '2026-09', 'amount': '80'},
        },
      ]);
    });

    testWidgets('at 100 changes add, edit and remove are off, and the page says so', (
      tester,
    ) async {
      await openScenario(
        tester,
        month: true,
        prepare: (s) => s.transform = (path, body) {
          if (path == '/api/scenarios/$scenario' && body is Map<String, Object?>) {
            final first = (body['changes']! as List<Object?>).cast<Map<String, Object?>>();
            return {
              ...body,
              'changeCount': 100,
              'changes': [
                ...first,
                for (var i = 0; i < 98; i++)
                  {...first.last, 'id': 'chg-x$i', 'seq': 10 + i, 'targetId': 'x$i'},
              ],
            };
          }
          return null;
        },
      );

      final full = find.text('This scenario has 100 changes, the most it keeps.');
      await revealIn(tester, full.first);
      // Said under the month's items and under the Changes list, which offers no Add a change.
      expect(full, findsNWidgets(2));
      expect(find.text('Add a change', skipOffstage: false), findsNothing);
      expect(
        tester.widget<TextButton>(find.widgetWithText(TextButton, 'Add a bill')).onPressed,
        isNull,
      );
      expect(isEnabled(tester, 'Edit Rent'), isFalse);
      expect(isEnabled(tester, 'Undo change to Gym'), isTrue, reason: 'undo is always allowed');
    });

    testWidgets('offline, every write control is off and says why', (tester) async {
      final p = await openScenario(tester, month: true);
      await p.believeOffline();

      expect(find.text("You're offline — this needs a connection"), findsWidgets);
      expect(isEnabled(tester, 'Edit Salary'), isFalse);
      expect(isEnabled(tester, 'Undo change to Salary'), isFalse);
      expect(
        tester.widget<TextButton>(find.widgetWithText(TextButton, 'Add a bill')).onPressed,
        isNull,
      );
      expect(p.writes, isEmpty);
    });
  });

  group('the month, with a removed bill that pays a debt', () {
    testWidgets('says on that line, and only that line, that its debt goes too', (tester) async {
      final hand = Hand();
      await openScenario(tester, month: true, prepare: (s) => removeCarPayment(s, hand));

      expect(
        find.descendant(of: find.byType(LinesSection), matching: find.text('Car payment')),
        findsOneWidget,
      );
      expect(
        find.text("Its debt's minimum goes too, in this scenario only."),
        findsOneWidget,
        reason: 'one line says it',
      );
    });
  });

  group('a VIEWER', () {
    testWidgets('sees every change and figure and no control that writes', (tester) async {
      final p = await openScenario(tester, state: 'raise-added', who: 'viewer');

      expect(find.text('Salary', skipOffstage: false), findsWidgets);
      for (final control in ['Edit', 'Undo change', 'Apply to my budget…', 'Add a change']) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      final all = find.textContaining('Every figure for ');
      await revealIn(tester, all);
      await tapVisible(tester, all);
      for (final control in [
        'Add a bill',
        'Add income',
        'Add an envelope',
        'Edit',
        'Remove',
        'Undo',
      ]) {
        expect(find.text(control, skipOffstage: false), findsNothing, reason: control);
      }
      expect(find.byIcon(Icons.edit_outlined), findsNothing, reason: 'no rename');
      expect(find.byIcon(Icons.more_vert), findsNothing, reason: 'no duplicate or delete');
      expect(find.text('You can look, not change.'), findsOneWidget);
      expect(p.writes, isEmpty);
    });

    testWidgets("a change, if one is ever sent, is the API's translated 403", (tester) async {
      final p = await openScenario(tester, state: 'raise-added', who: 'viewer');

      final error = await p.forced(
        (c) => c
            .read(plannerWriterProvider)
            .addChange(
              scenario,
              kind: ChangeKind.remove,
              type: TargetType.bill,
              payload: const {},
              targetId: 'bill-rent',
            ),
      );

      expect(error?.status, 403);
      expect(readOnlyText(error!), 'Your role in this household is read-only.');
    });
  });

  group('the server refuses', () {
    testWidgets('a second change to one item is said in words', (tester) async {
      final p = await openScenario(tester, state: 'raise-added');

      final error = await p.forced(
        (c) => c
            .read(plannerWriterProvider)
            .addChange(
              scenario,
              kind: ChangeKind.edit,
              type: TargetType.income,
              payload: const {'amount': '3700.00'},
              targetId: 'inc-salary',
            ),
      );

      expect(error?.code, 'scenario-change-exists');
      expect(readOnlyText(error!), 'This item already has a change. Edit that one.');
    });

    testWidgets('a payload the live rules refuse is a 400 naming the payload', (tester) async {
      final p = await openScenario(tester, state: 'raise-added');

      final error = await p.forced(
        (c) => c
            .read(plannerWriterProvider)
            .addChange(
              scenario,
              kind: ChangeKind.edit,
              type: TargetType.bill,
              payload: const {'expectedAmount': '-1'},
              targetId: 'bill-rent',
            ),
      );

      expect(error?.status, 400);
      expect(error?.fields, ['payload']);
    });
  });

  group('apply', () {
    Finder applyButton() => find.widgetWithText(FilledButton, 'Apply');

    testWidgets("shows real then new, and writes the live version and the phone's date", (
      tester,
    ) async {
      final p = await openScenario(tester);

      await tapVisible(tester, find.text('Apply to my budget…').first);
      expect(find.text('Change Salary in your real budget.'), findsOneWidget);
      expect(find.text(r'$3,200.00  becomes  $3,600.00'), findsOneWidget);
      expect(find.text('Oct 1, 2026'), findsOneWidget);
      expect(p.writes, isEmpty, reason: 'nothing is written until Apply');
      await tapVisible(tester, applyButton());

      // The recorded body: the version the confirmation showed, and today.
      expect(p.writes, ['POST $changes/chg-1-edit/apply']);
      expect(p.server.state, 'raise-applied');
      expect(find.text(r'Applied. Salary is now $3,600.00 in your budget.'), findsOneWidget);
      expect(
        find.descendant(of: find.byType(ChangeList), matching: find.text('Salary')),
        findsNothing,
        reason: 'the change was consumed',
      );
    });

    testWidgets('a stale version re-reads the real item and asks again', (tester) async {
      var reads = 0;
      final p = await openScenario(
        tester,
        prepare: (s) => useRecordedIncome(s, version: () => ++reads == 1 ? 7 : 0),
      );

      await tapVisible(tester, find.text('Apply to my budget…').first);
      await tapVisible(tester, applyButton());

      expect(find.text('Your real budget changed. Check the new values.'), findsOneWidget);
      expect(p.server.state, 'bill-and-extra-added', reason: 'nothing was written');
      expect(reads, 2, reason: 'the real item was read again');

      await tapVisible(tester, applyButton());

      expect(
        p.server.served.where((s) => s == 'POST $changes/chg-1-edit/apply'),
        hasLength(2),
        reason: 'the refused one and the confirmed one',
      );
      expect(p.server.state, 'raise-applied');
    });

    testWidgets('an item gone from the real budget disables Apply', (tester) async {
      final p = await openScenario(
        tester,
        prepare: (s) => s.incomeSource = (_) => (status: 404, body: problem(404, 'not-found')),
      );

      await tapVisible(tester, find.text('Apply to my budget…').first);

      expect(find.text('This is gone from your real budget. Remove the change.'), findsOneWidget);
      expect(tester.widget<FilledButton>(applyButton()).onPressed, isNull);
      expect(p.writes, isEmpty);
    });

    testWidgets('a 422 says the same, and keeps the change', (tester) async {
      final hand = Hand();
      await openScenario(
        tester,
        prepare: (s) => hand
          ..answer(
            'POST $changes/chg-1-edit/apply',
            422,
            problem(422, 'scenario-change-not-applicable'),
          )
          ..attach(s),
      );

      await tapVisible(tester, find.text('Apply to my budget…').first);
      await tapVisible(tester, applyButton());

      expect(find.text('This is gone from your real budget. Remove the change.'), findsOneWidget);
      expect(tester.widget<FilledButton>(applyButton()).onPressed, isNull);
    });

    testWidgets('a 404 closes with a note that it was already applied', (tester) async {
      final hand = Hand();
      await openScenario(
        tester,
        prepare: (s) => hand
          ..answer('POST $changes/chg-1-edit/apply', 404, problem(404, 'not-found'))
          ..attach(s),
      );

      await tapVisible(tester, find.text('Apply to my budget…').first);
      await tapVisible(tester, applyButton());

      expect(find.text('That change was already applied or removed.'), findsOneWidget);
      expect(find.text('Apply to my budget?'), findsNothing, reason: 'the sheet closed');
    });

    testWidgets('removing a bill that pays a debt warns that the real budget keeps the debt', (
      tester,
    ) async {
      final hand = Hand();
      final p = await openScenario(tester, prepare: (s) => removeCarPayment(s, hand));

      await tapVisible(tester, find.text('Apply to my budget…').first);

      expect(
        find.text(
          "Your real budget still counts Car loan's minimum. Pay it off or archive it there.",
        ),
        findsOneWidget,
      );
      expect(p.writes, isEmpty, reason: 'nothing is written until Apply');
    });

    testWidgets('an ordinary change carries no such warning', (tester) async {
      await openScenario(tester);

      await tapVisible(tester, find.text('Apply to my budget…').first);

      expect(find.textContaining('minimum. Pay it off'), findsNothing);
    });

    testWidgets('an add carries no version and reads no real item', (tester) async {
      final hand = Hand();
      final p = await openScenario(
        tester,
        prepare: (s) => hand
          ..answer('POST $changes/chg-2-add/apply', 200, {
            'kind': 'ADD',
            'targetType': 'BILL',
            'targetId': 'gen-0001',
            'scenario': {
              'id': scenario,
              'name': 'Raise in October',
              'changeCount': 1,
              'needsLookCount': 0,
              'version': 4,
              'changes': <Object?>[],
            },
          })
          ..attach(s),
      );

      await tapVisible(tester, find.text('Apply to my budget…').last);
      expect(find.text('Add Gym to your real budget.'), findsOneWidget);
      await tapVisible(tester, applyButton());

      expect(hand.sent('POST $changes/chg-2-add/apply'), [
        {'today': '2026-08-20'},
      ]);
      expect(p.server.served.where((s) => s.startsWith('GET /api/bills/')), isEmpty);
      expect(find.text(r'Applied. Gym is now $45.00 in your budget.'), findsOneWidget);
    });

    testWidgets('offline, Apply is off and says why', (tester) async {
      final p = await openScenario(tester);
      await tapVisible(tester, find.text('Apply to my budget…').first);
      await p.believeOffline();

      expect(tester.widget<FilledButton>(applyButton()).onPressed, isNull);
      expect(find.text("You're offline — this needs a connection"), findsWidgets);
    });
  });
}
