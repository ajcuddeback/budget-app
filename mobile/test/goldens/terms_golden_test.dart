import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../features/bills_finders.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import '../support/terms_shape.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// *Amount history* in a bill's edit sheet, and *Changes over time* on a debt's Terms tab (#61,
/// ADR-0056). The terms routes are hand-written shapes (`terms_shape.dart`); the rest is recorded
/// from the real API. **Read them.**
void main() => runGoldens(scenarios);

final List<Scenario> scenarios = [
  Scenario('bill-amount-history', [light, dark, tablet], (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans')
      ..billTerms = ((method, id, termsId) => termsList(demoBillTerms()));
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Budget');
    await scrollTo(tester, 'Electricity');
    await tapVisible(tester, more('Electricity').first);
    await tapText(tester, 'Edit');
    await tester.drag(find.byType(ListView).last, const Offset(0, -3000));
    await settle(tester);
    return phone;
  }),

  Scenario('bill-from-when', bothThemes, (tester, v) async {
    final phone = await signedInPhone(tester, v, file: 'bills', state: 'plans');
    await tapText(tester, 'Budget');
    await scrollTo(tester, 'Electricity');
    await tapVisible(tester, more('Electricity').first);
    await tapText(tester, 'Edit');
    final amount = find.widgetWithText(TextFormField, 'Amount');
    await tester.enterText(amount, '135');
    await settle(tester);
    await tester.drag(find.byType(ListView).last, const Offset(0, -600));
    await settle(tester);
    return phone;
  }),

  Scenario('debt-changes-over-time', [light, dark, tablet], (tester, v) async {
    final server = FixtureServer.load('debt', state: 'plans')
      ..debtTerms = ((method, id, termsId) => termsList(demoDebtTerms()));
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'More');
    await tapText(tester, 'Debt plan');
    await tapText(tester, 'Your debts');
    await tapVisible(tester, below(tester, find.text('Open'), 'RUNG 1'));
    await tapText(tester, 'Terms');
    await scrollTo(tester, 'Changes over time');
    return phone;
  }),
];
