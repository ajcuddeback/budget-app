import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Cash back on a card (#148): the card page's section, Record cash back with a deposit, the
/// reward rate, and Insights' total. Every figure is from `cash-back.generated.json`.
/// `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Future<TestPhone> _card(WidgetTester tester, Variant v, {String state = 'cash-back'}) async {
  final phone = await signedInPhone(tester, v, file: 'cash-back', state: state);
  await tapText(tester, 'Accounts');
  await showAccountsTab(tester, 'Credit cards');
  await tapText(tester, 'Travel Card •8820');
  await tapText(tester, 'Open the card');
  return phone;
}

final List<Scenario> scenarios = [
  Scenario('card-cash-back', everyWay, (tester, v) async {
    final phone = await _card(tester, v, state: 'cash-back-deposited');
    await scrollTo(tester, 'Cash back');
    return phone;
  }),

  Scenario('card-cash-back-record', const [light, dark, rtl], (tester, v) async {
    final phone = await _card(tester, v);
    await revealIn(tester, find.text('Record cash back').last);
    await settle(tester);
    await tapText(tester, 'Record cash back');
    await tester.enterText(find.widgetWithText(TextFormField, 'Amount'), '50.00');
    await tapText(tester, 'Deposit into an account');
    await tapText(tester, 'Choose an account');
    await tapText(tester, 'Everyday Checking •4417');
    return phone;
  }),

  Scenario('card-cash-back-rate', bothThemes, (tester, v) async {
    final phone = await _card(tester, v);
    await revealIn(tester, find.text('Change reward rate').last);
    await settle(tester);
    await tapText(tester, 'Change reward rate');
    return phone;
  }),

  Scenario('insights-cash-back', bothThemes, (tester, v) async {
    final server = FixtureServer.load('insights', state: 'demo')
      ..intercept = (method, uri, body) => method == 'GET' && uri.path == '/api/reports/cash-back'
          ? (
              status: 200,
              body: fixtureBody('cash-back', state: 'cash-back', path: '/api/reports/cash-back'),
            )
          : null;
    final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
    await tester.tap(find.text('More'));
    await settle(tester);
    await tapVisible(tester, find.text('Insights'));
    await scrollTo(tester, 'CASH BACK');
    return phone;
  }),
];
