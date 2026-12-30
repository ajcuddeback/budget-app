import 'package:flutter_test/flutter_test.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/home_spending.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Home, rendered from the plans household (`bills.generated.json`, MobilePlansFixtureIT), the
/// check-in week and the envelopes household: the month bar, over plan, the Coming up rail, the
/// bottom of the screen, every empty state, and the check-in line's three buttons. **Read them.**
void main() => runGoldens(scenarios);

const List<Variant> _threeWays = [light, dark, large];

Future<TestPhone> homePhone(
  WidgetTester tester,
  Variant v, {
  String file = 'bills',
  String state = 'plans',
  String who = 'owner',
  Map<String, Object?> Function(Map<String, Object?>)? spending,
}) {
  final server = FixtureServer.load(file, state: state);
  // The plans household's own "empty" month has no spending either.
  serveHomeSpending(server, change: spending ?? (state == 'empty' ? noSpending : null));
  return pumpPhone(tester, v, TestPhone(server: server)..signedIn(who));
}

/// The canvas week's Friday, when the check-in fixtures were read.
Future<TestPhone> checkInHome(
  WidgetTester tester,
  Variant v, {
  required String state,
  String who = 'owner',
}) {
  final server = FixtureServer.load('check-in', state: state);
  final phone = TestPhone(server: server)
    ..signedIn(who)
    ..now = DateTime.utc(2026, 8, 21, 12);
  return pumpPhone(tester, v, phone);
}

final List<Scenario> scenarios = [
  const Scenario('home', everyWay, homePhone),

  Scenario('home-spending', everyWay, (tester, v) async {
    final phone = await homePhone(tester, v);
    await scrollTo(tester, 'Spending by category');
    return phone;
  }),

  // The card's limit (six of eight rows), "All categories", a sliver bar, and the other-currency note.
  Scenario('home-spending-full', _threeWays, (tester, v) async {
    final phone = await homePhone(tester, v, spending: manySpending);
    await scrollTo(tester, 'Spending by category');
    return phone;
  }),

  Scenario('home-spending-empty', bothThemes, (tester, v) async {
    final phone = await homePhone(tester, v, spending: noSpending);
    await scrollTo(tester, 'Spending by category');
    return phone;
  }),

  Scenario('home-spending-viewer', bothThemes, (tester, v) async {
    final phone = await homePhone(tester, v, state: 'viewer', who: 'viewer');
    await scrollTo(tester, 'Spending by category');
    return phone;
  }),

  Scenario('home-lower', _threeWays, (tester, v) async {
    final phone = await homePhone(tester, v);
    await scrollTo(tester, 'Goals and debt');
    return phone;
  }),

  Scenario('home-empty', _threeWays, (tester, v) => homePhone(tester, v, state: 'empty')),

  // Over plan: the headline in the negative colour with its alert, and the bar past the income
  // mark, hatched, with Overspent named under it.
  Scenario(
    'home-over',
    bothThemes,
    (tester, v) => homePhone(tester, v, file: 'envelopes', state: 'envelopes'),
  ),

  // The month bar at double text: each part's name, figure and small bar, one to a row, in its
  // own colour, with nothing cut short.
  Scenario('home-month-bar', [large], (tester, v) async {
    final phone = await homePhone(tester, v);
    await scrollTo(tester, 'Bills to pay');
    return phone;
  }),

  // The rail of the two weeks: overdue first, then each day, money in above money out.
  Scenario('home-coming-up', [light, dark, large], (tester, v) async {
    final phone = await homePhone(tester, v);
    await scrollTo(tester, 'Coming up');
    return phone;
  }),

  Scenario('home-envelopes', bothThemes, (tester, v) async {
    final phone = await homePhone(tester, v, file: 'envelopes', state: 'envelopes');
    await scrollTo(tester, 'Envelopes');
    return phone;
  }),

  Scenario(
    'home-check-in-draft',
    bothThemes,
    (tester, v) => checkInHome(tester, v, state: 'draft'),
  ),

  Scenario('home-check-in-viewer', bothThemes, (tester, v) {
    return checkInHome(tester, v, state: 'viewer-not-started', who: 'viewer');
  }),

  Scenario('home-error', bothThemes, (tester, v) {
    final server = FixtureServer.load('bills', state: 'plans')..offlineAfter = 'GET /api/auth/me';
    return pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
  }),

  Scenario('home-offline-stale', bothThemes, (tester, v) async {
    final phone = await homePhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),
];
