import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/metal_fold_steps.dart';
import '../support/metal_history_shape.dart';
import '../support/sale_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Sell, Add more, History and the Sold section (#103), rendered from `assets.generated.json` with
/// the hand-written sale shapes. **Read them.**
void main() => runGoldens(scenarios);

const List<Variant> _three = [light, dark, large];

Future<TestPhone> _phone(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  String state = 'plans',
  SaleFake? sale,
}) {
  final server = FixtureServer.load('assets', state: state)..metalHistory = metalHistoryShape();
  (sale ?? SaleFake(canWrite: who != 'viewer')).installOn(server);
  final phone = TestPhone(server: server)..signedIn(who);
  return pumpPhone(tester, v, phone);
}

Future<void> _openAssets(WidgetTester tester) async {
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
}

Future<TestPhone> _holding(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  String state = 'plans',
}) async {
  final phone = await _phone(tester, v, who: who, state: state);
  await _openAssets(tester);
  await toggleMetal(tester, 'GOLD');
  await tapVisible(tester, find.bySemanticsLabel('Buy and sell, Gold sovereigns'));
  return phone;
}

Future<void> _press(WidgetTester tester, String label) => tapVisible(
  tester,
  find
      .ancestor(
        of: find.text(label),
        matching: find.byWidgetPredicate((w) => w is ButtonStyleButton),
      )
      .first,
);

Future<void> _into(WidgetTester tester, String label, String account) async {
  await tapVisible(tester, find.widgetWithText(DropdownButtonFormField<String?>, label));
  await tester.tap(find.text(account).last);
  await tester.pumpAndSettle();
}

final List<Scenario> scenarios = [
  // The holding: what you hold, Sell and Add more, then the History.
  const Scenario('holding', _three, _holding),

  Scenario('holding-history', _three, (tester, v) async {
    final phone = await _holding(tester, v);
    await scrollTo(tester, 'History');
    return phone;
  }),

  // The opening entry, and the sale with its gain.
  Scenario('holding-history-opening', [light], (tester, v) async {
    final phone = await _holding(tester, v);
    await scrollTo(tester, 'Owned before Jan 15, 2026');
    return phone;
  }),

  Scenario('holding-viewer', [light], (tester, v) async {
    final phone = await _holding(tester, v, who: 'viewer', state: 'viewer');
    await scrollTo(tester, 'History');
    return phone;
  }),

  // Selling part, with no account: the sheet says no money moves.
  Scenario('sell-sheet', _three, (tester, v) async {
    final phone = await _holding(tester, v);
    await _press(tester, 'Sell');
    await tester.enterText(find.byType(TextFormField).at(0), '4');
    await tester.enterText(find.byType(TextFormField).at(1), '700');
    await tester.pumpAndSettle();
    return phone;
  }),

  // With an account: the note says where the money goes.
  Scenario('sell-sheet-into', [light], (tester, v) async {
    final phone = await _holding(tester, v);
    await _press(tester, 'Sell');
    await _into(tester, 'Into', 'Everyday Checking');
    await tester.enterText(find.byType(TextFormField).at(1), '700');
    await tester.pumpAndSettle();
    return phone;
  }),

  Scenario('add-more-sheet', bothThemes, (tester, v) async {
    final phone = await _holding(tester, v);
    await _press(tester, 'Add more');
    await _into(tester, 'From', 'Everyday Checking');
    await tester.enterText(find.byType(TextFormField).at(0), '2');
    await tester.enterText(find.byType(TextFormField).at(1), '300');
    await tester.pumpAndSettle();
    return phone;
  }),

  Scenario('opening-price-sheet', [light], (tester, v) async {
    final phone = await _holding(tester, v);
    await tapVisible(
      tester,
      find.bySemanticsLabel('Set what you paid, 49.38 g owned before Jan 15, 2026'),
    );
    return phone;
  }),

  // Undoing a sale asks first, and says which account the money leaves.
  Scenario('undo-sale-confirm', [light, dark], (tester, v) async {
    final phone = await _holding(tester, v);
    await tapVisible(tester, find.bySemanticsLabel('Undo Sold 10 g, Jul 1, 2026'));
    return phone;
  }),

  // The Sold section of a tab: a home-like asset sold whole, with its amount, account and Undo.
  Scenario('assets-sold', _three, (tester, v) async {
    final phone = await _phone(tester, v, sale: SaleFake(guitarSold: true));
    await _openAssets(tester);
    await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
    return phone;
  }),

  // A metal holding sold to nothing sits under Sold on its tab, with its history one tap away.
  Scenario('assets-sold-metal', [light], (tester, v) async {
    final phone = await _phone(tester, v, sale: SaleFake(goldSoldOut: true));
    await _openAssets(tester);
    return phone;
  }),

  // A non-metal asset's row on its tab offers Sell.
  Scenario('assets-sell-row', [light], (tester, v) async {
    final phone = await _phone(tester, v);
    await _openAssets(tester);
    await tapVisible(tester, find.widgetWithText(Tab, 'Other'));
    return phone;
  }),
];
