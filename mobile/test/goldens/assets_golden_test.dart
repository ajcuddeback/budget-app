import 'package:budget_owl/core/routing/router.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/asset_values_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/home_index_shape.dart';
import '../support/many_metals.dart';
import '../support/metal_history_shape.dart';
import '../support/net_worth_history_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Assets, net worth, Home's net-worth card and the car loan's equity line, rendered from
/// `assets.generated.json` (MobilePlansFixtureIT): every figure is the server's. **Read them.**
void main() => runGoldens(scenarios);

Future<void> _openAssets(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
}

/// By its route: Net worth is not listed under More (0.8.0); Home's card and the place's tabs lead
/// to it.
Future<void> _openNetWorth(WidgetTester tester) async {
  ProviderScope.containerOf(tester.element(find.byType(MaterialApp)))
      .read(routerProvider)
      .go('/more/net-worth');
  await settle(tester);
}

Future<TestPhone> assetsPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) => plansPhone(tester, v, file: 'assets', open: _openAssets, state: state, who: who);

/// A household holding every metal, several of some, with the metals' history answered (#100).
Future<TestPhone> manyMetalsPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
}) async {
  final server = FixtureServer.load('assets', state: state)
    ..metalHistory = metalHistoryShape()
    ..transform = manyMetals();
  final phone = TestPhone(server: server)..signedIn(who);
  await pumpPhone(tester, v, phone);
  await _openAssets(tester);
  return phone;
}

/// The phone signed in with [history] as the server's answer to `GET /api/net-worth/history` — a
/// hand-written shape (FixtureServer.history); null is a server a release behind, which has none.
Future<TestPhone> historyPhone(
  WidgetTester tester,
  Variant v, {
  required HistoryAnswer Function(String range)? history,
  String state = 'plans',
  String who = 'owner',
}) {
  final server = FixtureServer.load('assets', state: state)..history = history;
  final phone = TestPhone(server: server)..signedIn(who);
  return pumpPhone(tester, v, phone);
}

Future<TestPhone> netWorthPhone(
  WidgetTester tester,
  Variant v, {
  String state = 'plans',
  String who = 'owner',
  HistoryAnswer Function(String range)? history,
}) async {
  final phone = await historyPhone(tester, v, history: history, state: state, who: who);
  await _openNetWorth(tester);
  return phone;
}

final List<Scenario> scenarios = [
  const Scenario('assets', everyWay, assetsPhone),

  Scenario('assets-metals', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await scrollTo(tester, 'Precious metals');
    return phone;
  }),

  // Every metal held, a card each, then Metals over time (#100, #180).
  Scenario('assets-many-metals', everyWay, (tester, v) async {
    final phone = await manyMetalsPhone(tester, v);
    await scrollTo(tester, 'Metals over time');
    return phone;
  }),

  // Twenty metals start folded (0.9.1): the group is one line, with its count and subtotal.
  Scenario('assets-many-metals-folded', bothThemes, (tester, v) async {
    final phone = await manyMetalsPhone(tester, v);
    await revealIn(tester, find.byKey(const ValueKey('group-metals')));
    return phone;
  }),

  // Unfolded from its heading: the group's first cards.
  Scenario('assets-many-metals-open', bothThemes, (tester, v) async {
    final phone = await manyMetalsPhone(tester, v);
    await tapVisible(tester, find.byKey(const ValueKey('group-metals')));
    await revealIn(tester, find.byKey(const ValueKey('group-metals')));
    return phone;
  }),

  Scenario('assets-many-metals-viewer', bothThemes, (tester, v) async {
    final phone = await manyMetalsPhone(tester, v, state: 'viewer', who: 'viewer');
    await tapVisible(tester, find.byKey(const ValueKey('group-metals')));
    await revealIn(tester, find.byKey(const ValueKey('group-metals')));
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
      open: (tester) => tapText(tester, 'Things you own'),
    );
  }),

  Scenario('asset-add', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await tapText(tester, 'Add something');
    return phone;
  }),

  Scenario('asset-edit-live', bothThemes, (tester, v) async {
    final phone = await assetsPhone(tester, v);
    await scrollTo(tester, 'Precious metals');
    await tapVisible(tester, find.bySemanticsLabel('Update the value, Gold sovereigns'));
    return phone;
  }),

  // A home following the house price index (#150): its card, and its sheet with the box ticked.
  Scenario('assets-home-index', bothThemes, (tester, v) async {
    final server = FixtureServer.load('assets', state: 'plans')
      ..transform = withHome(following: true)
      ..intercept = (method, uri, body) =>
          houseIndex(method, uri, body) ?? ValuesFake(unsupported: true).answer(method, uri, body);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openAssets(tester);
    return phone;
  }),

  Scenario('asset-edit-home-index', bothThemes, (tester, v) async {
    final server = FixtureServer.load('assets', state: 'plans')
      ..transform = withHome(following: false)
      ..intercept = (method, uri, body) =>
          houseIndex(method, uri, body) ?? ValuesFake(unsupported: true).answer(method, uri, body);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openAssets(tester);
    await tapVisible(tester, find.bySemanticsLabel('Update the value, Maple Street house'));
    final box = find.widgetWithText(CheckboxListTile, 'Follow house prices in your area');
    await revealIn(tester, box);
    await tapVisible(tester, box);
    await scrollTo(tester, 'Place');
    await tapVisible(tester, find.text('Choose one'));
    await tapVisible(tester, find.text('Ohio').last);
    return phone;
  }),

  Scenario('asset-delete', bothThemes, (tester, v) async {
    // A server with no value routes (a release behind): the list does not need them.
    final server = FixtureServer.load('assets', state: 'plans')
      ..intercept = ValuesFake(unsupported: true).answer;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await _openAssets(tester);
    await scrollTo(tester, 'Everything else');
    await tapVisible(tester, find.bySemanticsLabel('Delete, 1968 Gibson guitar'));
    return phone;
  }),

  Scenario('assets-updated', bothThemes, (tester, v) {
    return assetsPhone(tester, v, state: 'value-updated');
  }),

  // Net worth climbing steadily, never below zero: the fitted scale with no zero line.
  Scenario('net-worth', everyWay, (tester, v) => netWorthPhone(tester, v, history: historyShape())),

  // The history below zero until spring, and its points shown as a table.
  Scenario('net-worth-history', everyWay, (tester, v) async {
    final phone = await netWorthPhone(tester, v, history: historyShape(crossesZero: true));
    await tapVisible(tester, find.text('Show as a table'));
    await scrollTo(tester, 'January 2026');
    return phone;
  }),

  // The three parts, under the hero.
  Scenario('net-worth-parts', bothThemes, (tester, v) async {
    final phone = await netWorthPhone(tester, v, history: historyShape());
    await scrollTo(tester, 'What you owe');
    return phone;
  }),

  Scenario('net-worth-history-3m', bothThemes, (tester, v) async {
    final phone = await netWorthPhone(tester, v, history: historyShape(crossesZero: true));
    await tapVisible(tester, find.text('3 months'));
    return phone;
  }),

  Scenario('net-worth-history-starts-today', bothThemes, (tester, v) async {
    final phone = await netWorthPhone(tester, v, history: historyShape(onlyToday: true));
    return phone;
  }),

  Scenario('net-worth-history-error', bothThemes, (tester, v) async {
    final phone = await netWorthPhone(
      tester,
      v,
      history: (range) => (status: 500, body: {'code': 'internal-error'}),
    );
    await scrollTo(tester, 'Try again');
    return phone;
  }),

  // A server a release behind: no history section at all, and no error.
  Scenario('net-worth-empty', bothThemes, (tester, v) => netWorthPhone(tester, v, state: 'empty')),

  const Scenario('net-worth-older-server', bothThemes, netWorthPhone),

  Scenario('home-net-worth', bothThemes, (tester, v) async {
    final phone = await historyPhone(tester, v, history: historyShape(crossesZero: true));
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
