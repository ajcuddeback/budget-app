import 'package:budget_owl/features/planner/domain/planner.dart';
import 'package:budget_owl/features/planner/domain/requests.dart';
import 'package:budget_owl/features/planner/presentation/comparison_lines.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import '../plans_harness.dart';
import 'planner_hand.dart';

/// A scenario's goal changes (#136), against `planner.generated.json`: Japan lowered from October
/// and Roof paused from November, with the figures the application computed. The state is
/// `goal-changes-added`; applying Japan's change reaches `goal-applied`.
void main() {
  const scenario = 'scn-save-a-little-less';
  const changes = '/api/scenarios/$scenario/changes';

  Future<Plans> open(WidgetTester tester, {String who = 'owner', bool month = true}) async {
    final p = await openPlanner(tester, state: 'goal-changes-added', who: who);
    await p.tap('Save a little less');
    if (month) await openAll(tester);
    return p;
  }

  Future<void> pick(WidgetTester tester, String label) async {
    await tapVisible(tester, find.byType(DropdownButtonFormField<YearMonth>));
    await tapVisible(tester, find.text(label).last);
  }

  group('the month', () {
    testWidgets('lists each goal with its real and scenario amount, marking only changed ones', (
      tester,
    ) async {
      await open(tester);
      await pick(tester, 'October 2026');
      await revealIn(tester, find.text('Goals'));

      expect(find.text('Goals'), findsWidgets);
      expect(find.text('A plan only. No money moves into or out of a goal.'), findsOneWidget);
      expect(find.text('Japan'), findsWidgets);
      expect(find.text('Roof'), findsWidgets);
      // Japan is $110 real and $60 in the scenario from October: the server's figures.
      expect(find.text(r'$110.00'), findsWidgets);
      expect(find.text(r'$60.00'), findsWidgets);
      expect(find.text('Changed'), findsWidgets);
    });

    testWidgets('says a goal is paused from the month it is paused, and not before', (
      tester,
    ) async {
      await open(tester);
      await pick(tester, 'October 2026');
      await revealIn(tester, find.text('Goals'));
      expect(find.text('Paused from November 2026.'), findsNothing);
      // The pause is a later month than the one shown, so the line says when it starts.
      expect(find.text('Pauses from November 2026.'), findsOneWidget);

      await pick(tester, 'November 2026');
      await revealIn(tester, find.text('Goals'));

      expect(find.text('Paused from November 2026.'), findsOneWidget);
      expect(find.text('Pauses from November 2026.'), findsNothing);
    });

    testWidgets('offers Edit and Undo on a goal and no Remove', (tester) async {
      await open(tester);
      await revealIn(tester, find.text('Goals'));

      Finder inLines(Finder f) => find.descendant(of: find.byType(LinesSection), matching: f);
      expect(inLines(named('Edit Japan')), findsOneWidget);
      expect(inLines(named('Undo change to Japan')), findsOneWidget);
      expect(named('Remove Japan from this scenario'), findsNothing);
    });

    testWidgets('a viewer reads the goal lines and is offered nothing that writes', (tester) async {
      final p = await open(tester, who: 'viewer');
      await revealIn(tester, find.text('Goals'));

      expect(find.text('Japan'), findsWidgets);
      expect(named('Edit Japan'), findsNothing);
      expect(p.writes, isEmpty);
    });
  });

  group('the changes', () {
    testWidgets('say each goal change in words, with its month', (tester) async {
      await open(tester, month: false);

      // Each change's item, its kind, and one line from its fields with its month.
      await revealIn(tester, find.text('Changes'));
      expect(find.textContaining('from October 2026'), findsOneWidget);
      expect(find.textContaining(r'$60.00 from October 2026'), findsOneWidget);
      expect(find.text('Nothing set aside from November 2026'), findsOneWidget);
      expect(find.text('Changed'), findsNWidgets(2));
    });
  });

  group('the change sheet', () {
    testWidgets('sends the month and the amount as strings, replacing the change it has', (
      tester,
    ) async {
      final hand = Hand();
      final p = await openPlanner(
        tester,
        state: 'goal-changes-added',
        prepare: (s) => hand
          ..answer(
            'PATCH $changes/chg-1-edit-2',
            200,
            changeBody('chg-1-edit-2', 'EDIT', 'GOAL', 'goal-japan', 'Japan', {
              'fromPeriod': '2026-10',
              'monthlyAmount': '0',
            }),
          )
          ..attach(s),
      );
      await p.tap('Save a little less');
      await openAll(tester);
      await revealIn(tester, find.text('Goals'));

      await tapVisible(tester, named('Edit Japan').first);
      expect(find.text("Change Japan's monthly amount"), findsOneWidget);
      expect(find.text('Enter 0 to pause the goal from that month.'), findsOneWidget);
      final amount = find.widgetWithText(TextFormField, 'Monthly amount');
      await revealIn(tester, amount);
      await tester.enterText(amount, '0');
      await tester.pump();
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(hand.sent('PATCH $changes/chg-1-edit-2'), [
        {
          'payload': {'fromPeriod': '2026-10', 'monthlyAmount': '0'},
        },
      ]);
    });

    testWidgets('says "Change something first" when nothing differs from the real plan', (
      tester,
    ) async {
      final p = await open(tester);
      await revealIn(tester, find.text('Goals'));

      await tapVisible(tester, named('Edit Roof').first);
      final amount = find.widgetWithText(TextFormField, 'Monthly amount');
      await revealIn(tester, amount);
      // Roof's real plan has $75 in force in the month its change starts from? No: it is paused
      // from November, so the real amount in force then is $75 and the same is no change.
      await tester.enterText(amount, '75.00');
      await tester.pump();
      await tapVisible(tester, find.widgetWithText(FilledButton, 'Save'));

      expect(find.text('Change something first.'), findsOneWidget);
      expect(p.writes, isEmpty);
    });
  });

  group('apply', () {
    Finder applyButton() => find.widgetWithText(FilledButton, 'Apply');

    testWidgets('shows the plan in force then the new amount, and writes the goal version', (
      tester,
    ) async {
      final p = await open(tester, month: false);

      await tapVisible(tester, find.text('Apply to my budget…').first);
      expect(
        find.textContaining("Change Japan's monthly amount from October 2026"),
        findsOneWidget,
      );
      expect(find.text(r'$110.00  becomes  $60.00'), findsOneWidget);
      expect(p.writes, isEmpty, reason: 'nothing is written until Apply');
      await tapVisible(tester, applyButton());

      expect(p.writes, ['POST $changes/chg-1-edit-2/apply']);
      expect(p.server.state, 'goal-applied');
      expect(
        find.textContaining(r'Applied. Japan is now $60.00 a month from October 2026.'),
        findsOneWidget,
      );
    });

    testWidgets('a pause is worded as one', (tester) async {
      final hand = Hand();
      await openPlanner(
        tester,
        state: 'goal-changes-added',
        prepare: (s) => hand
          ..answer('POST $changes/chg-2-edit/apply', 200, {
            'kind': 'EDIT',
            'targetType': 'GOAL',
            'targetId': 'goal-roof',
            'scenario': {
              'id': scenario,
              'name': 'Save a little less',
              'createdBy': null,
              'changeCount': 1,
              'needsLookCount': 0,
              'createdAt': '2026-08-20T12:00:00Z',
              'updatedAt': '2026-08-20T12:00:00Z',
              'version': 3,
              'changes': <Object?>[],
            },
          })
          ..attach(s),
      ).then((p) async {
        await p.tap('Save a little less');
        await tapVisible(tester, find.text('Apply to my budget…').last);
        expect(find.textContaining('Pause Roof from November 2026'), findsOneWidget);
        await tapVisible(tester, applyButton());
        expect(find.text('Applied. Roof is paused from November 2026.'), findsOneWidget);
      });
    });

    testWidgets('a past month is the live refusal, shown, and the change can be applied again', (
      tester,
    ) async {
      final hand = Hand();
      await openPlanner(
        tester,
        state: 'goal-changes-added',
        prepare: (s) => hand
          ..answer(
            'POST $changes/chg-1-edit-2/apply',
            422,
            problem(422, 'goal-plan-period-past', {'field': 'fromPeriod'}),
          )
          ..attach(s),
      ).then((p) async {
        await p.tap('Save a little less');
        await tapVisible(tester, find.text('Apply to my budget…').first);
        await tapVisible(tester, applyButton());

        expect(find.text('This is gone from your real budget. Remove the change.'), findsNothing);
        expect(tester.widget<FilledButton>(applyButton()).onPressed, isNotNull);
      });
    });
  });

  group('requests and the wire', () {
    test('a goal change is the month and the amount, both strings', () {
      const real = RealItem(name: 'Japan', amount: '110.0000', version: 3, period: '2026-10');

      Map<String, Object?>? build(String amount, String month) => buildPayload(
        type: TargetType.goal,
        kind: ChangeKind.edit,
        form: ChangeForm(amount: amount, month: month),
        real: real,
        month: '2026-09',
      );

      expect(build('200.50', '2026-10'), {'fromPeriod': '2026-10', 'monthlyAmount': '200.50'});
      expect(build('0', '2026-10'), {'fromPeriod': '2026-10', 'monthlyAmount': '0'});
      expect(build('110', '2026-10'), isNull);
      expect(build('110', '2026-11'), isNotNull, reason: 'a different month dates a step');
    });

    test('the plan step in force is the latest at or before the month, and zero before', () {
      const steps = [
        (fromPeriod: '2027-06', monthlyAmount: '300.0000'),
        (fromPeriod: '2026-12', monthlyAmount: '110.0000'),
      ];

      expect(stepInForce(steps, '2026-11'), '0');
      expect(stepInForce(steps, '2027-05'), '110.0000');
      expect(stepInForce(steps, '2027-06'), '300.0000');
    });

    test("a newer server's kind of target is left out of a list, not a failure", () {
      final scenario = Scenario.fromJson({
        'id': 's',
        'name': 'n',
        'changeCount': 2,
        'needsLookCount': 0,
        'version': 0,
        'changes': [
          {
            'id': 'c1',
            'seq': 1,
            'kind': 'EDIT',
            'targetType': 'GOAL',
            'targetId': 'g',
            'targetName': 'Japan',
            'status': 'APPLIES',
            'payload': {'fromPeriod': '2026-10', 'monthlyAmount': '0'},
          },
          {
            'id': 'c2',
            'seq': 2,
            'kind': 'EDIT',
            'targetType': 'SOMETHING_NEW',
            'targetId': 'x',
            'targetName': 'x',
            'status': 'APPLIES',
            'payload': <String, Object?>{},
          },
        ],
      });

      expect(scenario.changes.map((c) => c.id), ['c1']);
      expect(pausesGoal(scenario.changes.single), isTrue);
    });
  });
}
