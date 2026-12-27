import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/metal_fold_steps.dart';
import '../support/metal_history_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Metals over time and Bought and sold (#80), rendered from `assets.generated.json` with the
/// hand-written history and entries shapes. **Read them.**
void main() => runGoldens(scenarios);

Future<TestPhone> metalsPhone(
  WidgetTester tester,
  Variant v, {
  HistoryAnswer Function(String range)? history,
  MetalEntriesFake? entries,
  String state = 'plans',
  String who = 'owner',
}) {
  final server = FixtureServer.load('assets', state: state)
    ..metalHistory = history ?? metalHistoryShape();
  (entries ?? MetalEntriesFake(canWrite: who != 'viewer')).installOn(server);
  final phone = TestPhone(server: server)..signedIn(who);
  return pumpPhone(tester, v, phone);
}

Future<void> _openAssets(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
}

Future<TestPhone> _historyPhone(
  WidgetTester tester,
  Variant v, {
  HistoryAnswer Function(String range)? history,
}) async {
  final phone = await metalsPhone(tester, v, history: history);
  await _openAssets(tester);
  await scrollTo(tester, 'Metals over time');
  return phone;
}

Future<TestPhone> _entriesPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) async {
  final phone = await metalsPhone(tester, v, state: state, who: who);
  await _openAssets(tester);
  await toggleMetal(tester, 'GOLD');
  await tapVisible(tester, find.bySemanticsLabel('Bought and sold, Gold sovereigns'));
  return phone;
}

final List<Scenario> scenarios = [
  // Two metals, each on its own fitted scale: gold rising, silver falling.
  const Scenario('metal-history', [light, dark, large], _historyPhone),

  Scenario('metal-history-1w', bothThemes, (tester, v) async {
    final phone = await _historyPhone(tester, v);
    await tapVisible(tester, find.widgetWithText(ChoiceChip, '1 week'));
    await scrollTo(tester, 'Metals over time');
    return phone;
  }),

  Scenario('metal-history-live-off', bothThemes, (tester, v) async {
    final phone = await _historyPhone(tester, v, history: metalHistoryShape(livePrices: false));
    await scrollTo(tester, 'Metal');
    return phone;
  }),

  Scenario('metal-history-empty', bothThemes, (tester, v) {
    return _historyPhone(tester, v, history: metalHistoryShape(empty: true));
  }),

  Scenario('metal-history-error', bothThemes, (tester, v) {
    return _historyPhone(
      tester,
      v,
      history: (range) => (status: 500, body: {'code': 'internal-error'}),
    );
  }),

  const Scenario('metal-entries', [light, dark, large], _entriesPhone),

  Scenario('metal-entries-viewer', bothThemes, (tester, v) {
    return _entriesPhone(tester, v, state: 'viewer', who: 'viewer');
  }),

  Scenario('metal-entries-refused', bothThemes, (tester, v) async {
    final entries = MetalEntriesFake()
      ..refuseNext = (
        status: 400,
        body: {
          'code': 'metal-quantity-negative',
          'params': {'field': 'quantity', 'date': '2026-07-01'},
        },
      );
    final server = FixtureServer.load('assets', state: 'plans')..metalHistory = metalHistoryShape();
    entries.installOn(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openAssets(tester);
    await toggleMetal(tester, 'GOLD');
    await tapVisible(tester, find.bySemanticsLabel('Bought and sold, Gold sovereigns'));
    await tapVisible(tester, find.text('Sold'));
    await tester.enterText(find.byType(TextFormField), '500');
    await tapVisible(tester, find.text('Add entry'));
    return phone;
  }),
];
