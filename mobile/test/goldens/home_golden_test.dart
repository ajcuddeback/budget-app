import 'package:flutter_test/flutter_test.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// Home, rendered from the plans household (`bills.generated.json`, MobilePlansFixtureIT), the
/// check-in week and the envelopes household: the top of the screen and the bottom, every empty
/// state, and the check-in card's three buttons. **Read them.**
void main() => runGoldens(scenarios);

const List<Variant> _threeWays = [light, dark, large];

Future<TestPhone> homePhone(
  WidgetTester tester,
  Variant v, {
  String file = 'bills',
  String state = 'plans',
  String who = 'owner',
}) => signedInPhone(tester, v, file: file, state: state, who: who);

/// The canvas week's Friday, when the check-in fixtures were read.
Future<TestPhone> checkInHome(
  WidgetTester tester,
  Variant v, {
  required String state,
  String who = 'owner',
}) {
  final phone = TestPhone(server: FixtureServer.load('check-in', state: state))
    ..signedIn(who)
    ..now = DateTime.utc(2026, 8, 21, 12);
  return pumpPhone(tester, v, phone);
}

final List<Scenario> scenarios = [
  const Scenario('home', everyWay, homePhone),

  Scenario('home-lower', _threeWays, (tester, v) async {
    final phone = await homePhone(tester, v);
    await scrollTo(tester, 'Goals');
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

  Scenario('home-offline-stale', bothThemes, (tester, v) async {
    final phone = await homePhone(tester, v);
    await goStale(tester, phone);
    return phone;
  }),
];
