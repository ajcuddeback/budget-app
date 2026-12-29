import 'package:flutter_test/flutter_test.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/home_spending.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Home, rendered from the plans household (`bills.generated.json`, MobilePlansFixtureIT), the
/// check-in week and the envelopes household: the top of the screen and the bottom, every empty
/// state, and the check-in line's three buttons. **Read them.**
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

/// Home on a server that has become Nightjar Budget (0.10.0): the switch notice above the hero.
Future<TestPhone> nightjarHome(WidgetTester tester, Variant v) {
  final server = FixtureServer.load('bills', state: 'plans')
    ..intercept = (method, uri, _) => uri.path == '/api/release-notes'
        ? (
            status: 200,
            body: {
              'releases': [
                {
                  'version': '0.10.0',
                  'date': '2027-01-05',
                  'whatsNew': <String>[],
                  'fixed': <String>[],
                },
              ],
            },
          )
        : null;
  serveHomeSpending(server);
  return pumpPhone(tester, v, TestPhone(server: server)..signedIn('owner'));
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

  // 0.9.2, the last Budget Owl phone build: the server is Nightjar now, so Home says how to move.
  const Scenario('home-nightjar', everyWay, nightjarHome),

  Scenario('nightjar-steps', _threeWays, (tester, v) async {
    final phone = await nightjarHome(tester, v);
    await tapText(tester, 'How to switch');
    return phone;
  }),

  Scenario('home-offline-stale', bothThemes, (tester, v) async {
    final phone = await homePhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),
];
