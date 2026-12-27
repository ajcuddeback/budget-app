import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/investment_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// An investment's holdings (#99), rendered from `assets.generated.json` with the hand-written
/// holdings shape (`investment_shape.dart`). **Read them.**
void main() => runGoldens(scenarios);

Future<TestPhone> _phone(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  InvestmentFake? fake,
}) {
  final server = FixtureServer.load('assets', state: who == 'viewer' ? 'viewer' : 'plans');
  (fake ?? InvestmentFake(canWrite: who != 'viewer')).installOn(server);
  final phone = TestPhone(server: server)..signedIn(who);
  return pumpPhone(tester, v, phone);
}

Future<TestPhone> _holdings(
  WidgetTester tester,
  Variant v, {
  String who = 'owner',
  InvestmentFake? fake,
}) async {
  final phone = await _phone(tester, v, who: who, fake: fake);
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
  await tapVisible(tester, find.widgetWithText(Tab, 'Investments'));
  await tapVisible(tester, find.widgetWithText(TextButton, 'Holdings').first);
  return phone;
}

final List<Scenario> scenarios = [
  // The Investments tab: its total, Value over time, then the investment with Holdings.
  Scenario('investments-tab', bothThemes, (tester, v) async {
    final phone = await _phone(tester, v);
    await tapText(tester, 'More');
    await tapText(tester, 'Things you own');
    await tapVisible(tester, find.widgetWithText(Tab, 'Investments'));
    await scrollTo(tester, 'Retirement brokerage');
    return phone;
  }),

  // The value, where it came from, and By type.
  const Scenario('investment-holdings', everyWay, _holdings),

  // What it holds: each ticker's shares, price and change, then the cash line.
  Scenario('investment-holdings-list', everyWay, (tester, v) async {
    final phone = await _holdings(tester, v);
    await scrollTo(tester, 'VTI');
    return phone;
  }),

  // One holding open: its Bought entries, and an entry, a price and its type to change.
  Scenario('investment-holding-sheet', bothThemes, (tester, v) async {
    final phone = await _holdings(tester, v);
    await revealIn(tester, find.text('VTI'));
    await tapVisible(tester, find.text('VTI'));
    return phone;
  }),

  Scenario('investment-add-holding', bothThemes, (tester, v) async {
    final phone = await _holdings(tester, v);
    await revealIn(tester, find.widgetWithText(FilledButton, 'Add a holding'));
    await tapVisible(tester, find.widgetWithText(FilledButton, 'Add a holding'));
    return phone;
  }),

  // Valued by the bank: the day of the bank's figure and, apart, when it was last checked (#174),
  // and the note that the bank sets it.
  Scenario(
    'investment-holdings-bank',
    [light],
    (tester, v) => _holdings(
      tester,
      v,
      fake: InvestmentFake(
        bank: true,
        bankCheck: {'checkedAt': '2026-08-20T10:12:00Z', 'failing': false},
        // The brokerage valued the account at yesterday's close.
        bankValueAsOf: '2026-08-19',
      ),
    ),
  ),

  // A bank-kept holding open: its opening entry is the bank's first figure, and says so (#90).
  Scenario('investment-holding-sheet-bank', [light], (tester, v) async {
    final phone = await _holdings(tester, v, fake: InvestmentFake(bank: true));
    await revealIn(tester, find.text('VTI'));
    await tapVisible(tester, find.text('VTI'));
    return phone;
  }),

  // Nothing held yet.
  Scenario('investment-holdings-empty', [
    light,
  ], (tester, v) => _holdings(tester, v, fake: InvestmentFake(empty: true))),

  // #161: the growth sentence and Add or take out money, in the value card.
  Scenario(
    'investment-moves',
    everyWay,
    (tester, v) => _holdings(tester, v, fake: InvestmentFake(moves: true)),
  ),

  // The sentence opened: the money moved, each with Undo.
  Scenario('investment-moves-list', bothThemes, (tester, v) async {
    final phone = await _holdings(tester, v, fake: InvestmentFake(moves: true));
    await tapVisible(tester, find.textContaining('Since Jul 20, 2026'));
    return phone;
  }),

  // The one sheet: Add money or Take money out, the account, the amount, the day, and what the
  // value does.
  Scenario('investment-move-sheet', bothThemes, (tester, v) async {
    final phone = await _holdings(tester, v, fake: InvestmentFake(moves: true));
    await revealIn(tester, find.widgetWithText(OutlinedButton, 'Add or take out money'));
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Add or take out money'));
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount (USD)'), '250.00');
    await tester.pumpAndSettle();
    return phone;
  }),

  // A viewer: everything read, nothing to write.
  Scenario('investment-holdings-viewer', [light], (tester, v) async {
    final phone = await _holdings(tester, v, who: 'viewer');
    await scrollTo(tester, 'Cash');
    return phone;
  }),
];
