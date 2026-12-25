import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../support/bill_match_shape.dart';
import '../support/fixture_server.dart';
import '../support/harness.dart';
import 'golden_harness.dart';
import 'plans_golden_helpers.dart';

/// #163: a bill's statement names on the phone. Home's one quiet line and its Review, a bill
/// question in the check-in's Needs you, and "How it shows on your statement" on the bill sheet.
/// **Read them.**
void main() => runGoldens(scenarios);

Future<TestPhone> _checkIn(WidgetTester tester, Variant v, {String state = 'not-started'}) {
  final server = FixtureServer.load('check-in', state: state)..intercept = MatchShape(inbox()).call;
  final phone = TestPhone(server: server)
    ..signedIn('owner')
    ..now = DateTime.utc(2026, 8, 21, 12);
  return pumpPhone(tester, v, phone);
}

final List<Scenario> scenarios = [
  const Scenario('home-bill-marks', bothThemes, _checkIn),

  Scenario('home-bill-marks-review', bothThemes, (tester, v) async {
    final phone = await _checkIn(tester, v);
    await tapText(tester, 'Review');
    return phone;
  }),

  Scenario('check-in-bill-question', [light, dark, large], (tester, v) async {
    final phone = await _checkIn(tester, v, state: 'prepaid');
    await openTab(tester, 'More');
    await tapVisible(tester, find.text('Check-in'));
    await revealIn(tester, find.text('Not this bill'));
    await revealIn(tester, find.text(r'Metro Power: $142.10 on Aug 3, 2026'));
    return phone;
  }),

  Scenario('bill-statement-name', bothThemes, (tester, v) async {
    final server = FixtureServer.load('bills', state: 'plans')
      ..intercept = (method, uri, body) {
        if (uri.path.endsWith('/statement-names') && method == 'GET') {
          return (
            status: 200,
            body: {
              'names': [
                {
                  'id': 'n-1',
                  'matchKind': 'CONTAINS',
                  'matchText': 'METRO POWER',
                  'accountId': null,
                  'accountName': null,
                },
              ],
            },
          );
        }
        if (uri.path == '/api/statement-names/preview') {
          return (
            status: 200,
            body: {
              'rows': [
                {
                  'transactionId': 't-9',
                  'date': '2026-07-19',
                  'amount': '92.1500',
                  'payeeName': 'METRO POWER 0719',
                  'accountName': 'Everyday Checking',
                },
              ],
              'matched': 3,
            },
          );
        }
        return null;
      };
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpPhone(tester, v, phone);
    await tapText(tester, 'Budget');
    await scrollTo(tester, 'Electricity');
    await tapVisible(tester, find.byTooltip('Actions for Electricity'));
    await tapText(tester, 'Edit');
    final label = find.text('How it shows on your statement');
    await tester.scrollUntilVisible(
      label,
      200,
      scrollable: find
          .byWidgetPredicate((w) => w is Scrollable && w.axisDirection == AxisDirection.down)
          .last,
    );
    await tester.pump(const Duration(milliseconds: 400));
    await settle(tester);
    await tapText(tester, 'More options');
    return phone;
  }),
];
