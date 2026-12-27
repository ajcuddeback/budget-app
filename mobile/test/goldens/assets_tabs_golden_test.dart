import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/asset_values_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/metal_history_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// The Assets tabs (#101) and the Value history screen (#102), rendered from `assets.generated.json`
/// with the hand-written value shapes. **Read them.**
void main() => runGoldens(scenarios);

Future<TestPhone> _phone(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  String state = 'plans',
  ValuesFake? values,
  Set<String>? only,
}) {
  final server = FixtureServer.load('assets', state: state)..metalHistory = metalHistoryShape();
  (values ?? ValuesFake(canWrite: who != 'viewer')).installOn(server, only: only);
  final phone = TestPhone(server: server)..signedIn(who);
  return pumpPhone(tester, v, phone);
}

Future<void> _openAssets(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
}

Future<TestPhone> _tabs(WidgetTester tester, Variant v) async {
  final phone = await _phone(tester, v);
  await _openAssets(tester);
  return phone;
}

Future<void> _chooseTab(WidgetTester tester, String label) =>
    tapVisible(tester, find.widgetWithText(Tab, label));

Future<TestPhone> _valuesScreen(
  WidgetTester tester,
  Variant v, {
  String tab = 'Property',
  String who = 'owner',
  String state = 'plans',
}) async {
  final phone = await _phone(tester, v, who: who, state: state);
  await _openAssets(tester);
  await _chooseTab(tester, tab);
  await tapVisible(tester, find.widgetWithText(TextButton, 'Value history').first);
  return phone;
}

final List<Scenario> scenarios = [
  // Metals first: the total, Metals over time, then the folded metals.
  const Scenario('assets-tabs', everyWay, _tabs),

  // A kind with a chart: Value over time, one step line for each home.
  Scenario('assets-tab-property', bothThemes, (tester, v) async {
    final phone = await _tabs(tester, v);
    await _chooseTab(tester, 'Property');
    return phone;
  }),

  Scenario('assets-tab-property-assets', [light], (tester, v) async {
    final phone = await _tabs(tester, v);
    await _chooseTab(tester, 'Property');
    await scrollTo(tester, 'Holiday cabin');
    return phone;
  }),

  Scenario('assets-tab-property-text-2x', [large], (tester, v) async {
    final phone = await _tabs(tester, v);
    await _chooseTab(tester, 'Property');
    return phone;
  }),

  // Only one kind held: no tabs at all.
  Scenario('assets-tabs-one-kind', [light], (tester, v) async {
    final phone = await _phone(tester, v, only: {'VEHICLE'});
    await _openAssets(tester);
    return phone;
  }),

  Scenario('assets-tab-property-viewer', [light], (tester, v) async {
    final phone = await _phone(tester, v, who: 'viewer', state: 'viewer');
    await _openAssets(tester);
    await _chooseTab(tester, 'Property');
    return phone;
  }),

  const Scenario('asset-values', [light, dark, rtl, large], _valuesScreen),

  Scenario('asset-values-list', [light], (tester, v) async {
    final phone = await _valuesScreen(tester, v);
    await scrollTo(tester, 'Values');
    return phone;
  }),

  // The only value of an asset: Delete is off, and the page says why.
  Scenario('asset-values-last', bothThemes, (tester, v) async {
    final phone = await _valuesScreen(tester, v, tab: 'Other');
    await scrollTo(
      tester,
      'An asset keeps at least one value. Delete the asset to remove them all.',
    );
    return phone;
  }),

  Scenario('asset-values-viewer', [light], (tester, v) async {
    final phone = await _valuesScreen(tester, v, who: 'viewer', state: 'viewer');
    await scrollTo(tester, 'Values');
    return phone;
  }),
];
