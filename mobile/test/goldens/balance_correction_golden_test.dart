import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/balance_correction_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';

/// Correct balance (#133): the sheet with a preview, and the ledger row. The recordings are the
/// accounts' and the demo's; the two routes and the correction row are written by hand
/// (`balance_correction_shape.dart`). `tools/mobile-check.sh` renders them; **read them**.
void main() => runGoldens(scenarios);

Map<String, Object?> _figures({bool later = false}) => {
  'currency': 'USD',
  'asOf': '2026-08-20',
  'balanceAsOf': '1200.0000',
  'statedBalance': '1250.5000',
  'difference': '50.5000',
  'balance': later ? '1300.0000' : '1250.5000',
  'laterEntries': later,
};

final List<Scenario> scenarios = [
  Scenario('correct-balance-preview', bothThemes, (tester, v) async {
    final server = FixtureServer.load('accounts', state: 'accounts')
      ..intercept = (method, uri, body) => method == 'POST' && uri.path.endsWith('/preview')
          ? (status: 200, body: _figures(later: true))
          : null;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Accounts');
    await tapText(tester, 'Everyday Checking •4417');
    await tapText(tester, 'Correct balance');
    await tester.enterText(find.widgetWithText(TextFormField, 'Balance at the bank'), '1250.50');
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
    return phone;
  }),

  // #147: a card is asked what is owed, with I owe this / Card owes me beside it, and reads as owed.
  Scenario('correct-balance-card', everyWay, (tester, v) async {
    final server = FixtureServer.load('accounts', state: 'accounts')
      ..intercept = (method, uri, body) => method == 'POST' && uri.path.endsWith('/preview')
          ? (
              status: 200,
              body: {
                'currency': 'USD',
                'asOf': '2026-08-20',
                'balanceAsOf': '-256.4400',
                'statedBalance': '-280.0000',
                'difference': '-23.5600',
                'balance': '-280.0000',
                'laterEntries': false,
              },
            )
          : null;
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Accounts');
    await showAccountsTab(tester, 'Credit cards');
    await tapText(tester, 'Travel Card •8820');
    await tapText(tester, 'Correct balance');
    await tester.enterText(find.widgetWithText(TextFormField, 'Owed at the bank'), '280.00');
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
    return phone;
  }),

  Scenario('ledger-balance-correction', bothThemes, (tester, v) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = (path, body) => withCorrection(path, body, note: 'Bank statement 20 Aug');
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await openTab(tester, 'Transactions');
    return phone;
  }),
];
