import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/follow_card_shape.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Follow the linked card and Remove from plan / Put back (0.10.1, ADR-0092), over the debt
/// recording with the hand-written card and answers of `follow_card_shape.dart`. **Read them.**
void main() => runGoldens(scenarios);

Future<TestPhone> _plan(WidgetTester tester, Variant v, {bool archived = false}) async {
  final server = FixtureServer.load('debt', state: 'plans');
  handKeptVisaAndItsCard(server, archived: archived);
  final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
  await tapText(tester, 'More');
  await tapText(tester, 'Debt plan');
  return phone;
}

Future<TestPhone> _visa(WidgetTester tester, Variant v) async {
  final phone = await _plan(tester, v);
  await tapText(tester, 'Your debts, in order');
  await tapVisible(tester, find.byKey(const ValueKey('rung-open-1')));
  return phone;
}

final List<Scenario> scenarios = [
  // The Visa's page offers the card that looks like it, with More beside Edit terms.
  const Scenario('follow-card-offer', everyWay, _visa),

  // One confirm step: both balances, and what happens to the hand-kept debt.
  Scenario('follow-card-sheet', everyWay, (tester, v) async {
    final phone = await _visa(tester, v);
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Follow the linked card'));
    return phone;
  }),

  // A row's More, then the plain confirm.
  Scenario('debt-remove-confirm', bothThemes, (tester, v) async {
    final phone = await _plan(tester, v);
    await tapVisible(tester, find.byKey(const ValueKey('rung-more-deb-0002')));
    await tapText(tester, 'Remove from plan');
    return phone;
  }),

  // Show 1 archived, opened, with Put back.
  Scenario('debt-archived-list', everyWay, (tester, v) async {
    final phone = await _plan(tester, v, archived: true);
    await tapText(tester, 'Show 1 archived');
    await scrollTo(tester, 'Hide archived');
    return phone;
  }),
];
