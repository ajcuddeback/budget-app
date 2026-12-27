import 'package:budget_owl/core/json/json.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../features/recorded.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/planned_extras_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Planned extra payments and Pay extra (#68): a debt's *Planned extra payments* card, the add
/// sheet, the Pay extra form with its link, and the Budget page's own rows. The plan, the debts and
/// the budget are recorded from the real API; the planned-extras route is a hand-written shape
/// (`planned_extras_shape.dart`). **Read them.**
void main() => runGoldens(scenarios);

/// The Payments tab of the Visa, with the demo household's planned extras.
Future<TestPhone> extrasPhone(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  String state = 'plans',
}) async {
  final shape = PlannedExtrasShape(demoPlannedExtras());
  final server = FixtureServer.load('debt', state: state)
    ..plannedExtras = shape.answer
    ..intercept = (method, uri, body) => method == 'POST' && uri.path.endsWith('/preview')
        ? (status: 404, body: {'code': 'not-found'})
        : null;
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'More');
  await tapText(tester, 'Debt plan');
  await tapText(tester, 'Your debts, in order');
  await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
  return phone;
}

/// The Debt plan with the demo's planned extras.
Future<TestPhone> extrasPlanPhone(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  String state = 'plans',
}) async {
  final shape = PlannedExtrasShape(demoPlannedExtras());
  final server = FixtureServer.load('debt', state: state)
    ..plannedExtras = shape.answer
    // The plan's own rows: this month's part-paid Visa, a Let the plan decide in December, and
    // one no debt is left to take.
    ..transform = (path, body) {
      if (path != '/api/debt-plan' || body is! Map) return null;
      return {
        ...(body as JsonMap),
        'plannedExtras': [
          plannedExtraJson(
            id: 'pex-2',
            month: '2026-08',
            amount: '500.0000',
            paid: '200.0000',
            remaining: '300.0000',
          ),
          plannedExtraJson(
            id: 'pex-4',
            month: '2026-12',
            amount: '2000.0000',
            debtId: null,
            debtName: null,
            target: {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
          ),
          plannedExtraJson(
            id: 'pex-5',
            month: '2027-01',
            amount: '40.0000',
            debtId: null,
            debtName: null,
            target: {'debtId': null, 'name': null, 'reason': 'no-rung'},
            notNeeded: true,
          ),
        ],
      };
    };
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'More');
  await tapText(tester, 'Debt plan');
  return phone;
}

/// The Budget page with a Visa row and a *Let the plan decide* row under Debt payments (#124),
/// each with Edit and Delete. The breakdown is the recorded one with the rows added.
Future<TestPhone> budgetExtrasPhone(WidgetTester tester, Variant v, {String who = 'owner'}) async {
  final shape = PlannedExtrasShape(demoPlannedExtras());
  final server = FixtureServer.load('bills', state: who == 'owner' ? 'plans' : 'viewer')
    ..plannedExtras = shape.answer
    ..transform = (path, body) {
      if (path != '/api/periods/2026-08/summary' || body is! Map) return null;
      final breakdown = Map<String, Object?>.of((body as JsonMap)['breakdown']! as JsonMap);
      final debt = Map<String, Object?>.of(breakdown['debtPayments']! as JsonMap);
      debt['plannedExtras'] = [
        {
          'id': 'pex-2',
          'debtId': 'deb-0001',
          'debtName': 'Visa',
          'target': {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
          'amount': '500.0000',
          'counted': '500.0000',
        },
        {
          'id': 'pex-5',
          'debtId': null,
          'debtName': null,
          'target': {'debtId': 'deb-0001', 'name': 'Visa', 'reason': null},
          'amount': '40.0000',
          'counted': '40.0000',
        },
      ];
      breakdown['debtPayments'] = debt;
      return {...body, 'breakdown': breakdown};
    };
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'Budget');
  await tapText(tester, 'Debt payments');
  await scrollTo(tester, 'Planned extra: Visa');
  return phone;
}

/// The add sheet on the Budget with what the month can take (#128), typing [amount] when given.
Future<TestPhone> limitsPhone(WidgetTester tester, Variant v, {String? amount}) async {
  final debts = Recorded('debt').answer('plans', '/api/debts?includeArchived=false');
  final shape = PlannedExtrasShape(demoPlannedExtras())
    ..limits = (month, exclude) => [
      limitJson(
        null,
        '1500.0000',
        targetDebtId: 'deb-0001',
        targetName: 'Visa',
        figures: figuresJson('1800.0000', '20.0000', '320.0000'),
      ),
      limitJson('deb-0001', '1500.0000', figures: figuresJson('1800.0000', '20.0000', '320.0000')),
      limitJson('deb-0002', '800.0000'),
      limitJson('deb-0003', '300.0000'),
    ];
  final server = FixtureServer.load('bills', state: 'plans')
    ..plannedExtras = shape.answer
    ..intercept = (method, uri, body) =>
        method == 'GET' && uri.path == '/api/debts' ? (status: 200, body: debts) : null;
  final phone = TestPhone(server: server)..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'Budget');
  await tapText(tester, 'Debt payments');
  await tapText(tester, 'Add a planned extra debt payment');
  await settle(tester);
  if (amount != null) {
    await tester.enterText(find.byKey(const ValueKey('planned-extra-amount')), amount);
    await settle(tester);
  }
  return phone;
}

final List<Scenario> scenarios = [
  const Scenario('planned-extra-limit-hint', bothThemes, limitsPhone),

  Scenario(
    'planned-extra-over-balance',
    bothThemes,
    (tester, v) => limitsPhone(tester, v, amount: '1700'),
  ),

  const Scenario('planned-extras-budget', bothThemes, budgetExtrasPhone),

  Scenario(
    'planned-extras-budget-viewer',
    bothThemes,
    (tester, v) => budgetExtrasPhone(tester, v, who: 'viewer'),
  ),

  // The Debt plan's own Planned extras card: I've paid it on this month's row, Change, Delete,
  // the monthly extra's row and Plan one; and a viewer's, with none of them.
  Scenario('debt-plan-extras', [light, dark, rtl, large], (tester, v) async {
    final phone = await extrasPlanPhone(tester, v);
    await scrollTo(tester, 'Planned extras');
    return phone;
  }),

  Scenario('debt-plan-extras-viewer', bothThemes, (tester, v) async {
    final phone = await extrasPlanPhone(tester, v, who: 'viewer', state: 'viewer');
    await scrollTo(tester, 'Planned extras');
    return phone;
  }),

  Scenario('planned-extras-card', [light, dark, rtl, large], (tester, v) async {
    final phone = await extrasPhone(tester, v);
    await tapText(tester, 'Payments');
    await scrollTo(tester, 'Planned extra payments');
    return phone;
  }),

  Scenario('planned-extras-viewer', bothThemes, (tester, v) async {
    final phone = await extrasPhone(tester, v, who: 'viewer', state: 'viewer');
    await tapText(tester, 'Payments');
    await scrollTo(tester, 'Planned extra payments');
    return phone;
  }),

  Scenario('planned-extra-edit-pinned', bothThemes, (tester, v) async {
    final phone = await extrasPhone(tester, v);
    await tapText(tester, 'Payments');
    await scrollTo(tester, 'Planned extra payments');
    await tapVisible(tester, find.bySemanticsLabel('Edit the planned extra for August 2026'));
    return phone;
  }),

  Scenario('pay-extra', [light, dark, rtl, large], (tester, v) async {
    final phone = await extrasPhone(tester, v);
    await tapText(tester, 'Pay extra');
    await settlePreview(tester);
    return phone;
  }),
];
