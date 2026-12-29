import 'package:flutter_test/flutter_test.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';

/// Credit limits and usage (#64, #31 parts 1–2): a card's usage and the notes in force, the same
/// card past the household's highest note, **Usage notes**, and the accounts list with a card's
/// usage under its name. `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Future<TestPhone> _card(WidgetTester tester, Variant v, {String state = 'card'}) async {
  final phone = TestPhone(server: FixtureServer.load('cards', state: state))..signedIn('owner');
  await pumpPhone(tester, v, phone);
  await tapText(tester, 'Accounts');
  await showAccountsTab(tester, 'Credit cards');
  await tapText(tester, 'Travel Card •8820');
  await tapText(tester, 'Open the card');
  await revealIn(tester, find.text('Usage notes'));
  return phone;
}

final List<Scenario> scenarios = [
  const Scenario('card-usage', everyWay, _card),

  Scenario(
    'card-usage-high',
    bothThemes,
    (tester, v) => _card(tester, v, state: 'card-thresholds'),
  ),

  Scenario('card-usage-notes', const [light, dark, large], (tester, v) async {
    final phone = await _card(tester, v);
    await tapText(tester, 'Usage notes');
    return phone;
  }),

  Scenario('accounts-card-usage', everyWay, (tester, v) async {
    final phone = TestPhone(server: FixtureServer.load('cards', state: 'card'))..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Accounts');
    await showAccountsTab(tester, 'Credit cards');
    await revealIn(tester, find.textContaining('used'));
    return phone;
  }),
];
