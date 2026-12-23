import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';

void main() {
  Future<FixtureServer> accounts(
    WidgetTester tester, {
    String difference = '46.6000',
    int open = 0,
    String who = 'owner',
    void Function(FixtureServer)? also,
  }) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = ((path, body) =>
          withBankOnChecking(path, body, difference: difference, open: open) ??
          withSyncedRow(path, body))
      ..intercept = (method, uri, body) => meAs(who, method, uri);
    also?.call(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Accounts');
    return server;
  }

  testWidgets('shows the bank balance, ours and the difference', (tester) async {
    await accounts(tester);
    await revealIn(tester, find.text(r'Budget Owl has $3,603.40. Difference $46.60.'));
    expect(find.textContaining(r'Bank balance $3,650.00 as of'), findsOneWidget);
  });

  testWidgets('Correct balance opens with the bank figure and date, and writes nothing', (
    tester,
  ) async {
    final asked = <Object?>[];
    await accounts(
      tester,
      also: (server) => server.intercept = (method, uri, body) {
        if (!uri.path.endsWith('/preview')) return null;
        asked.add(body);
        return (
          status: 200,
          body: {
            'currency': 'USD',
            'asOf': '2026-08-20',
            'balanceAsOf': '3603.4000',
            'statedBalance': '3650.0000',
            'difference': '46.6000',
            'balance': '3650.0000',
            'laterEntries': false,
          },
        );
      },
    );
    await tapVisible(tester, find.widgetWithText(TextButton, "Use the bank's balance"));
    await tester.pump(const Duration(seconds: 1));
    await settle(tester);
    expect(find.text('3650.00'), findsOneWidget);
    expect(asked.single, {'statedBalance': '3650.00', 'asOf': '2026-08-20'});
  });

  testWidgets('with questions open it says to answer them first', (tester) async {
    await accounts(tester, open: 2);
    await revealIn(tester, find.text('Answer the bank questions first.'));
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
  });

  testWidgets('a matching balance offers no correction', (tester) async {
    await accounts(tester, difference: '0.0000');
    await revealIn(tester, find.textContaining(r'Bank balance $3,650.00'));
    expect(find.textContaining('Difference'), findsNothing);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
  });

  testWidgets('a viewer sees the figures and no control', (tester) async {
    await accounts(tester, who: 'viewer');
    await revealIn(tester, find.text(r'Budget Owl has $3,603.40. Difference $46.60.'));
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
  });

  testWidgets('a synced row is marked in the ledger', (tester) async {
    await accounts(tester);
    await openTab(tester, 'Transactions');
    expect(find.text('Synced'), findsOneWidget);
  });

  testWidgets('deleting a linked account says to unlink it first, and goes there', (tester) async {
    final shape = BankShape();
    final server = await accounts(
      tester,
      also: (server) => server
        ..bank = shape.call
        ..transform = ((path, body) => path == '/api/accounts' && body is Map
            ? {
                ...body as Map<String, Object?>,
                'content': [
                  for (final a in body['content']! as List<Object?>)
                    {...a! as Map<String, Object?>, 'empty': true},
                ],
              }
            : null)
        ..intercept = (method, uri, body) =>
            method == 'DELETE' && uri.path == '/api/accounts/acc-0002'
            ? problem(409, 'account-bank-linked')
            : null,
    );
    await tapVisible(tester, find.text('Emergency Fund'));
    await tester.tap(find.text('Delete').last);
    await settle(tester);
    await tester.tap(find.descendant(of: find.byType(AlertDialog), matching: find.text('Delete')));
    await settle(tester);
    expect(
      find.textContaining('Unlink it from the bank first, in Bank connections.'),
      findsOneWidget,
    );
    await tapVisible(tester, find.widgetWithText(OutlinedButton, 'Bank connections'));
    expect(find.text('Link accounts'), findsOneWidget);
    expect(server.misses, isEmpty);
  });
}
