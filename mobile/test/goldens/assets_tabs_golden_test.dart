import 'package:flutter_test/flutter_test.dart';

import '../support/asset_card_steps.dart';
import '../support/asset_values_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/metal_history_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// The Value history screen (#102), reached from a card's name on Things you own, rendered from
/// `assets.generated.json` with the hand-written value shapes. **Read them.** (The kind tabs it
/// once drew are gone, #180.)
void main() => runGoldens(scenarios);

Future<TestPhone> _phone(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  String state = 'plans',
  ValuesFake? values,
}) {
  final server = FixtureServer.load('assets', state: state)..metalHistory = metalHistoryShape();
  (values ?? ValuesFake(canWrite: who != 'viewer')).installOn(server);
  final phone = TestPhone(server: server)..signedIn(who);
  return pumpPhone(tester, v, phone);
}

Future<void> _openAssets(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
}

Future<TestPhone> _valuesScreen(
  WidgetTester tester,
  Variant v, {
  String tab = 'Property',
  String who = 'owner',
  String state = 'plans',
}) async {
  final phone = await _phone(tester, v, who: who, state: state);
  await _openAssets(tester);
  await openKind(tester, tab);
  return phone;
}

final List<Scenario> scenarios = [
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
