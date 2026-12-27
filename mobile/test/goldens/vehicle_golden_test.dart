import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/vehicle_shape.dart';
import 'golden_harness.dart';

/// A car's details and its estimated value (#151): the car's screen with **About this car**, and the
/// details sheet with the estimate's settings and Look up. Rendered from `assets.generated.json`
/// with the hand-written vehicle shape. **Read them.**
void main() => runGoldens(scenarios);

Future<TestPhone> _carScreen(WidgetTester tester, Variant v, {bool lookup = false}) async {
  final server = FixtureServer.load('assets', state: 'plans');
  VehicleFake(lookupOn: lookup).installOn(server);
  final phone = TestPhone(server: server)..signedIn('owner');
  final pumped = await pumpPhone(tester, v, phone);
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
  await tapVisible(tester, find.widgetWithText(Tab, 'Vehicles'));
  await tapVisible(tester, find.widgetWithText(TextButton, 'Value history').first);
  return pumped;
}

Future<TestPhone> _sheet(WidgetTester tester, Variant v) async {
  final phone = await _carScreen(tester, v, lookup: true);
  await tapVisible(
    tester,
    find.ancestor(of: find.text('Edit details'), matching: find.byType(OutlinedButton)).first,
  );
  return phone;
}

/// The Vehicles tab with a car not yet estimated: its row says so, one line that opens the sheet
/// with the estimate ticked (#173).
Future<TestPhone> _prompt(WidgetTester tester, Variant v) async {
  final server = FixtureServer.load('assets', state: 'plans');
  VehicleFake(estimated: false).installOn(server);
  final phone = TestPhone(server: server)..signedIn('owner');
  final pumped = await pumpPhone(tester, v, phone);
  await tapText(tester, 'More');
  await tapText(tester, 'Things you own');
  await tapVisible(tester, find.widgetWithText(Tab, 'Vehicles'));
  await revealIn(tester, find.text('Estimate its value from what you paid'));
  return pumped;
}

final List<Scenario> scenarios = [
  const Scenario('vehicle-card', [light, dark, large], _carScreen),
  const Scenario('vehicle-prompt', [light, dark, large], _prompt),
  const Scenario('vehicle-sheet', bothThemes, _sheet),
  Scenario('vehicle-sheet-estimate', bothThemes, (tester, v) async {
    final phone = await _sheet(tester, v);
    // The sheet's list builds lazily: drag it to the estimate's settings.
    await tester.drag(find.byType(Scrollable).last, const Offset(0, -900));
    await settle(tester);
    return phone;
  }),
];
