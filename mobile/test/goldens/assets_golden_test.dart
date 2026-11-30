import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Assets, net worth, Home's net-worth card and the car loan's equity line, rendered from
/// `assets.generated.json` (MobilePlansFixtureIT): every figure is the server's. **Read them.**
void main() => runGoldens(scenarios);

Future<void> _openAssets(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Assets');
}

Future<void> _openNetWorth(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Net worth');
}

Future<TestPhone> assetsPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) => plansPhone(tester, v, file: 'assets', open: _openAssets, state: state, who: who);

Future<TestPhone> netWorthPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) => plansPhone(tester, v, file: 'assets', open: _openNetWorth, state: state, who: who);

final List<Scenario> scenarios = [
  const Scenario('assets', everyWay, assetsPhone),

  Scenario('assets-metals', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await scrollTo(tester, 'Precious metals');
    return phone;
  }),

  Scenario('assets-empty', bothThemes, (tester, v) => assetsPhone(tester, v, state: 'empty')),

  Scenario('assets-viewer', bothThemes, (tester, v) {
    return assetsPhone(tester, v, state: 'viewer', who: 'viewer');
  }),

  Scenario('assets-offline-stale', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),

  Scenario('assets-error', bothThemes, (tester, v) {
    return errorPhone(
      tester,
      v,
      file: 'assets',
      beforeOpen: (tester) => tapText(tester, 'More'),
      open: (tester) => tapText(tester, 'Assets'),
    );
  }),

  Scenario('asset-add', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await tapText(tester, 'Add an asset');
    return phone;
  }),

  Scenario('asset-edit-live', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await scrollTo(tester, 'Precious metals');
    await tapVisible(tester, find.bySemanticsLabel('Edit Gold sovereigns'));
    return phone;
  }),

  Scenario('asset-delete', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await scrollTo(tester, 'Other assets');
    await tapVisible(tester, find.bySemanticsLabel('Delete 1968 Gibson guitar'));
    return phone;
  }),

  Scenario('assets-updated', bothThemes, (tester, v) {
    return assetsPhone(tester, v, state: 'value-updated');
  }),

  const Scenario('net-worth', everyWay, netWorthPhone),

  Scenario('net-worth-trend', bothThemes, (tester, v) async {
    final phone = await netWorthPhone(tester, v);
    await scrollTo(tester, 'What your assets were worth');
    return phone;
  }),

  Scenario('net-worth-empty', bothThemes, (tester, v) => netWorthPhone(tester, v, state: 'empty')),

  Scenario('home-net-worth', bothThemes, (tester, v) async {
    final phone = await signedInPhone(tester, v, file: 'assets', state: 'plans');
    await scrollTo(tester, 'Net worth');
    return phone;
  }),

  Scenario('debt-detail-equity', bothThemes, (tester, v) async {
    final phone = await plansPhone(
      tester,
      v,
      file: 'assets',
      open: (tester) async {
        await tapText(tester, 'More');
        await tapText(tester, 'Debt plan');
      },
    );
    await tapVisible(tester, find.bySemanticsLabel('Open Car loan'));
    // The balance card's heading: the terms card above has a tile of the same name.
    await revealIn(tester, find.text('Balance now').last);
    await tester.drag(find.byType(Scrollable).last, const Offset(0, 120));
    await settle(tester);
    return phone;
  }),
];
