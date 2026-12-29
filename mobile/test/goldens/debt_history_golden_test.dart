import 'package:flutter/foundation.dart' show ValueKey;
import 'package:flutter_test/flutter_test.dart';

import '../support/debt_history_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// *Balance to zero* with its Actual line, the Today marker and *Paid each month*, and a debt's
/// *Kept balances* with the *Add an old statement* sheet (#73). The history routes are hand-written
/// shapes (`debt_history_shape.dart`), the rest is recorded from the real API. **Read them.**
void main() => runGoldens(scenarios);

/// The plan opened with the history routes answering.
Future<TestPhone> historyPhone(
  WidgetTester tester,
  Variant v, {
  HistoryAnswer Function(String range)? history,
  String state = 'plans',
  String who = 'owner',
}) async {
  final server = FixtureServer.load('debt', state: state)
    ..planHistory = history ?? planHistoryShape();
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'More');
  await tapText(tester, 'Debt plan');
  return phone;
}

/// The Payments tab of the Visa, with its kept balances.
Future<TestPhone> keptPhone(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  String state = 'plans',
  List<Map<String, Object?>>? kept,
}) async {
  final server = FixtureServer.load('debt', state: state)
    ..keptBalances = ((_) => pageOf(kept ?? demoKept()));
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'More');
  await tapText(tester, 'Debt plan');
  await tapText(tester, 'Your debts, in order');
  await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
  await tapText(tester, 'Payments');
  return phone;
}

final List<Scenario> scenarios = [
  Scenario('debt-plan-history-chart', [light, dark, rtl, large, tablet], (tester, v) async {
    final phone = await historyPhone(tester, v);
    await scrollTo(tester, 'Balance to zero');
    return phone;
  }),

  Scenario('debt-plan-history-paid', bothThemes, (tester, v) async {
    final phone = await historyPhone(tester, v);
    await tapText(tester, 'More about this plan');
    await scrollTo(tester, 'Paid each month');
    return phone;
  }),

  Scenario('debt-detail-kept', [light, dark, tablet], (tester, v) async {
    final phone = await keptPhone(tester, v);
    await scrollTo(tester, 'Kept balances');
    return phone;
  }),

  Scenario('debt-detail-kept-viewer', bothThemes, (tester, v) async {
    final phone = await keptPhone(tester, v, who: 'viewer', state: 'viewer');
    await scrollTo(tester, 'Kept balances');
    return phone;
  }),

  Scenario('debt-old-statement', bothThemes, (tester, v) async {
    final phone = await keptPhone(tester, v);
    await scrollTo(tester, 'Kept balances');
    await tapText(tester, 'Add an old statement');
    return phone;
  }),
];
