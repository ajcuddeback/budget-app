import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../features/planner/planner_hand.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// The Planner, rendered from `planner.generated.json` (MobilePlannerFixtureIT): the list, a
/// scenario's changes, the month's comparison and its lines, the change sheet and the apply
/// confirmation, in light and dark, with the main screens mirrored and at double text size.
/// **Read them.**
void main() => runGoldens(scenarios);

const String _scenario = 'scn-raise-in-october';

/// The phone, signed in, on Planner. [prepare] may rewrite what the server answers.
Future<TestPhone> plannerPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'bill-and-extra-added',
  String who = 'owner',
  void Function(FixtureServer server)? prepare,
}) async {
  final server = FixtureServer.load('planner', state: state);
  useRecordedIncome(server);
  answerMembers(server);
  prepare?.call(server);
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'More');
  await tapText(tester, 'What if…');
  return phone;
}

Future<TestPhone> scenarioPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'bill-and-extra-added',
  String who = 'owner',
  bool month = false,
  bool changes = false,
  String name = 'Raise in October',
  void Function(FixtureServer server)? prepare,
}) async {
  final phone = await plannerPhone(tester, v, state: state, who: who, prepare: prepare);
  await tapText(tester, name);
  // The Changes card sits under the month and the next 12 months.
  if (changes) await scrollTo(tester, 'Changes');
  if (month) {
    // Every figure for {month}: the month's full figures and every item.
    await openAll(tester);
    await settle(tester);
  }
  return phone;
}

Future<void> pickMonth(WidgetTester tester, String label) async {
  await tapVisible(tester, find.byType(DropdownButtonFormField<YearMonth>));
  await tapVisible(tester, find.text(label).last);
}

/// One scenario change's status, as a server a release ahead (or a plan that moved) answers it.
void statuses(FixtureServer s, List<String> statuses) {
  s.transform = (path, body) {
    if (path == '/api/scenarios/$_scenario' && body is Map<String, Object?>) {
      final changes = (body['changes']! as List<Object?>).cast<Map<String, Object?>>();
      return {
        ...body,
        'changes': [
          for (var i = 0; i < changes.length; i++) {...changes[i], 'status': statuses[i]},
        ],
      };
    }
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
  };
}

final List<Scenario> scenarios = [
  const Scenario('planner', everyWay, plannerPhone),

  Scenario('planner-needs-look', bothThemes, (tester, v) {
    return plannerPhone(tester, v, prepare: (s) => statuses(s, ['APPLIES', 'APPLIES']));
  }),

  Scenario('planner-empty', bothThemes, (tester, v) => plannerPhone(tester, v, state: 'empty')),

  Scenario('planner-viewer', bothThemes, (tester, v) {
    return plannerPhone(tester, v, state: 'raise-added', who: 'viewer');
  }),

  Scenario('planner-offline-stale', bothThemes, (tester, v) async {
    final phone = await plannerPhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),

  Scenario('planner-error', bothThemes, (tester, v) async {
    final server = FixtureServer.load('planner', state: 'bill-and-extra-added');
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'More');
    server.offline = true;
    await tapText(tester, 'What if…');
    return phone;
  }),

  const Scenario('scenario-changes', everyWay, scenarioPhone),

  Scenario('scenario-changes-needs-look', bothThemes, (tester, v) {
    return scenarioPhone(
      tester,
      v,
      changes: true,
      prepare: (s) => statuses(s, ['TARGET_CHANGED', 'TARGET_GONE']),
    );
  }),

  Scenario('scenario-changes-empty', bothThemes, (tester, v) {
    return scenarioPhone(tester, v, state: 'scenario-made', changes: true);
  }),

  Scenario('scenario-changes-viewer', bothThemes, (tester, v) {
    return scenarioPhone(tester, v, state: 'raise-added', who: 'viewer', changes: true);
  }),

  Scenario(
    'scenario-changes-list',
    everyWay,
    (tester, v) => scenarioPhone(tester, v, changes: true),
  ),

  Scenario('scenario-month', everyWay, (tester, v) => scenarioPhone(tester, v, month: true)),

  Scenario('scenario-month-october', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await pickMonth(tester, 'October 2026');
    return phone;
  }),

  Scenario('scenario-month-parts', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await pickMonth(tester, 'October 2026');
    await tapVisible(tester, find.text('Show what makes up Committed'));
    return phone;
  }),

  Scenario('scenario-month-debt-removed', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(
      tester,
      v,
      month: true,
      prepare: (s) => removeCarPayment(s, Hand()),
    );
    await scrollTo(tester, 'Car payment');
    return phone;
  }),

  Scenario('scenario-month-lines', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await pickMonth(tester, 'October 2026');
    await scrollTo(tester, 'Bills');
    return phone;
  }),

  Scenario('scenario-month-note', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(
      tester,
      v,
      month: true,
      prepare: (s) => s.transform = (path, body) {
        if (path.endsWith('/comparison') && body is Map<String, Object?>) {
          return {
            ...body,
            'note': {'code': 'paid-off-debts-left-out', 'message': ''},
          };
        }
        return null;
      },
    );
    await scrollTo(
      tester,
      'A debt your plan pays off before this month is left out, with its bill.',
    );
    return phone;
  }),

  Scenario('scenario-run', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(
      tester,
      v,
      // The recorded household has no debt; a run that clears one says both months.
      prepare: (s) => s.transform = (path, body) {
        if (path.endsWith('/months') && body is Map<String, Object?>) {
          return {...body, 'realDebtFree': '2028-03', 'scenarioDebtFree': '2027-11'};
        }
        return null;
      },
    );
    await scrollTo(tester, 'Next 12 months');
    return phone;
  }),

  Scenario('scenario-run-months', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v);
    await scrollTo(tester, 'Show as a table');
    await tapVisible(tester, find.text('Show as a table'));
    await settle(tester);
    await scrollTo(tester, 'January 2027');
    return phone;
  }),

  Scenario('scenario-month-viewer', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, state: 'raise-added', who: 'viewer', month: true);
    await scrollTo(tester, 'Income');
    return phone;
  }),

  Scenario('scenario-month-limited', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v);
    final hand = Hand()
      ..on(
        'GET /api/scenarios/$_scenario/comparison',
        (_, _) => (status: 429, body: problem(429, 'rate-limited', {'retryAfterSeconds': 45})),
      )
      ..attach(phone.server as FixtureServer);
    await tester.fling(find.byType(ListView).hitTestable().first, const Offset(0, 400), 1000);
    await settle(tester);
    expect(hand.sent('GET /api/scenarios/$_scenario/comparison'), isNotEmpty);
    return phone;
  }),

  Scenario('scenario-month-offline', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await goStale(tester, phone);
    return phone;
  }),

  Scenario('change-sheet', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await tapVisible(tester, named('Edit Salary').first);
    return phone;
  }),

  Scenario('change-sheet-large', const [large], (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await tapVisible(tester, named('Edit Salary').first);
    return phone;
  }),

  Scenario('change-sheet-add-bill', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await tapVisible(tester, find.text('Add a bill'));
    return phone;
  }),

  // A real bill changed from a date, and ending (#85): "Amount applies from" and "Ends on".
  Scenario('change-sheet-edit-bill-dated', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, month: true);
    await tapVisible(tester, named('Edit Rent').first);
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '1550');
    await settle(tester);
    await tester.drag(find.byType(Scrollable).last, const Offset(0, -400));
    await settle(tester);
    return phone;
  }),

  Scenario('change-sheet-retire', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, state: 'scenario-made', month: true);
    await tapVisible(tester, named('Remove Salary from this scenario').first);
    return phone;
  }),

  Scenario('apply-confirm', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v);
    await tapVisible(tester, find.text('Apply to my budget…').first);
    return phone;
  }),

  // Goals (#136): Japan lowered from October, Roof paused from November.
  Scenario('scenario-changes-goals', bothThemes, (tester, v) {
    return scenarioPhone(
      tester,
      v,
      state: 'goal-changes-added',
      name: 'Save a little less',
      changes: true,
    );
  }),

  Scenario('scenario-month-goals', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(
      tester,
      v,
      state: 'goal-changes-added',
      name: 'Save a little less',
      month: true,
    );
    await pickMonth(tester, 'November 2026');
    await scrollTo(tester, 'Paused from November 2026.');
    return phone;
  }),

  Scenario('change-sheet-goal', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(
      tester,
      v,
      state: 'goal-changes-added',
      name: 'Save a little less',
      month: true,
    );
    await tapVisible(tester, named('Edit Japan').first);
    return phone;
  }),

  Scenario('apply-confirm-goal', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(
      tester,
      v,
      state: 'goal-changes-added',
      name: 'Save a little less',
    );
    await tapVisible(tester, find.text('Apply to my budget…').first);
    return phone;
  }),

  Scenario('apply-confirm-debt-removed', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v, prepare: (s) => removeCarPayment(s, Hand()));
    await tapVisible(tester, find.text('Apply to my budget…').first);
    return phone;
  }),

  Scenario('apply-confirm-add', bothThemes, (tester, v) async {
    final phone = await scenarioPhone(tester, v);
    await tapVisible(tester, find.text('Apply to my budget…').last);
    return phone;
  }),

  Scenario('apply-confirm-large', const [large], (tester, v) async {
    final phone = await scenarioPhone(tester, v);
    await tapVisible(tester, find.text('Apply to my budget…').first);
    return phone;
  }),

  Scenario('apply-stale', bothThemes, (tester, v) async {
    // The real item moved: the version the confirmation showed is refused, the fixture's own 409.
    var reads = 0;
    final phone = await scenarioPhone(
      tester,
      v,
      prepare: (s) => useRecordedIncome(s, version: () => ++reads == 1 ? 7 : 0),
    );
    await tapVisible(tester, find.text('Apply to my budget…').first);
    await tapVisible(tester, find.text('Apply').last);
    return phone;
  }),
];
