import 'package:flutter_test/flutter_test.dart';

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
  await tapText(tester, 'Your debts');
  await tapVisible(tester, below(tester, find.text('Open'), 'RUNG 1'));
  return phone;
}

final List<Scenario> scenarios = [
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
