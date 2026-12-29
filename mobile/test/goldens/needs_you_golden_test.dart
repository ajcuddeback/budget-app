import 'package:budget_owl/core/routing/router.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/bank_shape.dart';
import '../support/bill_match_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/rules_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// *Needs you*, rendered from the plans household (`bills.generated.json`) with every kind of
/// question answered by hand: the top of the page, the kept-by-hand and suggestion items further
/// down, the footer, and the page with nothing waiting. **Read them.**
void main() => runGoldens(scenarios);

const List<Variant> _threeWays = [light, dark, large];

Future<TestPhone> needsYouPhone(WidgetTester tester, Variant v, {bool empty = false}) async {
  final server = FixtureServer.load('bills', state: empty ? 'empty' : 'plans');
  if (!empty) {
    server
      ..intercept = MatchShape(
        inbox(marked: false, card: true, cardPayment: true, claim: true, held: true),
      ).call
      ..bank = BankShape(questions: [question()], pairs: busyPairs()).call;
    RulesServer().on(server);
  }
  final phone = await pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
  final container = ProviderScope.containerOf(tester.element(find.byType(MaterialApp)));
  container.read(routerProvider).go('/more/needs-you');
  await settle(tester);
  return phone;
}

final List<Scenario> scenarios = [
  const Scenario('needs-you', _threeWays, needsYouPhone),
  Scenario('needs-you-kept', bothThemes, (tester, v) async {
    final phone = await needsYouPhone(tester, v);
    await scrollTo(tester, r"Record this month's $120.00 payment?");
    return phone;
  }),
  Scenario('needs-you-lower', bothThemes, (tester, v) async {
    final phone = await needsYouPhone(tester, v);
    await scrollTo(tester, 'Everything else is handled.');
    return phone;
  }),
  Scenario('needs-you-empty', bothThemes, (tester, v) => needsYouPhone(tester, v, empty: true)),
];
