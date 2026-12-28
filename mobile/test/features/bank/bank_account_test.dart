import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/status.dart' show isolated;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/bank_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/ledger.dart';

void main() {
  Future<FixtureServer> accounts(
    WidgetTester tester, {
    String difference = '46.6000',
    int open = 0,
    String who = 'owner',
    String asOfDate = '2026-08-20',
    String lastSyncedAt = '2026-08-20T10:00:00Z',
    bool checkFailing = false,
    void Function(FixtureServer)? also,
  }) async {
    final server = FixtureServer.load('demo', state: 'demo')
      ..transform = ((path, body) =>
          withBankOnChecking(
            path,
            body,
            difference: difference,
            open: open,
            asOfDate: asOfDate,
            lastSyncedAt: lastSyncedAt,
            checkFailing: checkFailing,
          ) ??
          withSyncedRow(path, body))
      ..intercept = (method, uri, body) => meAs(who, method, uri);
    also?.call(server);
    final phone = TestPhone(server: server)..signedIn('owner');
    await pumpApp(tester, phone);
    await openTab(tester, 'Accounts');
    return server;
  }

  testWidgets('says how much more the bank has, and opening it lists what the bank lacks', (
    tester,
  ) async {
    final asked = <String>[];
    await accounts(
      tester,
      also: (server) => server.intercept = (method, uri, body) {
        if (uri.path == '/api/transactions/tx-gap') {
          asked.add('$method ${uri.path}');
          return problem(404, 'not-found');
        }
        if (!uri.path.endsWith('/bank-gap')) return null;
        asked.add('$method ${uri.path}');
        return (status: 200, body: gapBody());
      },
    );
    await revealIn(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.textContaining(r'Bank balance $3,650.00 as of'), findsNothing);
    expect(asked, isEmpty);

    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));

    expect(asked, ['GET /api/accounts/acc-0001/bank-gap']);
    expect(find.text("1 charge you have isn't at the bank yet."), findsOneWidget);
    expect(find.text('Corner Diner'), findsOneWidget);
    expect(find.text(r"These don't explain $4.00 of it."), findsOneWidget);
    expect(find.textContaining('Entered after'), findsOneWidget);
    expect(find.text('And 2 more in Transactions.'), findsOneWidget);
    // The fix sits under what explains the difference, not on the row.
    final rest = tester.getTopLeft(find.text(r"These don't explain $4.00 of it.")).dy;
    final use = find.widgetWithText(TextButton, "Use the bank's balance");
    expect(use, findsOneWidget);
    expect(tester.getTopLeft(use).dy, greaterThan(rest));
    expect(
      tester.getTopLeft(use).dy,
      lessThan(tester.getTopLeft(find.textContaining('Entered after')).dy),
    );

    // The ledger is asked to open on that row, where its usual actions are.
    await tapVisible(tester, find.text('Corner Diner'));
    expect(asked.last, 'GET /api/transactions/tx-gap');
  });

  testWidgets('Correct balance opens with the bank figure and date, and writes nothing', (
    tester,
  ) async {
    final asked = <Object?>[];
    await accounts(
      tester,
      also: (server) => server.intercept = (method, uri, body) {
        if (uri.path.endsWith('/bank-gap')) return (status: 200, body: gapBody());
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
    // Not on the row: under the reasons, once the line is opened (0.8.0).
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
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

  testWidgets('a matching balance says it matches, and offers no correction', (tester) async {
    await accounts(tester, difference: '0.0000');
    await revealIn(tester, find.text('Matches your bank'));
    // The two agree, so the bank's figure is not repeated (0.8.0).
    expect(find.textContaining('Bank balance'), findsNothing);
    expect(find.textContaining('Your bank says'), findsNothing);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
    // When it was checked is the row's chip and the group's heading, not a line under the row.
    // intl puts a narrow no-break space before AM; the chip isolates the time, so a mirrored layout
    // keeps it in its own order.
    expect(find.text(isolated('10:00\u202FAM')), findsOneWidget);
    expect(find.text('Last check today at 10:00\u202FAM.'), findsOneWidget);
    expect(find.textContaining('Checked with your bank'), findsNothing);
  });

  testWidgets('a balance from an earlier day says its day apart from the last check (#174)', (
    tester,
  ) async {
    await accounts(tester, difference: '0.0000', asOfDate: '2026-08-18');
    await revealIn(tester, find.text("Your bank's latest figure is from Aug 18, 2026"));
    // The check itself is the row's chip.
    await revealIn(tester, find.text(isolated('10:00\u202FAM')));
  });

  testWidgets('a bank that cannot be reached says so in place of the check (#174)', (tester) async {
    await accounts(tester, lastSyncedAt: '2026-08-18T10:00:00Z', checkFailing: true);
    await revealIn(
      tester,
      find.text("Couldn't reach your bank since Aug 18, 2026. See Bank connections."),
    );
    expect(find.textContaining('Checked with your bank', skipOffstage: false), findsNothing);
  });

  testWidgets('accounts no bank keeps say so once one is linked, to a viewer too (#174)', (
    tester,
  ) async {
    await accounts(tester, who: 'viewer');
    // Each of the other three carries By hand (dated once it has activity), under Kept by hand.
    await revealIn(tester, find.text('Kept by hand'));
    expect(find.textContaining(RegExp(r'^By hand($| · )')), findsNWidgets(3));
    // Everyday Checking is linked and says when it was checked instead.
    await revealIn(tester, find.text(isolated('10:00\u202FAM')));
  });

  testWidgets('a viewer sees the figures and their reasons, and no correction', (tester) async {
    await accounts(
      tester,
      who: 'viewer',
      also: (server) => server.intercept = (method, uri, body) => uri.path.endsWith('/bank-gap')
          ? (status: 200, body: gapBody())
          : meAs('viewer', method, uri),
    );
    await tapVisible(tester, find.text(r'Your bank says $3,650.00, which is $46.60 more.'));
    expect(find.text('Corner Diner'), findsOneWidget);
    expect(find.widgetWithText(TextButton, "Use the bank's balance"), findsNothing);
  });

  testWidgets('a synced row is marked in the ledger, and its sheet says it came from the bank', (
    tester,
  ) async {
    await accounts(tester);
    await openTab(tester, 'Transactions');
    // The avatar's corner badge: a link for the bank's row, a pencil for every typed one.
    expect(
      find.byWidgetPredicate((w) => w is PayeeAvatar && w.source == AvatarSource.bank),
      findsOneWidget,
    );
    expect(
      find.byWidgetPredicate((w) => w is PayeeAvatar && w.source == AvatarSource.hand),
      findsWidgets,
    );

    await openRow(tester, 'Greenfield Market');
    expect(inDetail(find.text('From your bank.')), findsOneWidget);
    expect(inDetail(find.textContaining('Checked Aug 20')), findsOneWidget);
    expect(inDetail(find.text('Typed by hand.')), findsNothing);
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
    expect(find.text('Link more accounts'), findsOneWidget);
    expect(server.misses, isEmpty);
  });
}
